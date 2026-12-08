# API reference

Everything outside the cluster talks to the **gateway** (compose: `http://localhost:8080`; the web app
proxies the same paths on `http://localhost:8081`). The machine-readable contract is
[`services/gateway/openapi.yaml`](../services/gateway/openapi.yaml), and the gateway rejects any request
that doesn't match it.

Behind the gateway, services talk gRPC. Those contracts are in [`proto/`](../proto).

## Conventions

| Rule | Detail |
|---|---|
| Envelope | Success: `{"data": …, "request_id": "…"}`. Failure: `{"error": {"type", "code", "message", "request_id"}}` |
| Auth | `Authorization: Bearer <JWT>` on everything except `/v1/auth/*`. Tokens last 1 hour. Your user id always comes from the token, never from the body. |
| Money | `amount_minor` is an integer in cents/poisha: `2500` = 25.00. Currency is `USD` or `BDT`. Allowed range is 1 to 100,000,000. |
| Idempotency | Money-moving calls **require** `Idempotency-Key` (8–64 chars, `A-Z a-z 0-9 _ -`). Re-sending the same key returns the original payment and never moves money twice. |
| Tracing | Send `X-Request-Id` (8–64 chars) or the gateway creates one. It is echoed back and appears in every service's logs. |
| Rate limit | 100 requests/minute per IP and per user. Over the limit you get `429 rate_limited` with a `Retry-After` header. |

Error `type` → HTTP status: `invalid_request` 400 (or 422 for business rules such as `insufficient_funds`),
`unauthenticated` 401, `forbidden` 403, `not_found` 404, `conflict` 409, `rate_limited` 429,
`internal` 500/503.

## Walkthrough with curl

Copy these blocks in order. They need `curl` and `jq`.

```bash
GW=http://localhost:8080
```

### Accounts

```bash
# Register (password 10–128 chars)
curl -s $GW/v1/auth/register -H 'Content-Type: application/json' \
  -d '{"email":"alice@example.com","password":"alice-password-1","full_name":"Alice"}' | jq

# Log in, keep the token
TOKEN=$(curl -s $GW/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"alice@example.com","password":"alice-password-1"}' | jq -r .data.token)

# Who am I?
curl -s $GW/v1/me -H "Authorization: Bearer $TOKEN" | jq
```

### Wallets

```bash
# Create a wallet (USD or BDT); keep its id
W1=$(curl -s $GW/v1/wallets -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"currency":"USD"}' | jq -r .data.id)

# Top up 1,000.00 (a fake card top-up from the SYSTEM wallet)
curl -s $GW/v1/wallets/$W1/deposits -H "Authorization: Bearer $TOKEN" \
  -H "Idempotency-Key: deposit-$RANDOM$RANDOM" -H 'Content-Type: application/json' \
  -d '{"amount_minor":100000,"reference":"first top-up"}' | jq

curl -s $GW/v1/wallets -H "Authorization: Bearer $TOKEN" | jq                      # all my wallets
curl -s $GW/v1/wallets/$W1 -H "Authorization: Bearer $TOKEN" | jq                  # one wallet
curl -s "$GW/v1/wallets/$W1/entries?limit=20" -H "Authorization: Bearer $TOKEN" | jq  # ledger (read replica)
```

### Transfers

```bash
# A second wallet to send to (same user here, for brevity)
W2=$(curl -s $GW/v1/wallets -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"currency":"USD"}' | jq -r .data.id)

KEY=transfer-$RANDOM$RANDOM
curl -s $GW/v1/transfers -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $KEY" \
  -H 'Content-Type: application/json' \
  -d "{\"from_wallet_id\":\"$W1\",\"to_wallet_id\":\"$W2\",\"amount_minor\":2500,\"currency\":\"USD\",\"note\":\"lunch\"}" | jq
```

Run the same command again with the same `$KEY`: you get the **same payment id** and the balance doesn't
change. A payment's `status` is `COMPLETED`, `REJECTED` (fraud block), `FAILED`
(`insufficient_funds`, `risk_unavailable`, `ledger_error`) or, later, `REFUNDED`.
Try `"amount_minor": 90000000` to see a `REJECTED` payment with risk score 80.

```bash
curl -s "$GW/v1/payments?limit=20" -H "Authorization: Bearer $TOKEN" | jq   # my payments, newest first
curl -s $GW/v1/payments/<payment-id> -H "Authorization: Bearer $TOKEN" | jq
```

### Merchants, payments, webhooks, refunds

