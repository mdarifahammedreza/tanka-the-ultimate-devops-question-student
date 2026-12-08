# wallet-svc

**Language:** Go 1.26 (grpc-go, pgx)  ·  **Ports:** 50051 gRPC · 8080 ops

The ledger: wallets, balances, deposits and transfers, using double-entry bookkeeping. This is where money actually moves. It writes to the Postgres primary and serves ledger history from the read replica.

## Read the code in this order

| File | Why |
|---|---|
| `internal/ledger/ledger.go` | the `Ledger` type: transfer/deposit rules, idempotency |
| `internal/ledger/validate.go` | amount, currency and id rules |
| `internal/pgstore/tx.go` | the transaction: lock both wallets in id order, check balance, write 2 entries |
| `internal/pgstore/migrations/001_ledger.sql` | tables, constraints, append-only triggers |
| `internal/grpcapi/handler.go` | gRPC ↔ domain; error → status code mapping |
| `internal/ledger/integration_test.go` | 40 concurrent opposing transfers: no deadlock, money conserved |

## Configuration

Required: `DATABASE_URL` (primary), `INTERNAL_TOKEN`. Optional: `DATABASE_REPLICA_URL` (falls back to primary), `GRPC_PORT`, `HTTP_PORT`, `LOG_LEVEL`.

All configuration comes from environment variables (see [`docs/DESIGN.md`](../../docs/DESIGN.md) for the
full table). A missing required variable stops the service at startup.

## Test and lint

```bash
cd services/wallet-svc
go vet ./... && go test ./...
```

No local toolchain? See [`CONTRIBUTING.md`](../../CONTRIBUTING.md) for the Docker one-liner.

## Notes

The integration test runs only when `WALLET_TEST_DATABASE_URL` points at a throwaway Postgres. See [`docs/DATA.md`](../../docs/DATA.md) for the ledger rules.
