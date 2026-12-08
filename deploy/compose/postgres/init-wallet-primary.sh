#!/bin/bash
# Primary for walletdb: app role + a replication role the hot standby streams from.
set -euo pipefail
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" <<SQL
CREATE ROLE wallet_svc LOGIN PASSWORD '${WALLET_DB_PASSWORD}';
CREATE DATABASE walletdb OWNER wallet_svc;
CREATE ROLE replicator WITH REPLICATION LOGIN PASSWORD '${REPLICATION_PASSWORD}';
SQL
echo "host replication replicator all scram-sha-256" >> "$PGDATA/pg_hba.conf"
