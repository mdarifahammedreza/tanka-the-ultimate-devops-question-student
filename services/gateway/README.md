# gateway

**Language:** Node.js 22 (Express 5, graphql-http, @grpc/grpc-js)  ·  **Ports:** 8080 (HTTP: API + ops)

The public front door. Every outside request enters here: it checks the JWT, validates the body against `openapi.yaml`, applies the Redis rate limit, then calls the right backend over gRPC and turns the answer (or gRPC error) into the standard JSON envelope. It also serves GraphQL. It holds no business logic and no database of its own.

## Read the code in this order

| File | Why |
|---|---|
| `src/server.js` | start-up and graceful shutdown |
| `src/app.js` | middleware order: request id → metrics → rate limit → OpenAPI validation → auth → routes |
| `src/routes/*.js` | one file per resource; each handler is a thin gRPC call |
| `src/errors.js` | gRPC status → HTTP status + envelope (the most important mapping in the system) |
| `src/grpc.js` | loads `proto/` at runtime, adds `x-internal-token` + `x-request-id` metadata and 5 s deadlines |
| `src/middleware/auth.js` | JWT check; the user id always comes from the token |
| `src/graphql/` | schema, resolvers, query-depth limit |
| `openapi.yaml` | the REST contract |

## Configuration

Required: `JWT_SECRET` (32+ chars), `INTERNAL_TOKEN`, `REDIS_URL`, `USER_SVC_ADDR`, `WALLET_SVC_ADDR`, `PAYMENT_SVC_ADDR`, `FRAUD_SVC_ADDR`, `NOTIFY_SVC_ADDR`. Optional: `PORT`, `LOG_LEVEL`, `RATE_LIMIT_PER_MIN` (100), `PROTO_DIR`, `GRPC_TIMEOUT_MS`, `TRUST_PROXY`.

All configuration comes from environment variables (see [`docs/DESIGN.md`](../../docs/DESIGN.md) for the
full table). A missing required variable stops the service at startup.

## Test and lint

```bash
cd services/gateway
npm ci && npm run lint && npm test
```

No local toolchain? See [`CONTRIBUTING.md`](../../CONTRIBUTING.md) for the Docker one-liner.

## Notes

`/readyz` calls the standard gRPC health check of every backend plus a Redis ping. Rate limiting fails *open* if Redis is down, so the API stays usable.
