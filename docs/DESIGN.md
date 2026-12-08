# FinLab — Design Spec

A thin but production-shaped wallet/payments platform used as a single DevOps capstone.
Phase 1 is a **fully working reference app** (the "answer key"). Later phases break it for labs.

## Services

| Service | Lang | Ports | Talks to | Data |
|---|---|---|---|---|
| `gateway` | Node.js (Express + GraphQL) | HTTP 8080 | all gRPC services | Redis (rate limit, idempotency cache) |
| `user-svc` | Go | gRPC 50051, HTTP 8080 (health/metrics) | — | Postgres `userdb` |
| `wallet-svc` | Go | gRPC 50051, HTTP 8080 | — | Postgres `walletdb` primary (writes) + replica (reads) |
| `payment-svc` | Java 21 (Spring Boot 3) | gRPC 50051, HTTP 8080 | fraud-svc, wallet-svc, NATS | Postgres `paymentdb` |
| `fraud-svc` | Python 3.12 (grpcio + FastAPI) | gRPC 50051, HTTP 8080 | — | MongoDB `fraud.risk_events` |
| `notify-svc` | Rust (tonic + axum) | gRPC 50051, HTTP 8080 | payment-svc, NATS, merchants | MongoDB `notify.deliveries` (sharded on `merchant_id` in HA profile) |
| `merchant-sim` | Node.js | HTTP 9000 | — | in-memory |

Events: NATS JetStream stream `PAYMENTS`, subjects `payments.completed`, `payments.refunded`.

## Flows

**Transfer** — gateway → payment-svc.Transfer → insert payment `PENDING` → fraud-svc.Score →
`BLOCK` ⇒ `REJECTED`; else wallet-svc.PostTransfer(idempotency_key = payment id) ⇒ `COMPLETED`
→ publish `payments.completed`.

**Merchant payment** — same as transfer, destination = merchant's wallet, `type = MERCHANT`.
notify-svc consumes the event, fetches webhook config via payment-svc.GetMerchantWebhookConfig,
POSTs a signed webhook to the merchant, retries with backoff, records every attempt.

**Refund** — only the merchant owner; wallet transfer merchant → payer; status `REFUNDED`;
publish `payments.refunded`.

## Cross-cutting conventions (every service)

1. **Response envelope** (HTTP): success `{"data": ..., "request_id": "..."}`; failure
   `{"error": {"type","code","message","request_id"}}`. `type` ∈ `invalid_request`,
   `unauthenticated`, `forbidden`, `not_found`, `conflict`, `rate_limited`, `internal`.
2. **gRPC errors** use standard status codes (INVALID_ARGUMENT, NOT_FOUND, PERMISSION_DENIED,
   ALREADY_EXISTS, FAILED_PRECONDITION, UNAUTHENTICATED, INTERNAL). Gateway maps them to the envelope.
3. **Internal auth**: every gRPC call carries metadata `x-internal-token: <INTERNAL_TOKEN>`; every
   gRPC server rejects calls without it (UNAUTHENTICATED). Health RPCs excepted.
4. **Request ID**: gateway generates/accepts `X-Request-Id`, forwards as gRPC metadata
   `x-request-id`; every log line includes it.
5. **Logs**: one JSON object per line on stdout: `ts`, `level`, `service`, `msg`, `request_id`, extras.
   Never log passwords, tokens, secrets.
6. **HTTP ops endpoints** on port 8080 for every service: `GET /healthz` (process alive),
   `GET /readyz` (deps reachable), `GET /metrics` (Prometheus). Metrics include
   `<svc>_grpc_requests_total{method,code}` and `<svc>_grpc_request_duration_seconds` histogram.
7. **Config only via env vars** (see table below). Fail fast on missing required config.
8. **Money**: `int64` minor units (`amount_minor`), currency ISO-4217 3 letters; only `USD` and `BDT`
   accepted. Amount must be `> 0` and `<= 100_000_000`.
9. **Idempotency**: every money-moving call takes an `idempotency_key` (8–64 chars `[A-Za-z0-9_-]`).
   Same key + same caller ⇒ return the original result, never move money twice.
