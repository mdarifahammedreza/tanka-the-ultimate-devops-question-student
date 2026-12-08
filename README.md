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
