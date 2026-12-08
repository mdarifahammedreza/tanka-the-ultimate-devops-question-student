use std::sync::Arc;
use std::time::Duration;

use anyhow::Result;
use async_nats::jetstream::{self, consumer::pull, stream};
use async_trait::async_trait;
use futures::StreamExt;
use tokio::task::JoinSet;
use tokio_util::sync::CancellationToken;
use tracing::{error, info, warn};

use crate::event::{self, MerchantEvent, Parsed};
use crate::metrics::Metrics;
use crate::sender::{WebhookRequest, WebhookSender};
use crate::signer::Signer;
use crate::store::{AttemptRecord, DeliveryStore, DELIVERED, FAILED, PENDING};

const STREAM: &str = "PAYMENTS";
const CONSUMER: &str = "notify-svc";
const MAX_IN_FLIGHT: usize = 16;

pub struct WebhookConfig {
    pub url: String,
    pub secret: String,
}

#[async_trait]
pub trait WebhookConfigSource: Send + Sync {
    async fn get(&self, merchant_id: &str, request_id: &str) -> Result<WebhookConfig>;
}

/// 1s, 2s, 4s, ... after failed attempt number `attempt` (1-based).
pub fn backoff(attempt: u32) -> Duration {
    Duration::from_secs(1u64 << (attempt.saturating_sub(1)).min(16))
}

fn truncate(s: &str) -> String {
    s.chars().take(500).collect()
}

pub struct Worker {
    store: Arc<dyn DeliveryStore>,
    sender: Arc<dyn WebhookSender>,
    configs: Arc<dyn WebhookConfigSource>,
    metrics: Arc<Metrics>,
    max_attempts: u32,
}

impl Worker {
    pub fn new(
        store: Arc<dyn DeliveryStore>,
        sender: Arc<dyn WebhookSender>,
        configs: Arc<dyn WebhookConfigSource>,
        metrics: Arc<Metrics>,
        max_attempts: u32,
    ) -> Self {
        Self { store, sender, configs, metrics, max_attempts }
    }

    /// Pulls events until `shutdown` fires, then waits for in-flight work.
    pub async fn run(
        self: Arc<Self>,
        js: jetstream::Context,
        shutdown: CancellationToken,
    ) -> Result<()> {
        let stream = js
            .get_or_create_stream(stream::Config {
                name: STREAM.into(),
                subjects: vec!["payments.>".into()],
                storage: stream::StorageType::File,
                ..Default::default()
            })
            .await?;
        let consumer = stream
            .get_or_create_consumer(
                CONSUMER,
                pull::Config {
                    durable_name: Some(CONSUMER.into()),
                    ack_policy: jetstream::consumer::AckPolicy::Explicit,
                    // covers worst-case retry schedule within one message
                    ack_wait: Duration::from_secs(120),
                    ..Default::default()
                },
            )
            .await?;
        let mut messages = consumer.messages().await?;
        let mut tasks = JoinSet::new();
        info!("worker started");
        loop {
            while tasks.len() >= MAX_IN_FLIGHT {
                tasks.join_next().await;
            }
            let next = tokio::select! {
                _ = shutdown.cancelled() => break,
                n = messages.next() => n,
            };
            match next {
                Some(Ok(msg)) => {
                    let me = self.clone();
                    let sd = shutdown.clone();
                    tasks.spawn(async move {
                        if me.process(&msg.payload, &sd).await {
                            if let Err(e) = msg.ack().await {
                                error!(error = %e, "ack failed");
                            }
                        }
                    });
                }
                Some(Err(e)) => warn!(error = %e, "consumer error"),
                None => break,
            }
        }
        info!("worker stopping, draining in-flight");
        while tasks.join_next().await.is_some() {}
        Ok(())
    }

    /// Returns true when the message may be acked (final state recorded or nothing to do).
    pub async fn process(&self, body: &[u8], shutdown: &CancellationToken) -> bool {
        let ev = match event::parse(body) {
            Parsed::Ignored => return true,
            Parsed::Invalid(why) => {
                warn!(reason = %why, "dropping invalid event");
                return true;
            }
            Parsed::Merchant(ev) => ev,
        };
        match self.deliver(&ev, body, shutdown).await {
            Ok(done) => done,
            Err(e) => {
                error!(request_id = %ev.event_id, error = %e, "store error, leaving for redelivery");
                false
            }
        }
    }

    async fn deliver(
        &self,
        ev: &MerchantEvent,
        body: &[u8],
        shutdown: &CancellationToken,
    ) -> Result<bool> {
        let delivery = self.store.upsert_pending(ev).await?;
        if delivery.is_final() {
            info!(request_id = %ev.event_id, status = %delivery.status, "already final, skipping");
            return Ok(true);
        }
        let mut attempt = delivery.attempts.max(0) as u32;
        loop {
            attempt += 1;
            let (status, http, err) = self.try_once(ev, body, attempt).await;
            let state = match status {
                Ok(()) => DELIVERED,
                Err(()) if attempt >= self.max_attempts => FAILED,
                Err(()) => PENDING,
            };
            self.store
                .record_attempt(
                    &ev.merchant_id,
                    &ev.event_id,
                    AttemptRecord {
                        status: state,
                        attempts: attempt as i32,
                        http_status: http,
                        error: &err,
                    },
                )
                .await?;
            info!(request_id = %ev.event_id, attempt, state, http_status = http, "attempt recorded");
            if state != PENDING {
                self.metrics.deliveries.with_label_values(&[state]).inc();
                return Ok(true);
            }
            tokio::select! {
                _ = shutdown.cancelled() => return Ok(false),
                _ = tokio::time::sleep(backoff(attempt)) => {}
            }
        }
    }

    /// One attempt: Ok on 2xx, else Err with (http_status, error) via the tuple.
    async fn try_once(
        &self,
        ev: &MerchantEvent,
        body: &[u8],
        attempt: u32,
    ) -> (Result<(), ()>, i32, String) {
        let cfg = match self.configs.get(&ev.merchant_id, &ev.event_id).await {
            Ok(c) => c,
            Err(e) => return (Err(()), 0, truncate(&format!("webhook config: {e}"))),
        };
        let ts = chrono::Utc::now().timestamp();
        let signature = Signer::header_value(&cfg.secret, ts, body);
        let req = WebhookRequest {
            url: &cfg.url,
            body,
            event_id: &ev.event_id,
            signature: &signature,
        };
        match self.sender.send(req).await {
            Ok(code) => (Ok(()), code as i32, String::new()),
            Err(f) => {
                warn!(request_id = %ev.event_id, attempt, "webhook attempt failed");
                (Err(()), f.http_status.unwrap_or(0) as i32, truncate(&f.error))
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn backoff_doubles_from_one_second() {
        let secs: Vec<u64> = (1..=5).map(|a| backoff(a).as_secs()).collect();
        assert_eq!(secs, vec![1, 2, 4, 8, 16]);
    }

    #[test]
    fn backoff_does_not_overflow() {
        assert_eq!(backoff(500).as_secs(), 1 << 16);
    }
}
