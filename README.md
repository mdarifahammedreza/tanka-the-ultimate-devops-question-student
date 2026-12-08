# TANKA — The Ultimate DevOps Question (student edition)

**FinLab** is a fake but production-shaped fintech platform. People sign up, open wallets, add money,
send money to each other and pay merchants. Merchants get signed webhooks, and every payment is
fraud-scored. It is built from **8 small services in 5 languages** and talks REST, GraphQL, gRPC,
events and webhooks, all on PostgreSQL (with replication), MongoDB (with sharding), NATS and Redis.

It exists for one reason: to be a **realistic system to practise DevOps on**.

It already **works on your laptop with Docker Compose**. Your capstone is to take it to production:
CI/CD, Kubernetes, AWS, GitOps, safe deployments and observability.

| Service | Language | What it does | Talks | Stores data in |
|---|---|---|---|---|
| `web` | React + nginx | The website you click around in | browser → gateway | – |
| `gateway` | Node.js | The single front door: login (JWT), validation, rate limiting | REST + GraphQL in, gRPC out | Redis |
| `user-svc` | Go | Accounts and passwords | gRPC | PostgreSQL `userdb` |
| `wallet-svc` | Go | Wallets and balances (double-entry ledger) | gRPC | PostgreSQL primary + read replica |
| `payment-svc` | Java (Spring Boot) | Transfers, merchant payments, refunds | gRPC, publishes events | PostgreSQL `paymentdb`, NATS |
| `fraud-svc` | Python | Gives every payment a risk score; blocks huge ones | gRPC | MongoDB |
| `notify-svc` | Rust | Sends signed webhooks to merchants, with retries | consumes events, HTTP out | MongoDB (shardable) |
| `merchant-sim` | Node.js | A pretend merchant that receives and verifies webhooks | HTTP | memory |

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

## Run it on your computer (no DevOps knowledge needed)

You only need **Docker**. Everything else (Go, Java, Python, Rust, Node, databases) runs *inside*
Docker, so you do not install any of it.

### 1. Install the tools (one time)

