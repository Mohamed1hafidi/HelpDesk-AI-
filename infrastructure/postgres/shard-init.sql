-- Initialize a shard instance with ticket-scoped tables (Phase 8 / concept 13.8).
-- Runs once per shard volume via /docker-entrypoint-initdb.d.
\set ON_ERROR_STOP on

CREATE SCHEMA IF NOT EXISTS helpdesk_shard;

CREATE TABLE IF NOT EXISTS helpdesk_shard.ticket_history (
    id         uuid PRIMARY KEY,
    ticket_id  uuid        NOT NULL,
    actor_id   uuid,
    action     varchar(40) NOT NULL,
    old_status varchar(30),
    new_status varchar(30),
    details    text,
    created_at timestamptz NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_shard_history_ticket_created
    ON helpdesk_shard.ticket_history (ticket_id, created_at DESC);

CREATE TABLE IF NOT EXISTS helpdesk_shard.ai_agent_executions (
    id             uuid PRIMARY KEY,
    ticket_id      uuid        NOT NULL,
    execution_type varchar(30) NOT NULL,
    trace_id       varchar(120),
    status         varchar(40) NOT NULL,
    confidence     double precision,
    created_at     timestamptz NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_shard_execution_ticket_created
    ON helpdesk_shard.ai_agent_executions (ticket_id, created_at DESC);
