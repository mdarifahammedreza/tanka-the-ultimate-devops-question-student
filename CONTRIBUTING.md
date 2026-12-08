# Contributing

## Workflow

1. Never commit to `main`. Branch from it: `feat/<thing>`, `fix/<thing>`, `ci/<thing>`, `docs/<thing>`.
2. Use [Conventional Commits](https://www.conventionalcommits.org): `feat(wallet-svc): …`, `fix(gateway): …`,
   `ci: …`, `docs: …`. One logical change per commit.
3. Open a pull request. Describe *what* changed, *why*, and *how you tested it*.
4. Merge only with green checks and a review.

## Before you push

```bash
make proto-lint     # if you touched proto/
make up && make smoke
```

Then run the tests and linter of every service you changed (below).

## Testing a service without installing its language

Each service can be tested with its official Docker image. Run these from the repository root.

| Service | Command |
|---|---|
| user-svc / wallet-svc (Go) | `docker run --rm -v "$PWD":/w -w /w/services/user-svc golang:1.26 go test ./...` |
| payment-svc (Java) | `docker run --rm -v "$PWD":/w -v finlab-m2:/root/.m2 -w /w/services/payment-svc maven:3.9-eclipse-temurin-21 mvn -B verify` |
| fraud-svc (Python) | `docker run --rm -v "$PWD":/w -w /w/services/fraud-svc python:3.12 sh -c 'pip install -q -e ".[dev]" && make lint test PY=python'` |
| notify-svc (Rust) | `docker run --rm -v "$PWD":/w -v finlab-cargo:/usr/local/cargo/registry -w /w/services/notify-svc rust:1-bookworm sh -c 'apt-get update -qq && apt-get install -y -qq protobuf-compiler && rustup component add clippy && cargo clippy --all-targets -- -D warnings && cargo test'` |
| gateway / merchant-sim / web (Node) | `docker run --rm -v "$PWD":/w -w /w/services/gateway node:22 sh -c 'npm ci && npm run lint && npm test'` |

Containers that run as root can leave root-owned files behind (for example `target/` or `node_modules/`).
To get them back: `docker run --rm -v "$PWD":/w alpine chown -R $(id -u):$(id -g) /w/services`.

If the language is installed locally, the same checks are shorter: `go test ./...`, `mvn verify`,
`make test`, `cargo test`, `npm test`.

## Code rules (from [docs/DESIGN.md](docs/DESIGN.md))

- Every HTTP response uses the envelope; every gRPC error uses a proper status code.
- Validate input in the service that owns it, even if the gateway already checked it.
- SQL is always parameterised. Never log passwords, tokens or secrets.
- Money is `int64` minor units; money-moving calls are idempotent.
- Config comes only from environment variables; a missing required variable stops startup.
- Changing a `.proto`? Keep it backward compatible (`buf breaking`); never reuse or renumber fields.
