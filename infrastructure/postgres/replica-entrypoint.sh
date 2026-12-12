#!/bin/bash
# Streaming-replication standby bootstrap (Phase 8 / concept 13.7).
set -euo pipefail

PGDATA="${PGDATA:-/var/lib/postgresql/data}"
PRIMARY_HOST="${PRIMARY_HOST:-postgres}"
PRIMARY_PORT="${PRIMARY_PORT:-5432}"
REPLICATION_USER="${POSTGRES_REPLICATION_USER:-replicator}"
REPLICATION_PASSWORD="${POSTGRES_REPLICATION_PASSWORD:-local_dev_only_repl_password}"

if [ ! -s "$PGDATA/PG_VERSION" ]; then
  echo "[replica] waiting for primary ${PRIMARY_HOST}:${PRIMARY_PORT} ..."
  until pg_isready -h "$PRIMARY_HOST" -p "$PRIMARY_PORT" >/dev/null 2>&1; do
    sleep 2
  done

  mkdir -p "$PGDATA"
  chmod 700 "$PGDATA"
  export PGPASSWORD="$REPLICATION_PASSWORD"
  pg_basebackup \
    -h "$PRIMARY_HOST" -p "$PRIMARY_PORT" -U "$REPLICATION_USER" \
    -D "$PGDATA" -Fp -Xs -P -R

  # The standby reconnects at runtime; keep the password out of the tracked config.
  printf '%s:%s:replication:%s:%s\n' \
    "$PRIMARY_HOST" "$PRIMARY_PORT" "$REPLICATION_USER" "$REPLICATION_PASSWORD" \
    > /var/lib/postgresql/.pgpass
  chmod 600 /var/lib/postgresql/.pgpass
  chown -R postgres:postgres "$PGDATA" /var/lib/postgresql/.pgpass
  echo "[replica] base backup complete; starting standby"
fi

exec docker-entrypoint.sh postgres
