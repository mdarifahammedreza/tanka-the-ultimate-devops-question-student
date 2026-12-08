# merchant-sim

**Language:** Node.js 22 (Express)  ·  **Ports:** 9000

A pretend merchant, used for demos and tests. It receives webhooks, verifies their signature and timestamp, and keeps the last 100 verified events in memory. It can be told to fail on purpose to exercise retries.

## Read the code in this order

| File | Why |
|---|---|
| `src/signature.js` | how a receiver must verify `X-FinLab-Signature` (constant-time compare, 300 s window, raw body) |
| `src/app.js` | routes: `POST /webhooks`, `GET /events`, `PUT /config` (admin), `/healthz`, `/metrics` |

## Configuration

Required: `ADMIN_TOKEN` (for `PUT /config`, header `X-Admin-Token`). Optional: `MERCHANT_WEBHOOK_SECRET`, `FAIL_RATE` (0–1), `PORT`, `LOG_LEVEL`.

All configuration comes from environment variables (see [`docs/DESIGN.md`](../../docs/DESIGN.md) for the
full table). A missing required variable stops the service at startup.

## Test and lint

```bash
cd services/merchant-sim
npm ci && npm run lint && npm test
```

No local toolchain? See [`CONTRIBUTING.md`](../../CONTRIBUTING.md) for the Docker one-liner.

## Notes

The smoke test sets the secret at runtime with `PUT /config`, because each new merchant gets a new secret.
