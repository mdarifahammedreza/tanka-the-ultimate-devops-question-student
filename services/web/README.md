# web

**Language:** React 19 + Vite 8, served by nginx (unprivileged)  ·  **Ports:** 8080 in the container (compose publishes 8081)

The browser app: sign in/up, wallets with top-up and ledger, transfers, merchants (create, pay, refund, webhook log) and activity. nginx serves the built files and proxies `/v1` and `/graphql` to the gateway, so the browser only ever talks to one origin and no CORS is needed.

## Read the code in this order

| File | Why |
|---|---|
| `src/App.jsx` | session handling (JWT in sessionStorage) and tabs |
| `src/api.js` | the gateway client; one place that understands the envelope |
| `src/money.js` | minor-unit formatting and parsing, plus idempotency keys (unit-tested) |
| `src/Send.jsx, src/Merchant.jsx` | one idempotency key per *intended* payment, so a double click cannot pay twice |
| `nginx.conf.template` | proxy, cache headers and Content-Security-Policy; `${GATEWAY_UPSTREAM}` is filled in at start |

## Configuration

`GATEWAY_UPSTREAM` (default `gateway:8080`). For local development: `GATEWAY_URL=http://localhost:8080 npm run dev`.

All configuration comes from environment variables (see [`docs/DESIGN.md`](../../docs/DESIGN.md) for the
full table). A missing required variable stops the service at startup.

## Test and lint

```bash
cd services/web
npm ci && npm run lint && npm test && npm run build
```

No local toolchain? See [`CONTRIBUTING.md`](../../CONTRIBUTING.md) for the Docker one-liner.

## Notes

Production image = static files + nginx only (no Node.js at runtime).
