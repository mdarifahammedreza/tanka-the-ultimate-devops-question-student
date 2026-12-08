# TANKA — The Ultimate DevOps Question (student edition)

**FinLab** is a fake but production-shaped fintech platform: wallets, transfers, merchant payments,
signed webhooks and fraud scoring, plus a web app. It already **works on your laptop with Docker Compose**.
Your capstone is to take it to production: CI/CD, Kubernetes, AWS, GitOps, safe deployments and observability.

| Service | Language | Talks |
|---|---|---|
| web | React + nginx | browser UI, proxies the API |
| gateway | Node.js | REST (OpenAPI) + GraphQL, gRPC to backends |
| user-svc | Go | gRPC · PostgreSQL |
| wallet-svc | Go | gRPC · PostgreSQL primary + streaming replica |
| payment-svc | Java (Spring Boot) | gRPC · PostgreSQL · NATS JetStream |
| fraud-svc | Python | gRPC · MongoDB |
| notify-svc | Rust | NATS · MongoDB (shardable) · signed webhooks |
| merchant-sim | Node.js | webhook receiver for demos |

## Architecture

```mermaid
flowchart LR
    browser(["Browser"]) -->|HTTPS| web["web<br/>React + nginx"]
    client(["API / merchant clients"]) -->|"REST · GraphQL"| gw
    web -->|"/v1 · /graphql"| gw["gateway<br/>Node.js<br/>JWT · OpenAPI · rate limit"]
    gw --- redis[("Redis<br/>rate limits")]

    gw -->|gRPC| user["user-svc<br/>Go"]
    gw -->|gRPC| wallet["wallet-svc<br/>Go · double-entry ledger"]
    gw -->|gRPC| pay["payment-svc<br/>Java · Spring Boot"]
    gw -->|gRPC| notify["notify-svc<br/>Rust"]

    pay -->|"gRPC Score"| fraud["fraud-svc<br/>Python"]
    pay -->|"gRPC PostTransfer"| wallet
    pay -->|"publish payments.*"| nats{{"NATS JetStream<br/>stream PAYMENTS"}}
    nats -->|"durable consumer"| notify
    notify -->|"gRPC webhook config"| pay
    notify -->|"HMAC-signed webhook + retries"| merchant["merchant-sim<br/>Node.js"]

    subgraph pg_main ["PostgreSQL pg-main"]
        userdb[("userdb")]
        paymentdb[("paymentdb")]
    end
    user --> userdb
    pay --> paymentdb

    subgraph pg_wallet ["PostgreSQL walletdb"]
        primary[("primary<br/>writes")] ==>|"streaming replication"| replica[("hot standby<br/>reads")]
    end
    wallet -->|writes| primary
    wallet -.->|"ledger history"| replica

    fraud --> mongo1[("MongoDB<br/>risk_events")]
    notify --> mongos[("MongoDB via mongos<br/>deliveries sharded on hashed merchant_id")]
```

Every service: `/healthz`, `/readyz`, `/metrics` on port 8080 · JSON logs with `request_id` ·
`x-internal-token` on all gRPC calls · one response envelope (`{data}` / `{error}`) · config only from env.

## Run it

```bash
cp .env.example .env
make up && make smoke        # 18 end-to-end checks
open http://localhost:8081   # web app
make up-ha && make smoke     # same, with a sharded MongoDB cluster
make help                    # all targets
```

## Your assignment

Start with **[`docs/LABS.md`](docs/LABS.md)**: 12 labs with acceptance criteria and a grading rubric.
Architecture, conventions, environment variables and the event/webhook contracts are in
[`docs/DESIGN.md`](docs/DESIGN.md). Service contracts are in [`proto/`](proto).

Fork this repo, then work in your fork using branches and PRs, just like a real platform team.
