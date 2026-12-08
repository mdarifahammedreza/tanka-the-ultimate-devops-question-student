# Data model

Each service owns its data. No service reads another service's database; it asks over gRPC instead.
This is the most important boundary in the system.

| Store | Owner | Database / collection | Where it runs (compose) |
|---|---|---|---|
| PostgreSQL | user-svc | `userdb` | `pg-main` |
| PostgreSQL | payment-svc | `paymentdb` | `pg-main` |
| PostgreSQL | wallet-svc | `walletdb` (writes) | `pg-wallet` (primary) |
| PostgreSQL | wallet-svc | `walletdb` (reads) | `pg-wallet-replica` (hot standby) |
| MongoDB | fraud-svc | `fraud.risk_events` | `mongo` |
| MongoDB | notify-svc | `notify.deliveries` | `mongo`, or the sharded cluster with `make up-ha` |
| NATS JetStream | payment-svc → notify-svc | stream `PAYMENTS` | `nats` |
| Redis | gateway | rate-limit counters | `redis` |

Each Postgres database has its own login role (`user_svc`, `payment_svc`, `wallet_svc`), created by
`deploy/compose/postgres/init-*.sh`. Tables are created by the services at startup (migrations).

## userdb (user-svc)

`users`: `id` UUID PK · `email` unique, stored lowercase · `password_hash` (bcrypt over a SHA-256
pre-hash, so long passwords work) · `full_name` · `kyc_tier` 0–2 (new users get 1) · `created_at`.

## walletdb (wallet-svc) — the double-entry ledger

| Table | Columns | Meaning |
|---|---|---|
| `wallets` | `id`, `owner_id`, `currency`, `balance_minor`, `created_at` | One per wallet. A CHECK forbids a negative balance, except for the `SYSTEM` wallets. |
| `ledger_txns` | `id`, `idempotency_key` **unique**, `kind`, `actor_id`, `from_wallet_id`, `to_wallet_id`, `amount_minor`, `from_balance_after`, `created_at` | One row per money movement |
| `ledger_entries` | `id`, `txn_id`, `wallet_id`, `amount_minor` (negative = debit), `reference`, `created_at` | Exactly two rows per txn: −amount and +amount |

Rules you can verify yourself:

- **Append-only.** Triggers reject every `UPDATE` and `DELETE` on `ledger_txns` and `ledger_entries`.
  Mistakes are fixed with a new, opposite transaction (that is how refunds work).
- **Money is conserved.** `SELECT SUM(amount_minor) FROM ledger_entries;` is always `0`.
- **Balances match the ledger.** For every wallet, `balance_minor` = the sum of its entries.
- **Deposits** come from one `SYSTEM` wallet per currency (`owner_id = 'SYSTEM'`). It is the only
  wallet allowed to go negative, because it stands in for "money that came in from outside".
- **No double spend.** A transfer locks both wallet rows (`SELECT … FOR UPDATE`) in ascending id order,
  which avoids deadlocks, then checks the balance and writes, all in one transaction.
- **Idempotency.** A replayed `idempotency_key` returns the stored result. The same key from a
  different caller, or with a different amount, is refused (`idempotency_key_conflict`).

### Replication

`pg-wallet` runs with `wal_level=replica`. `pg-wallet-replica` was cloned from it with `pg_basebackup`
and streams every change (asynchronous streaming replication, hot standby = read-only).
wallet-svc sends writes to `DATABASE_URL` (primary) and ledger history reads to `DATABASE_REPLICA_URL`.
Because replication is asynchronous, a brand-new entry can take a moment to appear on the replica.

## paymentdb (payment-svc)

| Table | Key columns | Meaning |
|---|---|---|
| `merchants` | `id`, `owner_user_id`, `name`, `wallet_id`, `webhook_url`, `webhook_secret`, `currency` | The merchant's wallet lives in wallet-svc. The secret signs webhooks. |
| `payments` | `id`, `type` (TRANSFER/MERCHANT), `status`, `user_id`, `from_wallet_id`, `to_wallet_id`, `merchant_id`, `amount_minor`, `currency`, `note`, `risk_score`, `risk_decision`, `failure_reason`, `ledger_txn_id`, `idempotency_key`, timestamps | One row per payment attempt; `UNIQUE (user_id, idempotency_key)` |

Payment life cycle: `PENDING` → `COMPLETED` | `REJECTED` (fraud) | `FAILED` (with a reason),
and `COMPLETED` → `REFUNDED` for merchant payments. Schema migrations are Flyway files in
`services/payment-svc/src/main/resources/db/migration/`.

## MongoDB

**`fraud.risk_events`** (fraud-svc): one document per scored payment, with `payment_id`, `user_id`,
`amount_minor`, `currency`, `payment_type`, `counterparty_id`, `score`, `decision`, `reasons`, `created_at`.
Indexes: `{user_id: 1, created_at: -1}` for the velocity rule ("how many payments in the last 60 s"),
and a TTL index that deletes documents after 30 days.

**`notify.deliveries`** (notify-svc): one document per webhook event, with `event_id`, `event_type`,
`merchant_id`, `payment_id`, `status` (PENDING/DELIVERED/FAILED), `attempts`, `last_http_status`,
`last_error`, timestamps. Indexes: unique `{merchant_id: 1, event_id: 1}` (a redelivered event can never
create a duplicate) and `{merchant_id: 1, created_at: -1}` for listing.

### Sharding (`make up-ha`)

The HA profile runs a config-server replica set, two shard replica sets and a `mongos` router
(`deploy/compose/mongo/init-sharding.sh`). `notify.deliveries` is sharded on `{merchant_id: "hashed"}`:

- Hashing spreads merchants evenly over shards. A time-based key such as `created_at` would send every
  new write to the same shard (a "hot shard").
- Every query and upsert includes `merchant_id`, so mongos can route it to a single shard.
- A unique index on a sharded collection must include the shard key. That is why the unique index is
  `{merchant_id, event_id}` and not `{event_id}` alone.

## NATS JetStream

Stream `PAYMENTS` (subjects `payments.>`, file storage) holds `payments.completed` and `payments.refunded`
events. payment-svc publishes each one with a `Nats-Msg-Id` header, so a retried publish is deduplicated.
notify-svc reads them through the durable consumer `notify-svc` and acknowledges each message only
after the delivery result has been saved. The exact JSON is in [`DESIGN.md`](DESIGN.md) → *Event contract*.
