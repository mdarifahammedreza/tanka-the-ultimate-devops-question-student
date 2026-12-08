# payment-svc

**Language:** Java 21, Spring Boot 3.5 (grpc-java, Spring JDBC, Flyway, jnats, Micrometer)  ·  **Ports:** 50051 gRPC · 8080 ops (JDK HttpServer)

The orchestrator. For a transfer or merchant payment it stores a `PENDING` payment, asks fraud-svc for a risk score, asks wallet-svc to move the money, records the outcome and publishes an event to NATS. It also owns merchants (including their webhook secrets) and refunds.

## Read the code in this order

| File | Why |
|---|---|
| `service/PaymentProcessor.java` | the whole payment flow; start here |
| `domain/Payment.java` | the payment state machine (PENDING → COMPLETED / REJECTED / FAILED → REFUNDED) |
| `port/*.java` | interfaces the processor depends on: `RiskScorer`, `LedgerClient`, `EventPublisher` |
| `adapter/*.java` | their gRPC / NATS implementations |
| `grpc/PaymentGrpcService.java` | gRPC endpoints + error mapping |
| `validation/RequestValidator.java` | input rules |
| `store/Jdbc*Store.java` | SQL |
| `ops/OpsHttpServer.java` | `/healthz`, `/readyz`, `/metrics` without a servlet container |
| `src/main/resources/db/migration/` | Flyway migrations |

## Configuration

Required: `DATABASE_URL` (postgres://…; converted to JDBC), `INTERNAL_TOKEN`, `NATS_URL`, `FRAUD_SVC_ADDR`, `WALLET_SVC_ADDR`. Optional: `GRPC_PORT`, `HTTP_PORT`, `LOG_LEVEL`.

All configuration comes from environment variables (see [`docs/DESIGN.md`](../../docs/DESIGN.md) for the
full table). A missing required variable stops the service at startup.

## Test and lint

```bash
cd services/payment-svc
mvn -B verify
```

No local toolchain? See [`CONTRIBUTING.md`](../../CONTRIBUTING.md) for the Docker one-liner.

## Notes

Paths above are under `src/main/java/com/finlab/payment/`. If fraud-svc is unreachable the payment fails *closed* (`risk_unavailable`). Events are published after the DB commit (no outbox yet), so a failed publish is logged and counted but not retried; a good discussion point.
