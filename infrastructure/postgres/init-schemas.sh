#!/bin/bash
set -euo pipefail

REPLICATION_USER="${POSTGRES_REPLICATION_USER:-replicator}"
REPLICATION_PASSWORD="${POSTGRES_REPLICATION_PASSWORD:-local_dev_only_repl_password}"

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<-EOSQL
    CREATE SCHEMA IF NOT EXISTS helpdesk_core;
    CREATE SCHEMA IF NOT EXISTS notifications;
    CREATE SCHEMA IF NOT EXISTS ai_platform;

    DO \$\$
    BEGIN
        IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = '${HELPDESK_CORE_DB_USER}') THEN
            CREATE ROLE ${HELPDESK_CORE_DB_USER} LOGIN PASSWORD '${HELPDESK_CORE_DB_PASSWORD}';
        END IF;
        IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = '${NOTIFICATION_DB_USER}') THEN
            CREATE ROLE ${NOTIFICATION_DB_USER} LOGIN PASSWORD '${NOTIFICATION_DB_PASSWORD}';
        END IF;
        IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = '${AI_PLATFORM_DB_USER}') THEN
            CREATE ROLE ${AI_PLATFORM_DB_USER} LOGIN PASSWORD '${AI_PLATFORM_DB_PASSWORD}';
        END IF;
    END
    \$\$;

    GRANT ALL PRIVILEGES ON SCHEMA helpdesk_core TO ${HELPDESK_CORE_DB_USER};
    GRANT ALL PRIVILEGES ON SCHEMA notifications TO ${NOTIFICATION_DB_USER};
    GRANT ALL PRIVILEGES ON SCHEMA ai_platform TO ${AI_PLATFORM_DB_USER};
EOSQL

# --- Streaming replication (Phase 8) -----------------------------------------
# Replication login used by postgres-replica's pg_basebackup / WAL streaming.
if ! psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
        -tAc "SELECT 1 FROM pg_roles WHERE rolname='${REPLICATION_USER}'" | grep -q 1; then
    psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
        -c "CREATE ROLE ${REPLICATION_USER} WITH REPLICATION LOGIN PASSWORD '${REPLICATION_PASSWORD}';"
fi

if [ -n "${PGDATA:-}" ] && [ -f "$PGDATA/pg_hba.conf" ]; then
    if ! grep -q "replication ${REPLICATION_USER}" "$PGDATA/pg_hba.conf"; then
        echo "host replication ${REPLICATION_USER} all scram-sha-256" >> "$PGDATA/pg_hba.conf"
    fi
fi
