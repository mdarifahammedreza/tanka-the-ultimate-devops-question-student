# notify-svc

**Language:** Rust (tokio, tonic, axum, async-nats, mongodb, reqwest)  ·  **Ports:** 50051 gRPC · 8080 ops

Delivers webhooks. It reads payment events from NATS JetStream, fetches the merchant's webhook URL and secret from payment-svc, signs the event with HMAC-SHA256, POSTs it and retries with exponential backoff. Every attempt is recorded in MongoDB, and the delivery log is served over gRPC.

## Read the code in this order

| File | Why |
|---|---|
| `src/worker.rs` | the consume → deliver → record → ack loop and the backoff schedule |
| `src/signer.rs` | the signature (unit-tested against a known vector) |
| `src/sender.rs` | HTTP delivery with a 5 s timeout |
| `src/store.rs` | MongoDB upserts and indexes that are safe under sharding |
| `src/event.rs` | event parsing and filtering (only MERCHANT payments get webhooks) |
| `src/grpc.rs` | `ListDeliveries` + the auth/metrics layer |
| `build.rs` | compiles the protos at build time |

## Configuration

Required: `INTERNAL_TOKEN`, `MONGO_URL`, `NATS_URL`, `PAYMENT_SVC_ADDR`. Optional: `WEBHOOK_MAX_ATTEMPTS` (5), `GRPC_PORT`, `HTTP_PORT`, `LOG_LEVEL`.

All configuration comes from environment variables (see [`docs/DESIGN.md`](../../docs/DESIGN.md) for the
full table). A missing required variable stops the service at startup.

## Test and lint

```bash
cd services/notify-svc
cargo clippy --all-targets -- -D warnings && cargo test
```

No local toolchain? See [`CONTRIBUTING.md`](../../CONTRIBUTING.md) for the Docker one-liner.

## Notes

Building needs `protoc` (`protobuf-compiler`). A message is acked only after its final state is saved, so a crash means redelivery, never a lost webhook. The upsert on `{merchant_id, event_id}` prevents duplicates.
