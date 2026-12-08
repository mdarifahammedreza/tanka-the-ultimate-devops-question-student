# user-svc

**Language:** Go 1.26 (grpc-go, pgx, bcrypt)  ·  **Ports:** 50051 gRPC · 8080 ops

Accounts. Registers users (email stored lowercase, bcrypt password hash), checks credentials at login and returns user profiles. It does **not** issue tokens; the gateway signs the JWT after a successful `Login`.

## Read the code in this order

| File | Why |
|---|---|
| `cmd/user-svc/main.go` | wiring: config, DB pool, migrations, gRPC + HTTP servers, SIGTERM |
| `internal/user/validate.go` | input rules (email, password 10–128, name) |
| `internal/user/service.go` | register/login logic; same error for unknown email and wrong password |
| `internal/user/postgres.go` | SQL (parameterised only) |
| `internal/user/migrations/` | table definitions |
| `internal/platform/interceptor.go` | internal-token check, request id, metrics: shared pattern with wallet-svc |

## Configuration

Required: `DATABASE_URL`, `INTERNAL_TOKEN`. Optional: `GRPC_PORT`, `HTTP_PORT`, `LOG_LEVEL`.

All configuration comes from environment variables (see [`docs/DESIGN.md`](../../docs/DESIGN.md) for the
full table). A missing required variable stops the service at startup.

## Test and lint

```bash
cd services/user-svc
go vet ./... && go test ./...
```

No local toolchain? See [`CONTRIBUTING.md`](../../CONTRIBUTING.md) for the Docker one-liner.

## Notes

Generated gRPC code lives in `gen/` (regenerate with `make gen`). Lint config: `.golangci.yml`.
