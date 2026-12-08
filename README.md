# TANKA — The Ultimate DevOps Question

**FinLab** is a fake but production-shaped fintech platform (wallets, transfers, merchant payments, signed webhooks, fraud scoring). It's built as a **single capstone project** for practicing the whole DevOps toolchain end to end.

| Service | Language | Talks |
|---|---|---|
| gateway | Node.js | REST + GraphQL (public), gRPC (internal) |
| user-svc | Go | gRPC · PostgreSQL |
| wallet-svc | Go | gRPC · PostgreSQL primary + replica |
| payment-svc | Java (Spring Boot) | gRPC · PostgreSQL · NATS |
| fraud-svc | Python | gRPC · MongoDB |
| notify-svc | Rust | gRPC · NATS · MongoDB (sharded) · webhooks |
| merchant-sim | Node.js | webhook receiver |

- Design & conventions: [`docs/DESIGN.md`](docs/DESIGN.md)
- Service contracts (Protocol Buffers, `buf`): [`proto/`](proto)
