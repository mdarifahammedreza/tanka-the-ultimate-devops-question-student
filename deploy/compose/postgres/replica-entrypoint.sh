#!/bin/bash
# Hot standby: clone the primary once with pg_basebackup, then run read-only.
set -euo pipefail
if [ ! -s "$PGDATA/PG_VERSION" ]; then
  until pg_isready -h "$PRIMARY_HOST" -U replicator; do echo "waiting for primary"; sleep 2; done
  export PGPASSWORD="$REPLICATION_PASSWORD"
  pg_basebackup -h "$PRIMARY_HOST" -U replicator -D "$PGDATA" -X stream -R -P
  chmod 0700 "$PGDATA"
fi
exec postgres -c hot_standby=on