```bash
# Create a merchant. The webhook secret is shown ONCE.
M=$(curl -s $GW/v1/merchants -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"name":"Alice Coffee","webhook_url":"http://merchant-sim:9000/webhooks","currency":"USD"}')
MID=$(echo "$M" | jq -r .data.merchant.id); SECRET=$(echo "$M" | jq -r .data.webhook_secret)

# Tell the demo merchant which secret to verify signatures with
curl -s -X PUT localhost:9000/config -H 'X-Admin-Token: merchant-admin-dev' \
  -H 'Content-Type: application/json' -d "{\"secret\":\"$SECRET\"}"

# Pay the merchant
PID=$(curl -s $GW/v1/merchant-payments -H "Authorization: Bearer $TOKEN" \
  -H "Idempotency-Key: mp-$RANDOM$RANDOM" -H 'Content-Type: application/json' \
  -d "{\"from_wallet_id\":\"$W1\",\"merchant_id\":\"$MID\",\"amount_minor\":1500,\"currency\":\"USD\"}" | jq -r .data.id)

curl -s localhost:9000/events | jq                                                     # webhook arrived?
curl -s $GW/v1/merchants/$MID/deliveries -H "Authorization: Bearer $TOKEN" | jq        # delivery log
curl -s -X POST $GW/v1/payments/$PID/refund -H "Authorization: Bearer $TOKEN" \
  -H "Idempotency-Key: rf-$RANDOM$RANDOM" | jq                                          # refund (merchant owner only)
```

## All REST routes

| Method | Path | Body | Notes |
|---|---|---|---|
| POST | `/v1/auth/register` | `email, password, full_name` | 409 if the email exists |
| POST | `/v1/auth/login` | `email, password` | → `{token, user}` |
| GET | `/v1/me` | – | current user |
| POST | `/v1/wallets` | `currency` | |
| GET | `/v1/wallets` | – | |
| GET | `/v1/wallets/{id}` | – | own wallets only |
| GET | `/v1/wallets/{id}/entries?limit=` | – | from the read replica; limit 1–100 |
| POST | `/v1/wallets/{id}/deposits` | `amount_minor, reference?` | Idempotency-Key |
| POST | `/v1/transfers` | `from_wallet_id, to_wallet_id, amount_minor, currency, note?` | Idempotency-Key |
| POST | `/v1/merchants` | `name, webhook_url, currency` | → `{merchant, webhook_secret}` |
| GET | `/v1/merchants/{id}` | – | owner only |
| GET | `/v1/merchants/{id}/deliveries?limit=` | – | owner only |
| POST | `/v1/merchant-payments` | `from_wallet_id, merchant_id, amount_minor, currency, note?` | Idempotency-Key |
| POST | `/v1/payments/{id}/refund` | – | Idempotency-Key; merchant owner only |
| GET | `/v1/payments?limit=` | – | payments you made |
| GET | `/v1/payments/{id}` | – | payer or merchant owner |
| GET | `/healthz`, `/readyz`, `/metrics` | – | operations, no auth |

## GraphQL

`POST /graphql` with the same Bearer token. Queries nested deeper than 6 levels are rejected.

```bash
curl -s $GW/graphql -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' -d '{
  "query": "{ me { email kyc_tier } wallets { id currency balance_minor } payments(limit: 5) { id status amount_minor } }"
}' | jq
```

| Query | Mutation |
|---|---|
| `me`, `wallets`, `wallet(id)`, `entries(walletId, limit)`, `payments(limit)`, `payment(id)`, `deliveries(merchantId, limit)` | `transfer(input: TransferInput!)`, `payMerchant(input: PayMerchantInput!)` |

Mutation inputs use camelCase: `idempotencyKey, fromWalletId, toWalletId | merchantId, amountMinor, currency, note`.
Result fields use snake_case, the same as REST. The `request_id` is returned in `extensions`.

## Webhooks (what a merchant receives)

`POST <webhook_url>` with the event JSON ([`DESIGN.md`](DESIGN.md) → *Event contract*) and headers:

```text
X-FinLab-Event-Id: <event id>
X-FinLab-Signature: t=<unix seconds>,v1=<hex HMAC-SHA256(secret, "<t>.<raw body>")>
```

A receiver must recompute the HMAC over the **raw** body, compare in constant time, and reject the
call if `t` is more than 300 s from now. Any non-2xx response is retried with backoff (1 s, 2 s, 4 s, …)
up to 5 attempts. See `services/merchant-sim/src/signature.js` for a reference implementation.
