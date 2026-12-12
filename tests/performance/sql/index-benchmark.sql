-- HelpDesk AI - Phase 7 index benchmark (concept 13.6)
-- Self-contained: seeds 50k synthetic tickets, then compares the same query
-- with and without the composite index (status, created_at DESC).
--
-- Run against the compose PostgreSQL instance:
--   docker cp tests/performance/sql/index-benchmark.sql <postgres>: /tmp/index-benchmark.sql
--   docker exec <postgres> psql -U <admin> -d <db> -f /tmp/index-benchmark.sql
--
-- Interpretation: BEFORE expect Seq Scan + Sort (high cost); AFTER expect an
-- Index Scan on idx_perf_status_created (low cost, no sort).

\timing on
\set ON_ERROR_STOP on

DROP SCHEMA IF EXISTS perf_lab CASCADE;
CREATE SCHEMA perf_lab;
SET search_path TO perf_lab;

CREATE TABLE tickets (
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    status        text        NOT NULL,
    priority      text        NOT NULL,
    category_id   int         NOT NULL,
    creator_id    int         NOT NULL,
    technician_id int,
    created_at    timestamptz NOT NULL
);

INSERT INTO tickets (status, priority, category_id, creator_id, technician_id, created_at)
SELECT
    CASE WHEN g % 100 < 60 THEN 'OPEN'
         WHEN g % 100 < 80 THEN 'IN_PROGRESS'
         WHEN g % 100 < 95 THEN 'RESOLVED'
         ELSE 'CLOSED' END,
    (ARRAY['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'])[1 + (g % 4)],
    1 + (g % 8),
    1 + (g % 500),
    CASE WHEN g % 10 = 0 THEN NULL ELSE 1 + (g % 30) END,
    now() - ((g % 155520) || ' minutes')::interval
FROM generate_series(1, 50000) AS g;

ANALYZE tickets;

\echo '=== Dataset ==='
SELECT count(*) AS tickets,
       count(*) FILTER (WHERE status = 'OPEN') AS open_tickets
FROM tickets;

\echo '=== BEFORE INDEX: status = OPEN ORDER BY created_at DESC LIMIT 20 ==='
EXPLAIN (ANALYZE, BUFFERS, TIMING)
SELECT id, status, priority, created_at
FROM tickets
WHERE status = 'OPEN'
ORDER BY created_at DESC
LIMIT 20;

CREATE INDEX idx_perf_status_created ON tickets (status, created_at DESC);
ANALYZE tickets;

\echo '=== AFTER INDEX: same query ==='
EXPLAIN (ANALYZE, BUFFERS, TIMING)
SELECT id, status, priority, created_at
FROM tickets
WHERE status = 'OPEN'
ORDER BY created_at DESC
LIMIT 20;

\echo '=== Index footprint ==='
SELECT pg_size_pretty(pg_relation_size('idx_perf_status_created')) AS index_size,
       pg_size_pretty(pg_relation_size('tickets')) AS table_size;

\echo '=== Partial index for outbox PENDING polling (as used in V1) ==='
CREATE TABLE outbox_events (
    id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    status     text        NOT NULL,
    created_at timestamptz NOT NULL
);

INSERT INTO outbox_events (status, created_at)
SELECT CASE WHEN g % 100 < 5 THEN 'PENDING' ELSE 'PUBLISHED' END,
       now() - ((g % 100000) || ' minutes')::interval
FROM generate_series(1, 100000) AS g;

ANALYZE outbox_events;

\echo '--- BEFORE: polling pending outbox events ---'
EXPLAIN (ANALYZE, BUFFERS, TIMING)
SELECT id FROM outbox_events WHERE status = 'PENDING' ORDER BY created_at LIMIT 50;

CREATE INDEX idx_perf_outbox_pending ON outbox_events (created_at) WHERE status = 'PENDING';
ANALYZE outbox_events;

\echo '--- AFTER: partial index keeps the index tiny ---'
EXPLAIN (ANALYZE, BUFFERS, TIMING)
SELECT id FROM outbox_events WHERE status = 'PENDING' ORDER BY created_at LIMIT 50;

SELECT pg_size_pretty(pg_relation_size('idx_perf_outbox_pending')) AS partial_index_size;
