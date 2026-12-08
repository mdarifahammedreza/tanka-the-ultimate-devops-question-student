CREATE TABLE IF NOT EXISTS wallets (
    id            UUID PRIMARY KEY,
    owner_id      TEXT NOT NULL,
    currency      TEXT NOT NULL CHECK (currency IN ('USD','BDT')),
    balance_minor BIGINT NOT NULL DEFAULT 0,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT balance_non_negative CHECK (balance_minor >= 0 OR owner_id = 'SYSTEM')
);
CREATE INDEX IF NOT EXISTS wallets_owner_idx ON wallets (owner_id);
CREATE UNIQUE INDEX IF NOT EXISTS wallets_system_currency_uniq
    ON wallets (currency) WHERE owner_id = 'SYSTEM';

CREATE TABLE IF NOT EXISTS ledger_txns (
    id                 UUID PRIMARY KEY,
    idempotency_key    TEXT NOT NULL UNIQUE,
    kind               TEXT NOT NULL,
    actor_id           TEXT NOT NULL,
    from_wallet_id     UUID NOT NULL REFERENCES wallets(id),
    to_wallet_id       UUID NOT NULL REFERENCES wallets(id),
    amount_minor       BIGINT NOT NULL CHECK (amount_minor > 0),
    from_balance_after BIGINT NOT NULL,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS ledger_entries (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    txn_id       UUID NOT NULL REFERENCES ledger_txns(id),
    wallet_id    UUID NOT NULL REFERENCES wallets(id),
    amount_minor BIGINT NOT NULL CHECK (amount_minor <> 0),
    reference    TEXT NOT NULL DEFAULT '',
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS ledger_entries_wallet_idx ON ledger_entries (wallet_id, id DESC);
CREATE INDEX IF NOT EXISTS ledger_entries_txn_idx ON ledger_entries (txn_id);

-- Append-only: ledger rows can never be changed or removed.
CREATE OR REPLACE FUNCTION ledger_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'ledger tables are append-only';
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS ledger_txns_append_only ON ledger_txns;
CREATE TRIGGER ledger_txns_append_only BEFORE UPDATE OR DELETE ON ledger_txns
    FOR EACH ROW EXECUTE FUNCTION ledger_append_only();
DROP TRIGGER IF EXISTS ledger_entries_append_only ON ledger_entries;
CREATE TRIGGER ledger_entries_append_only BEFORE UPDATE OR DELETE ON ledger_entries
    FOR EACH ROW EXECUTE FUNCTION ledger_append_only();
