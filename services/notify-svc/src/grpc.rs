use std::future::Future;
use std::pin::Pin;
use std::sync::Arc;
use std::task::{Context, Poll};
use std::time::Instant;

use tonic::{Request, Response, Status};
use tower::{Layer, Service};
use tracing::{info, warn};

use crate::metrics::Metrics;
use crate::pb::notify::notify_service_server::NotifyService;
use crate::pb::notify::{Delivery, ListDeliveriesRequest, ListDeliveriesResponse};
use crate::store::{self, DeliveryStore};

const HEALTH_PREFIX: &str = "/grpc.health.v1.Health/";
const MAX_ID_LEN: usize = 64;

pub struct NotifyGrpc {
    pub store: Arc<dyn DeliveryStore>,
}

/// Opaque ids only: bounded, printable, no operators or whitespace.
fn valid_id(s: &str) -> bool {
    !s.is_empty()
        && s.len() <= MAX_ID_LEN
        && s.chars().all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_')
}

pub fn normalize_limit(limit: i32) -> Result<i64, Status> {
    match limit {
        0 => Ok(20),
        1..=100 => Ok(limit as i64),
        _ => Err(Status::invalid_argument("limit must be between 1 and 100")),
    }
}

impl From<store::Delivery> for Delivery {
    fn from(d: store::Delivery) -> Self {
        Delivery {
            id: d.id.to_hex(),
            event_id: d.event_id,
            event_type: d.event_type,
            merchant_id: d.merchant_id,
            payment_id: d.payment_id,
            status: d.status,
            attempts: d.attempts,
            last_http_status: d.last_http_status,
            last_error: d.last_error,
            created_at: d.created_at,
            updated_at: d.updated_at,
        }
    }
}

#[tonic::async_trait]
impl NotifyService for NotifyGrpc {
    async fn list_deliveries(
        &self,
        request: Request<ListDeliveriesRequest>,
    ) -> Result<Response<ListDeliveriesResponse>, Status> {
        let req = request.into_inner();
        if !valid_id(&req.merchant_id) {
            return Err(Status::invalid_argument("merchant_id is required and must be a valid id"));
        }
        let limit = normalize_limit(req.limit)?;
        let rows = self.store.list(&req.merchant_id, limit).await.map_err(|e| {
            warn!(error = %e, "list deliveries failed");
            Status::internal("internal error")
        })?;
        Ok(Response::new(ListDeliveriesResponse {
            deliveries: rows.into_iter().map(Delivery::from).collect(),
        }))
    }
}

/// Checks x-internal-token (health excluded) and records request metrics.
#[derive(Clone)]
pub struct GuardLayer {
    pub token: Arc<String>,
    pub metrics: Arc<Metrics>,
}

impl<S> Layer<S> for GuardLayer {
    type Service = Guard<S>;
    fn layer(&self, inner: S) -> Guard<S> {
        Guard { inner, token: self.token.clone(), metrics: self.metrics.clone() }
    }
}

#[derive(Clone)]
pub struct Guard<S> {
    inner: S,
    token: Arc<String>,
    metrics: Arc<Metrics>,
}

/// Constant-time comparison so token checks don't leak length-prefix timing.
fn token_matches(given: &[u8], want: &[u8]) -> bool {
    let mut diff = given.len() ^ want.len();
    for (i, w) in want.iter().enumerate() {
        diff |= (given.get(i).copied().unwrap_or(0) ^ w) as usize;
    }
    diff == 0
}

impl<S, B> Service<http::Request<B>> for Guard<S>
where
    S: Service<http::Request<B>, Response = http::Response<tonic::body::BoxBody>> + Clone + Send + 'static,
    S::Future: Send + 'static,
    S::Error: Send + 'static,
    B: Send + 'static,
{
    type Response = http::Response<tonic::body::BoxBody>;
    type Error = S::Error;
    type Future = Pin<Box<dyn Future<Output = Result<Self::Response, Self::Error>> + Send>>;

    fn poll_ready(&mut self, cx: &mut Context<'_>) -> Poll<Result<(), Self::Error>> {
        self.inner.poll_ready(cx)
    }

    fn call(&mut self, req: http::Request<B>) -> Self::Future {
        let path = req.uri().path().to_string();
        if path.starts_with(HEALTH_PREFIX) {
            return Box::pin(self.inner.call(req));
        }
        let method = path.rsplit('/').next().unwrap_or("unknown").to_string();
        let request_id = req
            .headers()
            .get("x-request-id")
            .and_then(|v| v.to_str().ok())
            .unwrap_or("")
            .chars()
            .take(64)
            .filter(|c| c.is_ascii_graphic())
            .collect::<String>();
        let authorized = req
            .headers()
            .get("x-internal-token")
            .map(|v| token_matches(v.as_bytes(), self.token.as_bytes()))
            .unwrap_or(false);
        let metrics = self.metrics.clone();
        let started = Instant::now();

        if !authorized {
            warn!(request_id = %request_id, method = %method, "rejected: bad internal token");
            observe(&metrics, &method, "UNAUTHENTICATED", started);
            let resp = Status::unauthenticated("invalid or missing x-internal-token").into_http();
            return Box::pin(async move { Ok(resp) });
        }

        let clone = self.inner.clone();
        let mut inner = std::mem::replace(&mut self.inner, clone);
        Box::pin(async move {
            let resp = inner.call(req).await?;
            // Success carries grpc-status in trailers; only error responses have it in headers.
            let code = resp
                .headers()
                .get("grpc-status")
                .and_then(|v| v.to_str().ok())
                .and_then(|s| s.parse::<i32>().ok())
                .map(|c| format!("{:?}", tonic::Code::from(c)))
                .unwrap_or_else(|| "Ok".into());
            observe(&metrics, &method, &code, started);
            info!(request_id = %request_id, method = %method, code = %code, "grpc request");
            Ok(resp)
        })
    }
}

fn observe(m: &Metrics, method: &str, code: &str, started: Instant) {
    m.grpc_requests.with_label_values(&[method, code]).inc();
    m.grpc_duration
        .with_label_values(&[method])
        .observe(started.elapsed().as_secs_f64());
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn limit_defaults_and_bounds() {
        assert_eq!(normalize_limit(0).unwrap(), 20);
        assert_eq!(normalize_limit(1).unwrap(), 1);
        assert_eq!(normalize_limit(100).unwrap(), 100);
        assert!(normalize_limit(101).is_err());
        assert!(normalize_limit(-1).is_err());
    }

    #[test]
    fn id_validation() {
        assert!(valid_id("mer_123-abc"));
        assert!(!valid_id(""));
        assert!(!valid_id("a b"));
        assert!(!valid_id("{\"$ne\":1}"));
        assert!(!valid_id(&"a".repeat(65)));
    }

    #[test]
    fn token_compare() {
        assert!(token_matches(b"abc", b"abc"));
        assert!(!token_matches(b"abd", b"abc"));
        assert!(!token_matches(b"ab", b"abc"));
        assert!(!token_matches(b"", b"abc"));
    }
}