| You have | Install |
|---|---|
| Windows 10/11 | [Docker Desktop](https://www.docker.com/products/docker-desktop/) (keep "Use WSL 2" ticked) and [Git for Windows](https://git-scm.com/download/win) |
| macOS | [Docker Desktop](https://www.docker.com/products/docker-desktop/) (Intel or Apple Silicon) and Git (`xcode-select --install`) |
| Linux | [Docker Engine + Compose plugin](https://docs.docker.com/engine/install/) and `git` |

Then open Docker Desktop and wait until it says **Engine running**.
In *Settings → Resources*, give Docker at least **4 GB of memory**. You also need about **15 GB of free disk**.

Check it works. Open a terminal (Windows: **Git Bash**) and run:

```bash
docker --version
docker compose version
```

### 2. Get the code

```bash
git clone <this repository's URL>
cd <repository folder>
```

(Or click **Code → Download ZIP** on GitHub, unzip it, and open a terminal in that folder.)

### 3. Start everything

```bash
cp .env.example .env              # Windows Command Prompt: copy .env.example .env
docker compose up -d --build
```

The **first start takes 10–25 minutes**, because Docker downloads base images and compiles all eight
services. Later starts take seconds.

Check progress with:

```bash
docker compose ps
```

When every line says `Up` or `running` (databases say `healthy`), it is ready.

### 4. Use it

Open **http://localhost:8081** in your browser.

1. Click **"New here? Create an account"**, enter any email and a 10+ character password.
2. **Wallets** tab: click **New wallet**, then **Add money** (for example `500`).
3. To send money to someone, open a **private/incognito window**, create a second account and a wallet,
   and copy that wallet's ID (the **copy** link). Back in the first window, go to **Send**, paste the ID
   and send `25`.
4. Try sending `200000`. The **fraud service blocks it** (status `REJECTED`).
5. **Merchants** tab: create a merchant (keep the default webhook URL), then pay it from your wallet.
   Under **My merchant → Webhook log** you can see the webhook being delivered.
6. **Activity** tab: every payment, with its status and risk score.

| What | Address |
|---|---|
| Web app | http://localhost:8081 |
| API (REST + GraphQL) | http://localhost:8080 (spec: `services/gateway/openapi.yaml`) |
| Webhooks the merchant received | http://localhost:9000/events |
| NATS event-bus monitoring | http://localhost:8222 |

### 5. Check that everything really works (optional)

Linux, macOS, or Git Bash/WSL on Windows (needs `curl`, `jq` and `make`):

```bash
make smoke
```

It runs 18 automatic checks across every service and ends with `all 18 checks passed`.

### 6. Stop it

```bash
docker compose down        # stop; your data is kept
docker compose down -v     # stop AND delete all data (fresh start next time)
```

### If something goes wrong

| Problem | Fix |
|---|---|
| `port is already allocated` | Another program uses 8080, 8081, 9000 or 8222. Close it, or change the left-hand port in `docker-compose.yml` (for example `"18081:8080"`). |
| Build stops with `killed` / exit code 137 | Docker ran out of memory. Give it more in Docker Desktop → Settings → Resources. |
| A service keeps restarting | Run `docker compose logs <name>`, for example `docker compose logs payment-svc`. On the first start some services restart a few times while the databases come up; that is normal. |
| The page loads but login fails | The backend is still starting. Wait a minute, then reload. |
| You want a completely clean start | `docker compose down -v`, then `docker compose up -d --build` |

Handy extras: `make help` lists shortcuts. `make up-ha` starts MongoDB as a real sharded cluster.
`make logs s=gateway` follows one service's logs.

## Documentation

**New here? Start with the [study guide](docs/README.md).** It gives a reading order, a one-week plan and self-check questions.

| Doc | What |
|---|---|
| [docs/README.md](docs/README.md) | Study guide: what to read, in which order |
| [docs/DESIGN.md](docs/DESIGN.md) | Rules every service follows, flows, env vars, event and webhook formats |
| [docs/API.md](docs/API.md) | Every endpoint with copy-paste `curl` examples, GraphQL, webhooks |
| [docs/DATA.md](docs/DATA.md) | Tables, collections, ledger rules, replication, sharding |
| [docs/OPERATIONS.md](docs/OPERATIONS.md) | Inspecting the running system: logs, tracing, metrics, DB shells, NATS |
| [docs/GLOSSARY.md](docs/GLOSSARY.md) | Fintech and DevOps terms in plain words |
| `services/<name>/README.md` | Per service: purpose, files to read, settings, tests |
| [CONTRIBUTING.md](CONTRIBUTING.md) | Branches, commits, testing without installing compilers |
| [docs/LABS.md](docs/LABS.md) | The assignment and grading |

## What is in this repository

```text
.
├── services/                  the application, one folder per service
│   ├── web/                     React app + nginx config (the website)
│   ├── gateway/                 public API: REST routes, GraphQL, openapi.yaml
│   ├── user-svc/  wallet-svc/   Go services (cmd/ = entry point, internal/ = logic, gen/ = gRPC code)
│   ├── payment-svc/             Java / Spring Boot (pom.xml, src/main, src/test)
│   ├── fraud-svc/               Python (app/, tests/, pyproject.toml)
│   ├── notify-svc/              Rust (src/, Cargo.toml, build.rs)
│   └── merchant-sim/            demo merchant that receives webhooks
│       (every service has its own multi-stage Dockerfile, tests and linter config)
├── proto/                     gRPC contracts between services (Protocol Buffers, checked with buf)
├── docker-compose.yml         runs the whole platform locally
├── docker-compose.ha.yml      add-on: MongoDB as a sharded cluster (config server + 2 shards + mongos)
├── deploy/compose/            database bootstrap scripts (Postgres users, streaming replica, Mongo sharding)
├── scripts/smoke.sh           end-to-end test: 18 checks through the real API
├── Makefile                   shortcuts (make up, make smoke, make logs ...)
├── .env.example               settings and passwords for local use (copy to .env)
└── docs/
    ├── DESIGN.md              how the system works: flows, conventions, env vars, event and webhook formats
    └── LABS.md                your assignment: 12 labs, acceptance criteria, grading
```

### How a payment flows through the system

1. The browser calls the **gateway**, which checks your JWT and the request body.
2. The gateway asks **payment-svc** (gRPC) to make the payment.
3. payment-svc asks **fraud-svc** for a risk score. If the score is too high, the payment is `REJECTED`.
4. Otherwise payment-svc asks **wallet-svc** to move the money. The ledger writes one debit and one
   credit in a single database transaction, and the same idempotency key can never move money twice.
5. payment-svc publishes a `payments.completed` event to **NATS**.
6. **notify-svc** picks up the event and sends a signed webhook to the merchant, retrying if needed.
7. Every step logs JSON lines that share the same `request_id`, so one payment can be followed
   across all services.

## Your assignment

Start with **[`docs/LABS.md`](docs/LABS.md)**: 12 labs with acceptance criteria and a grading rubric.
Read [`docs/DESIGN.md`](docs/DESIGN.md) for how the system works.

Fork this repo and work in your fork using branches and pull requests, just like a real platform team.
