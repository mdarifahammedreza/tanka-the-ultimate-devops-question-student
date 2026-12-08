use anyhow::{anyhow, Result};
use async_trait::async_trait;
use tonic::transport::Endpoint;
use tonic::Request;

use crate::pb::payment::payment_service_client::PaymentServiceClient;
use crate::pb::payment::GetMerchantWebhookConfigRequest;
use crate::worker::{WebhookConfig, WebhookConfigSource};

pub struct PaymentClient {
    client: PaymentServiceClient<tonic::transport::Channel>,
    token: String,
}

impl PaymentClient {
    pub fn new(addr: &str, token: String) -> Result<Self> {
        let uri = if addr.contains("://") { addr.to_string() } else { format!("http://{addr}") };
        let channel = Endpoint::from_shared(uri)?
            .connect_timeout(std::time::Duration::from_secs(3))
            .timeout(std::time::Duration::from_secs(5))
            .connect_lazy();
        Ok(Self { client: PaymentServiceClient::new(channel), token })
    }
}

#[async_trait]
impl WebhookConfigSource for PaymentClient {
    async fn get(&self, merchant_id: &str, request_id: &str) -> Result<WebhookConfig> {
        let mut req = Request::new(GetMerchantWebhookConfigRequest {
            merchant_id: merchant_id.to_string(),
        });
        req.metadata_mut().insert("x-internal-token", self.token.parse()?);
        req.metadata_mut().insert("x-request-id", request_id.parse()?);
        let resp = self
            .client
            .clone()
            .get_merchant_webhook_config(req)
            .await
            .map_err(|s| anyhow!("payment-svc: {:?}: {}", s.code(), s.message()))?
            .into_inner();
        Ok(WebhookConfig { url: resp.webhook_url, secret: resp.webhook_secret })
    }
}
