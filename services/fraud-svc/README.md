# fraud-svc

**Language:** Python 3.12 (grpcio aio, FastAPI for ops, pymongo async)  ·  **Ports:** 50051 gRPC · 8080 ops

Scores every payment 0–100 with simple rules (large amount, very large amount, velocity) and answers `ALLOW`, `REVIEW` or `BLOCK`. Each decision is stored in MongoDB, which also powers the velocity rule.

## Read the code in this order

| File | Why |
|---|---|
| `app/engine.py` | `RiskEngine`: the rules, pure and with no I/O (easiest file to unit-test) |
| `app/servicer.py` | the gRPC `Score` endpoint |
| `app/store.py` | `EventStore` interface + MongoDB implementation and indexes |
| `app/interceptor.py` | internal-token check, request id, metrics |
| `app/main.py` | runs the gRPC server and the FastAPI ops server in one asyncio loop |

## Configuration

Required: `INTERNAL_TOKEN`, `MONGO_URL`. Optional: `MONGO_DB` (fraud), `GRPC_PORT`, `HTTP_PORT`, `LOG_LEVEL`, `SHUTDOWN_GRACE_SECONDS`.

All configuration comes from environment variables (see [`docs/DESIGN.md`](../../docs/DESIGN.md) for the
full table). A missing required variable stops the service at startup.

## Test and lint

```bash
cd services/fraud-svc
pip install -e ".[dev]" && make lint test
```

No local toolchain? See [`CONTRIBUTING.md`](../../CONTRIBUTING.md) for the Docker one-liner.

## Notes

Python gRPC code is generated at build time (`make gen`) and is not committed. Rules and thresholds are listed in [`docs/DESIGN.md`](../../docs/DESIGN.md) → *Fraud rules*.
