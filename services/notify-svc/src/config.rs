use anyhow::{bail, Context, Result};

#[derive(Clone)]
pub struct Config {
    pub internal_token: String,
    pub mongo_url: String,
    pub nats_url: String,
    pub payment_svc_addr: String,
    pub grpc_port: u16,
    pub http_port: u16,
    pub log_level: String,
    pub max_attempts: u32,
}

fn required(name: &str) -> Result<String> {
    match std::env::var(name) {
        Ok(v) if !v.is_empty() => Ok(v),
        _ => bail!("missing required env var {name}"),
    }
}

fn parsed<T: std::str::FromStr>(name: &str, default: T) -> Result<T> {
    match std::env::var(name) {
        Ok(v) if !v.is_empty() => v.parse().map_err(|_| anyhow::anyhow!("invalid {name}")),
        _ => Ok(default),
    }
}

impl Config {
    pub fn from_env() -> Result<Self> {
        let max_attempts: u32 = parsed("WEBHOOK_MAX_ATTEMPTS", 5)?;
        if max_attempts == 0 {
            bail!("WEBHOOK_MAX_ATTEMPTS must be >= 1");
        }
        Ok(Self {
            internal_token: required("INTERNAL_TOKEN")?,
            mongo_url: required("MONGO_URL")?,
            nats_url: required("NATS_URL")?,
            payment_svc_addr: required("PAYMENT_SVC_ADDR")?,
            grpc_port: parsed("GRPC_PORT", 50051).context("GRPC_PORT")?,
            http_port: parsed("HTTP_PORT", 8080).context("HTTP_PORT")?,
            log_level: std::env::var("LOG_LEVEL").unwrap_or_else(|_| "info".into()),
            max_attempts,
        })
    }
}
