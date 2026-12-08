# Looking inside the running system

All commands run from the repository root while the stack is up (`make up`). Nothing here changes data
unless it says so.

## Is everything up?

```bash
docker compose ps                         # every service Up; databases (healthy)
curl -s localhost:8080/readyz | jq        # gateway: can it reach every backend?
```

Every service has the same three operations endpoints on its port 8080:

| Endpoint | Answers | Used by |
|---|---|---|
| `/healthz` | "Is the process alive?" Never checks dependencies. | liveness probes: restart if this fails |
| `/readyz` | "Can I serve traffic right now?" Checks DB, NATS, downstream services. | readiness probes: stop sending traffic if this fails |
| `/metrics` | Prometheus text format | Prometheus |

Only the gateway (8080), merchant-sim (9000) and web (8081) are published to your machine. To reach the
others, ask from inside the Docker network:

```bash
docker compose exec gateway wget -qO- http://payment-svc:8080/readyz
docker compose exec gateway wget -qO- http://wallet-svc:8080/metrics | grep wallet_svc_grpc_requests_total
```

## Logs and request tracing

Every service writes **one JSON object per line** to stdout, with at least `ts`, `level`, `service`,
`msg` and `request_id`.

```bash
docker compose logs -f gateway                            # follow one service
docker compose logs --since 5m payment-svc | grep -i error
```

Follow one request through the whole system:

```bash
RID=trace-$RANDOM$RANDOM
curl -s localhost:8080/v1/auth/login -H "X-Request-Id: $RID" -H 'Content-Type: application/json' \
  -d '{"email":"nobody@example.com","password":"wrong-password"}' >/dev/null
docker compose logs | grep "$RID"
```

The gateway passes `X-Request-Id` to every gRPC call as `x-request-id` metadata, so the same id shows up
in each service that took part. Logs never contain passwords, tokens or webhook secrets. If you ever see
one, that is a security bug.

## Metrics

| Service | Request counter | Latency histogram |
|---|---|---|
| gateway | `http_requests_total{method,route,status}` | `http_request_duration_seconds` |
| user / wallet / payment / fraud / notify | `<svc>_grpc_requests_total{method,code}` (e.g. `wallet_svc_…`) | `<svc>_grpc_request_duration_seconds` |
| notify-svc | `notify_svc_webhook_deliveries_total` | – |

```bash
curl -s localhost:8080/metrics | grep '^http_requests_total' | head
```

## PostgreSQL

```bash
# shells (superuser "postgres", password from .env)
docker compose exec pg-wallet psql -U postgres -d walletdb
docker compose exec pg-main   psql -U postgres -d paymentdb      # or -d userdb

# money is conserved: always 0
docker compose exec pg-wallet psql -U postgres -d walletdb -c "SELECT SUM(amount_minor) FROM ledger_entries;"

# every wallet's balance equals the sum of its entries (expect 0 rows)
docker compose exec pg-wallet psql -U postgres -d walletdb -c "
  SELECT w.id, w.balance_minor, COALESCE(SUM(e.amount_minor),0) AS ledger
  FROM wallets w LEFT JOIN ledger_entries e ON e.wallet_id = w.id
  GROUP BY w.id HAVING w.balance_minor <> COALESCE(SUM(e.amount_minor),0);"

# the ledger is append-only (this is SUPPOSED to fail)
docker compose exec pg-wallet psql -U postgres -d walletdb -c "DELETE FROM ledger_entries WHERE id = 1;"

# latest payments
docker compose exec pg-main psql -U postgres -d paymentdb -c \
  "SELECT type, status, amount_minor, risk_score, failure_reason FROM payments ORDER BY created_at DESC LIMIT 5;"
```

### Replication

```bash
# on the primary: who is streaming from me, and how far behind?
docker compose exec pg-wallet psql -U postgres -c \
  "SELECT client_addr, state, sent_lsn, replay_lsn, replay_lag FROM pg_stat_replication;"

# on the replica: am I a standby? (t = yes) and how stale am I?
docker compose exec pg-wallet-replica psql -U postgres -c \
  "SELECT pg_is_in_recovery(), now() - pg_last_xact_replay_timestamp() AS lag;"

# a standby refuses writes (this is SUPPOSED to fail)
docker compose exec pg-wallet-replica psql -U postgres -d walletdb -c "CREATE TABLE t(x int);"
```

## MongoDB

```bash
docker compose exec mongo mongosh --quiet fraud --eval 'db.risk_events.find({}, {_id:0, user_id:1, score:1, decision:1, reasons:1}).sort({created_at:-1}).limit(5).toArray()'
docker compose exec mongo mongosh --quiet notify --eval 'db.deliveries.find({}, {_id:0, event_type:1, status:1, attempts:1, last_http_status:1}).limit(5).toArray()'
```

With the sharded profile (`make up-ha`), ask the router instead:

```bash
docker compose -f docker-compose.yml -f docker-compose.ha.yml exec mongos mongosh --quiet --eval 'sh.status()'
docker compose -f docker-compose.yml -f docker-compose.ha.yml exec mongos mongosh --quiet notify --eval 'db.deliveries.getShardDistribution()'
```

## NATS JetStream

Open http://localhost:8222 for the monitor, or:

```bash
curl -s 'localhost:8222/jsz?streams=true&consumers=true' | \
  jq '.account_details[0].stream_detail[] | {stream: .name, messages: .state.messages, consumers: [.consumer_detail[] | {name, pending: .num_pending, unacked: .num_ack_pending}]}'
```

`pending` greater than 0 means notify-svc is behind. `unacked` greater than 0 means deliveries are in
progress or retrying.

## Webhooks

```bash
curl -s localhost:9000/events | jq '.data[] | {event_id, type: .event.type, payment: .event.data.id}'
```

Make the demo merchant fail on purpose to watch retries: in `docker-compose.yml` set merchant-sim's
`FAIL_RATE: "0.7"` (70 % of calls return 500), then `docker compose up -d merchant-sim` and pay a merchant.
The delivery log in the web app shows the attempts climbing.

## Breaking things safely

```bash
docker compose stop fraud-svc      # payments now FAIL with risk_unavailable (fail closed)
docker compose start fraud-svc     # recovers on its own
docker compose restart payment-svc # watch the gateway's /readyz while it comes back
```

For a completely fresh start: `docker compose down -v && docker compose up -d --build`.
