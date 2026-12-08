CREATE TABLE IF NOT EXISTS merchants (
    id             TEXT PRIMARY KEY,
    owner_user_id  TEXT        NOT NULL,
    name           TEXT        NOT NULL,
    wallet_id      TEXT        NOT NULL,
    webhook_url    TEXT        NOT NULL,
    webhook_secret TEXT        NOT NULL,
    currency       TEXT        NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL
);

CREATE TABLE IF NOT EXISTS payments (
    id              TEXT PRIMARY KEY,
    type            TEXT        NOT NULL,
    status          TEXT        NOT NULL,
    user_id         TEXT        NOT NULL,
    from_wallet_id  TEXT        NOT NULL,
    to_wallet_id    TEXT        NOT NULL,
    merchant_id     TEXT        NOT NULL DEFAULT '',
    amount_minor    BIGINT      NOT NULL CHECK (amount_minor > 0),
    currency        TEXT        NOT NULL,
    note            TEXT        NOT NULL DEFAULT '',
    risk_score      INTEGER     NOT NULL DEFAULT 0,
    risk_decision   TEXT        NOT NULL DEFAULT '',
    failure_reason  TEXT        NOT NULL DEFAULT '',
    ledger_txn_id   TEXT        NOT NULL DEFAULT '',
    idempotency_key TEXT        NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    updated_at      TIMESTAMPTZ NOT NULL,
    CONSTRAINT payments_user_idem_uq UNIQUE (user_id, idempotency_key)
);

-- ListPayments: payer's payments newest first (index scan, no sort)
CREATE INDEX IF NOT EXISTS payments_user_created_idx ON payments (user_id, created_at DESC, id DESC);
