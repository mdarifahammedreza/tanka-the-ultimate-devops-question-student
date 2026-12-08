// tonic::Status is large by design; it is the framework's mandatory error type.
#![allow(clippy::result_large_err)]

mod config;
mod event;
mod grpc;
mod http;
mod logging;
mod metrics;
mod payment;
mod sender;
mod signer;
mod store;
mod worker;

pub mod pb {
    pub mod notify {
        tonic::include_proto!("fintech.notify.v1");
    }
    pub mod payment {
        tonic::include_proto!("fintech.payment.v1");
    }
}

use std::net::SocketAddr;
use std::sync::Arc;

use anyhow::{Context, Result};
use tokio::signal::unix::{signal, SignalKind};
use tokio_util::sync::CancellationToken;
use tracing::{error, info};

use crate::config::Config;
use crate::store::DeliveryStore;

#[tokio::main]
async fn main() {
    if let Err(e) = run().await {
        // logging may not be initialised yet when config fails
        eprintln!("{{\"level\":\"error\",\"service\":\"notify-svc\",\"msg\":\"fatal: {e:#}\"}}");
        std::process::exit(1);
    }
}

async fn run() -> Result<()> {
    let cfg = Config::from_env()?;
    logging::init(&cfg.log_level);
    let metrics = Arc::new(metrics::Metrics::new());

    let store = Arc::new(store::MongoStore::connect(&cfg.mongo_url).await.context("mongo")?);
    let store_dyn: Arc<dyn DeliveryStore> = store;
    let nats = async_nats::connect(&cfg.nats_url).await.context("nats")?;
    let js = async_nats::jetstream::new(nats.clone());

    let shutdown = CancellationToken::new();
    spawn_signal_listener(shutdown.clone())?;

    let worker = Arc::new(worker::Worker::new(
        store_dyn.clone(),
        Arc::new(sender::ReqwestSender::new()?),
        Arc::new(payment::PaymentClient::new(&cfg.payment_svc_addr, cfg.internal_token.clone())?),
        metrics.clone(),
        cfg.max_attempts,
    ));

    let (mut reporter, health) = tonic_health::server::health_reporter();
    reporter
        .set_serving::<pb::notify::notify_service_server::NotifyServiceServer<grpc::NotifyGrpc>>()
        .await;
    let guard = grpc::GuardLayer { token: Arc::new(cfg.internal_token.clone()), metrics: metrics.clone() };
    let grpc_addr = SocketAddr::from(([0, 0, 0, 0], cfg.grpc_port));
    let grpc_srv = tonic::transport::Server::builder()
        .layer(guard)
        .add_service(health)
        .add_service(pb::notify::notify_service_server::NotifyServiceServer::new(
            grpc::NotifyGrpc { store: store_dyn.clone() },
        ))
        .serve_with_shutdown(grpc_addr, shutdown.clone().cancelled_owned());

    let http_addr = SocketAddr::from(([0, 0, 0, 0], cfg.http_port));
    let listener = tokio::net::TcpListener::bind(http_addr).await.context("bind http")?;
    let ops = http::router(http::OpsState { store: store_dyn, nats, metrics });
    let sd = shutdown.clone();
    let http_srv = axum::serve(listener, ops).with_graceful_shutdown(async move { sd.cancelled().await });

    info!(grpc = %grpc_addr, http = %http_addr, "notify-svc started");
    let worker_task = worker.run(js, shutdown.clone());

    let (g, h, w) = tokio::join!(
        async { grpc_srv.await.map_err(anyhow::Error::from) },
        async { http_srv.await.map_err(anyhow::Error::from) },
        async {
            let r = worker_task.await;
            // a dead worker must take the process down so the orchestrator restarts it
            shutdown.cancel();
            r
        },
    );
    for r in [g, h, w] {
        if let Err(e) = r {
            error!(error = %e, "component failed");
            return Err(e);
        }
    }
    info!("shutdown complete");
    Ok(())
}

fn spawn_signal_listener(token: CancellationToken) -> Result<()> {
    let mut term = signal(SignalKind::terminate())?;
    let mut int = signal(SignalKind::interrupt())?;
    tokio::spawn(async move {
        tokio::select! {
            _ = term.recv() => {},
            _ = int.recv() => {},
        }
        info!("shutdown signal received");
        token.cancel();
    });
    Ok(())
}
