from prometheus_client import Counter, Histogram

REQUESTS = Counter("fraud_svc_grpc_requests_total", "gRPC requests", ["method", "code"])
DURATION = Histogram("fraud_svc_grpc_request_duration_seconds", "gRPC request latency", ["method"])
