#!/bin/bash
# One Postgres instance hosting userdb + paymentdb, each with its own least-privilege role.
set -euo pipefail
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" <<SQL
CREATE ROLE user_svc LOGIN PASSWORD '${USER_DB_PASSWORD}';
CREATE DATABASE userdb OWNER user_svc;
CREATE ROLE payment_svc LOGIN PASSWORD '${PAYMENT_DB_PASSWORD}';
CREATE DATABASE paymentdb OWNER payment_svc;
SQL