10. **Validation** happens in the owning service even if the gateway already validated.
11. **Migrations**: plain SQL, applied at startup, idempotent (`CREATE TABLE IF NOT EXISTS`).
12. **Graceful shutdown** on SIGTERM (finish in-flight, close DB) — matters for K8s.
13. **Containers**: multi-stage Dockerfile at `services/<svc>/Dockerfile`, **build context = repo root**
    (so `proto/` is available), non-root user, `EXPOSE`d ports, no secrets baked in.

## Environment variables

| Var | Used by | Example |
|---|---|---|
| `INTERNAL_TOKEN` | all | `dev-internal-token` |
| `LOG_LEVEL` | all | `info` |
| `GRPC_PORT` / `HTTP_PORT` | backend svcs | `50051` / `8080` |
| `DATABASE_URL` | user, payment | `postgres://user:pass@host:5432/userdb?sslmode=disable` |
| `DATABASE_URL` / `DATABASE_REPLICA_URL` | wallet | primary / replica |
| `MONGO_URL` | fraud, notify | `mongodb://mongo:27017` |
| `NATS_URL` | payment, notify | `nats://nats:4222` |
| `REDIS_URL` | gateway | `redis://redis:6379` |
| `JWT_SECRET` | gateway | ≥32 chars |
| `USER_SVC_ADDR`, `WALLET_SVC_ADDR`, `PAYMENT_SVC_ADDR`, `FRAUD_SVC_ADDR`, `NOTIFY_SVC_ADDR` | callers | `wallet-svc:50051` |
| `WEBHOOK_MAX_ATTEMPTS` | notify | `5` |
| `MERCHANT_WEBHOOK_SECRET` | merchant-sim | shared secret printed at merchant creation |

## Event contract (NATS JetStream)

- Stream `PAYMENTS`, subjects `payments.>`, file storage, created idempotently by **payment-svc** on startup
  (notify-svc also ensures it exists before subscribing).
- payment-svc publishes after the payment row is committed, with header `Nats-Msg-Id: <event id>` (dedupe).
- notify-svc uses durable pull consumer `notify-svc`, explicit ack, acks only after the delivery is
  recorded (delivered or permanently failed). Ignores events whose `data.type != "MERCHANT"`.
- Message body (JSON, snake_case, same field names as the `Payment` proto message):

```json
{"id":"<uuid event id>","type":"payments.completed","created_at":"<RFC3339>",
 "data":{"id":"...","type":"MERCHANT","status":"COMPLETED","user_id":"...","from_wallet_id":"...",
         "to_wallet_id":"...","merchant_id":"...","amount_minor":1500,"currency":"USD","note":"",
         "risk_score":0,"risk_decision":"ALLOW","failure_reason":"","ledger_txn_id":"...",
         "created_at":"...","updated_at":"..."}}
```

This exact JSON is also the webhook body notify-svc POSTs to the merchant.

## Webhook signature

Header `X-FinLab-Signature: t=<unix>,v1=<hex hmac_sha256(secret, "<t>.<raw body>")>`,
header `X-FinLab-Event-Id: <event id>`. Receivers reject if `|now - t| > 300s`.
Body: `{"id","type","created_at","data":{payment}}`.

## Fraud rules (fraud-svc)

score starts 0; `amount_minor > 1_000_000` +50; `> 10_000_000` +30 more; more than 5 scored
events for the same user in the last 60s +40; capped at 100.
`score >= 80` ⇒ `BLOCK`, `>= 50` ⇒ `REVIEW` (still allowed, flagged), else `ALLOW`.

## Data practice

- Postgres streaming replication: `pg-wallet` primary → `pg-wallet-replica` (hot standby).
  wallet-svc `ListEntries` reads from replica.
- MongoDB: single node by default; `ha` compose profile runs config server RS + 2 shard RS + mongos,
  `notify.deliveries` sharded on `{merchant_id: "hashed"}`.

## Out of scope (Phase 1)

Real card processing, KYC documents, multi-currency FX, UI. Infra (K8s/Terraform/CI/ArgoCD/
observability) is Phase 2, built on top of this app.
