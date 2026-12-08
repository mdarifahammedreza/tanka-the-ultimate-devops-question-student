use prometheus::{CounterVec, HistogramOpts, HistogramVec, Opts, Registry, TextEncoder};

pub struct Metrics {
    registry: Registry,
    pub grpc_requests: CounterVec,
    pub grpc_duration: HistogramVec,
    pub deliveries: CounterVec,
}

impl Metrics {
    pub fn new() -> Self {
        let registry = Registry::new();
        let grpc_requests = CounterVec::new(
            Opts::new("notify_svc_grpc_requests_total", "gRPC requests by method and code"),
            &["method", "code"],
        )
        .expect("valid metric");
        let grpc_duration = HistogramVec::new(
            HistogramOpts::new(
                "notify_svc_grpc_request_duration_seconds",
                "gRPC request duration",
            ),
            &["method"],
        )
        .expect("valid metric");
        let deliveries = CounterVec::new(
            Opts::new("notify_svc_webhook_deliveries_total", "Final webhook delivery outcomes"),
            &["status"],
        )
        .expect("valid metric");
        for c in [
            Box::new(grpc_requests.clone()) as Box<dyn prometheus::core::Collector>,
            Box::new(grpc_duration.clone()),
            Box::new(deliveries.clone()),
        ] {
            registry.register(c).expect("register metric");
        }
        Self { registry, grpc_requests, grpc_duration, deliveries }
    }

    pub fn render(&self) -> String {
        TextEncoder::new()
            .encode_to_string(&self.registry.gather())
            .unwrap_or_default()
    }
}
