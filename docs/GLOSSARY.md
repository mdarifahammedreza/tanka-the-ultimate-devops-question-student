# Glossary

Plain-language meanings of the terms used in this repository, grouped by topic.

## Money and payments

| Term | Meaning here |
|---|---|
| **Minor units** | The smallest unit of a currency: cents for USD, poisha for BDT. `2500` minor = 25.00. Amounts are integers because floats can't represent 0.1 exactly. |
| **Wallet** | An account that holds a balance in one currency. A user can have several. |
| **Ledger** | The permanent list of every money movement. Balances are a summary of it. |
| **Double-entry** | Every movement is written twice: a debit (−) on one wallet and a credit (+) on another. All entries always add up to zero, so money cannot appear or vanish. |
| **Append-only** | Rows are only ever added. A mistake is corrected with a new, opposite entry, never by editing history. |
| **SYSTEM wallet** | The wallet deposits come from. It stands in for money arriving from outside (a card or bank), so it is the only one allowed to go negative. |
| **Transfer** | User-to-user payment between two wallets of the same currency. |
| **Merchant** | A business that accepts payments. It has its own wallet and a webhook URL. |
| **Refund** | A new transfer from the merchant's wallet back to the payer. The original payment becomes `REFUNDED`. |
| **Idempotency key** | A unique string the client sends with a money request. Sending the same key again returns the first result and never charges twice, which makes retries safe. |
| **Risk score / fraud check** | A 0–100 number fraud-svc gives each payment. `ALLOW` (<50), `REVIEW` (50–79, allowed but flagged), `BLOCK` (≥80, rejected). |
| **Velocity rule** | "Too many payments too fast": more than 5 in 60 seconds raises the risk score. |
| **Fail closed** | If a safety check (fraud-svc) is down, refuse the payment rather than let it through unchecked. |
| **KYC tier** | "Know Your Customer" level. Real platforms limit what unverified users can do; here it is stored but not enforced. |

## APIs and communication

| Term | Meaning here |
|---|---|
| **Gateway / edge** | The only service the outside world talks to. It handles login, validation and rate limiting, then calls the internal services. |
| **REST** | HTTP + JSON API with resource URLs (`POST /v1/transfers`). |
| **OpenAPI** | A machine-readable description of a REST API (`openapi.yaml`). The gateway validates every request against it. |
| **GraphQL** | A single `/graphql` endpoint where the client chooses exactly which fields it wants. |
| **gRPC** | Fast, typed service-to-service calls over HTTP/2. |
| **Protocol Buffers (proto)** | The language for gRPC contracts (`proto/*.proto`). Code is generated from it for each language. |
| **buf** | A tool that lints `.proto` files and detects breaking changes. |
| **JWT** | A signed token that proves who you are. The gateway issues it at login and checks it on every request. |
| **Envelope** | The fixed response shape: `{data, request_id}` or `{error: {type, code, message, request_id}}`. |
| **Request ID** | A unique id per request, carried through every service and log line so one request can be traced. |
| **Rate limiting** | Capping how many requests a client may make per minute (here 100, counted in Redis). |
| **Internal token** | A shared secret every gRPC call must carry (`x-internal-token`), so random processes can't call services directly. |
| **Webhook** | An HTTP call *from* FinLab *to* the merchant when something happens (a payment completed). |
| **HMAC signature** | A hash of the webhook body made with a secret only FinLab and the merchant know. It proves who sent it and that nothing was changed. |
| **Replay attack** | Re-sending an old, valid message. The signed timestamp (300 s window) blocks it. |
| **Event / event bus** | A message saying "this happened" (`payments.completed`), published so other services can react without being called directly. |
| **NATS JetStream** | The event bus used here. It stores events durably until consumers acknowledge them. |
| **Stream / consumer / ack** | Stream = stored list of events. Consumer = a reader that remembers its position. Ack = "I've processed this one; don't send it again." |
| **Retry with backoff** | Try again after 1 s, 2 s, 4 s… so a struggling receiver gets breathing room. |

## Data

| Term | Meaning here |
|---|---|
| **Migration** | A versioned script that creates or changes database tables, applied automatically at startup. |
| **Transaction (DB)** | A group of writes that all succeed or all fail together. |
| **Row lock / `SELECT … FOR UPDATE`** | Locks rows so two transfers can't spend the same balance at once. |
| **Deadlock** | Two transactions each waiting for the other's lock. It is avoided by always locking in the same order. |
| **Primary / replica** | The primary accepts writes; a replica keeps a copy and serves reads. |
| **Streaming replication** | The primary sends its change log (WAL) to the replica continuously. |
| **Hot standby** | A replica that is read-only but can be promoted to primary if the primary dies. |
| **Replication lag** | How far behind the replica is. Reads from it can be slightly stale. |
| **Failover / promote** | Turning a replica into the new primary after the old one fails. |
| **Sharding** | Splitting one collection across several servers (shards) so it can grow beyond one machine. |
| **Shard key** | The field that decides which shard a document lives on (`hashed(merchant_id)`). |
| **mongos / config server** | mongos routes queries to the right shard; config servers remember which data lives where. |
| **TTL index** | A MongoDB index that deletes documents automatically after a set age. |

## Running and operating

| Term | Meaning here |
|---|---|
| **Container / image** | An image is a packaged app with everything it needs; a container is a running copy of one. |
| **Multi-stage Dockerfile** | One stage builds the code with compilers, and a small final stage carries only the result. |
| **Non-root container** | The app runs as an unprivileged user, so a break-in gets fewer powers. |
| **Docker Compose** | Runs many containers together from one file (`docker-compose.yml`). |
| **Liveness vs readiness** | Liveness: "Is it alive?" (`/healthz`; restart it if not). Readiness: "Can it take traffic now?" (`/readyz`; route around it if not). |
| **Graceful shutdown** | On SIGTERM, stop taking new work, finish in-flight requests, then exit. |
| **Structured logs** | Logs as JSON fields instead of free text, so tools can filter by `service`, `level` or `request_id`. |
| **Metrics / Prometheus** | Numbers over time (requests, errors, latency). Each service exposes them at `/metrics`. |
| **p95 latency** | 95 % of requests were faster than this. A better health signal than the average. |
| **CVE / image scan** | A known security vulnerability in a library; scanners (Trivy) list them for an image. |
| **12-factor config** | All configuration comes from environment variables, never baked into code or images. |
| **Smoke test** | A quick end-to-end check that the main flows work (`scripts/smoke.sh`). |
