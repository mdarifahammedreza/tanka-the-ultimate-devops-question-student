CREATE TABLE IF NOT EXISTS users (
    id            UUID PRIMARY KEY,
    email         TEXT NOT NULL UNIQUE,
    password_hash TEXT NOT NULL,
    full_name     TEXT NOT NULL,
    kyc_tier      INTEGER NOT NULL DEFAULT 1 CHECK (kyc_tier BETWEEN 0 AND 2),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
