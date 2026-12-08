use std::time::Duration;

use async_trait::async_trait;

#[derive(Debug)]
pub struct SendFailure {
    pub http_status: Option<u16>,
    pub error: String,
}

pub struct WebhookRequest<'a> {
    pub url: &'a str,
    pub body: &'a [u8],
    pub event_id: &'a str,
    pub signature: &'a str,
}

#[async_trait]
pub trait WebhookSender: Send + Sync {
    /// Ok(status) for any 2xx; Err carries the status (if any) and a reason.
    async fn send(&self, req: WebhookRequest<'_>) -> Result<u16, SendFailure>;
}

pub struct ReqwestSender {
    client: reqwest::Client,
}

impl ReqwestSender {
    pub fn new() -> anyhow::Result<Self> {
        let client = reqwest::Client::builder()
            .timeout(Duration::from_secs(5))
            .redirect(reqwest::redirect::Policy::none())
            .user_agent("finlab-notify-svc/1")
            .build()?;
        Ok(Self { client })
    }
}

#[async_trait]
impl WebhookSender for ReqwestSender {
    async fn send(&self, req: WebhookRequest<'_>) -> Result<u16, SendFailure> {
        let resp = self
            .client
            .post(req.url)
            .header("Content-Type", "application/json")
            .header("X-FinLab-Signature", req.signature)
            .header("X-FinLab-Event-Id", req.event_id)
            .body(req.body.to_vec())
            .send()
            .await
            .map_err(|e| SendFailure {
                http_status: None,
                // without_url: the URL may carry credentials we must not persist or log
                error: e.without_url().to_string(),
            })?;
        let status = resp.status();
        if status.is_success() {
            Ok(status.as_u16())
        } else {
            Err(SendFailure {
                http_status: Some(status.as_u16()),
                error: format!("non-2xx response: {status}"),
            })
        }
    }
}
