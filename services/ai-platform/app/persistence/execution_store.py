from __future__ import annotations

from datetime import datetime, timezone
import json
from typing import Any
from uuid import uuid4

from pydantic import BaseModel, Field


class AgentStepRecord(BaseModel):
    id: str = Field(default_factory=lambda: str(uuid4()))
    agent_name: str
    protocol: str  # LANGGRAPH | A2A | MCP | OLLAMA
    step_name: str
    payload: dict[str, Any] = Field(default_factory=dict)
    duration_ms: int = 0
    created_at: datetime = Field(default_factory=lambda: datetime.now(timezone.utc))


class AiExecutionRecord(BaseModel):
    id: str = Field(default_factory=lambda: str(uuid4()))
    ticket_id: str
    execution_type: str  # TRIAGE | ASSIGNMENT | DIAGNOSTIC
    trace_id: str
    status: str = "PENDING"  # PENDING | COMPLETED | FAILED | HUMAN_REVIEW_REQUIRED
    input_snapshot: dict[str, Any] = Field(default_factory=dict)
    output_payload: dict[str, Any] = Field(default_factory=dict)
    confidence: float | None = None
    error_message: str | None = None
    duration_ms: int = 0
    created_at: datetime = Field(default_factory=lambda: datetime.now(timezone.utc))
    completed_at: datetime | None = None
    steps: list[AgentStepRecord] = Field(default_factory=list)


class ExecutionStore:
    """Tracks AI execution history and processed RabbitMQ event IDs."""

    def __init__(self, postgres_dsn: str = "") -> None:
        self.postgres_dsn = postgres_dsn
        self._executions: dict[str, AiExecutionRecord] = {}
        self._processed_events: set[str] = set()
        self._schema_initialized = False

    def _ensure_postgres_schema(self) -> None:
        if not self.postgres_dsn or self._schema_initialized:
            return
        import psycopg

        with psycopg.connect(self.postgres_dsn) as conn:
            with conn.cursor() as cur:
                cur.execute("SELECT 1 FROM pg_namespace WHERE nspname = 'ai_platform';")
                if cur.fetchone() is None:
                    cur.execute("CREATE SCHEMA ai_platform;")
                cur.execute(
                    """
                    CREATE TABLE IF NOT EXISTS ai_platform.ai_agent_executions (
                        id UUID PRIMARY KEY,
                        ticket_id VARCHAR(100) NOT NULL,
                        execution_type VARCHAR(30) NOT NULL,
                        trace_id VARCHAR(120),
                        status VARCHAR(40) NOT NULL,
                        input_snapshot TEXT,
                        output_payload TEXT,
                        confidence DOUBLE PRECISION,
                        error_message TEXT,
                        duration_ms INTEGER NOT NULL DEFAULT 0,
                        created_at TIMESTAMPTZ NOT NULL,
                        completed_at TIMESTAMPTZ
                    );
                    """
                )
                cur.execute(
                    """
                    CREATE TABLE IF NOT EXISTS ai_platform.agent_execution_steps (
                        id UUID PRIMARY KEY,
                        execution_id UUID NOT NULL REFERENCES ai_platform.ai_agent_executions(id) ON DELETE CASCADE,
                        agent_name VARCHAR(50) NOT NULL,
                        protocol VARCHAR(30) NOT NULL,
                        step_name VARCHAR(80) NOT NULL,
                        payload TEXT,
                        duration_ms INTEGER NOT NULL DEFAULT 0,
                        created_at TIMESTAMPTZ NOT NULL
                    );
                    """
                )
                cur.execute(
                    """
                    CREATE TABLE IF NOT EXISTS ai_platform.processed_events (
                        event_id VARCHAR(100) PRIMARY KEY,
                        processed_at TIMESTAMPTZ NOT NULL
                    );
                    """
                )
            conn.commit()
        self._schema_initialized = True

    def is_event_processed(self, event_id: str) -> bool:
        if not event_id:
            return False
        if event_id in self._processed_events:
            return True
        if self.postgres_dsn:
            import psycopg

            self._ensure_postgres_schema()
            with psycopg.connect(self.postgres_dsn) as conn:
                with conn.cursor() as cur:
                    cur.execute(
                        "SELECT 1 FROM ai_platform.processed_events WHERE event_id = %s;",
                        (event_id,),
                    )
                    if cur.fetchone() is not None:
                        self._processed_events.add(event_id)
                        return True
        return False

    def mark_event_processed(self, event_id: str) -> None:
        if not event_id:
            return
        self._processed_events.add(event_id)
        if self.postgres_dsn:
            import psycopg

            self._ensure_postgres_schema()
            with psycopg.connect(self.postgres_dsn) as conn:
                with conn.cursor() as cur:
                    cur.execute(
                        """
                        INSERT INTO ai_platform.processed_events (event_id, processed_at)
                        VALUES (%s, %s) ON CONFLICT (event_id) DO NOTHING;
                        """,
                        (event_id, datetime.now(timezone.utc)),
                    )
                conn.commit()

    def save_execution(self, record: AiExecutionRecord) -> AiExecutionRecord:
        self._executions[record.id] = record
        if self.postgres_dsn:
            import psycopg

            self._ensure_postgres_schema()
            with psycopg.connect(self.postgres_dsn) as conn:
                with conn.cursor() as cur:
                    cur.execute(
                        """
                        INSERT INTO ai_platform.ai_agent_executions (
                            id, ticket_id, execution_type, trace_id, status,
                            input_snapshot, output_payload, confidence,
                            error_message, duration_ms, created_at, completed_at
                        ) VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s)
                        ON CONFLICT (id) DO UPDATE SET
                            status = EXCLUDED.status,
                            output_payload = EXCLUDED.output_payload,
                            confidence = EXCLUDED.confidence,
                            error_message = EXCLUDED.error_message,
                            duration_ms = EXCLUDED.duration_ms,
                            completed_at = EXCLUDED.completed_at;
                        """,
                        (
                            record.id,
                            record.ticket_id,
                            record.execution_type,
                            record.trace_id,
                            record.status,
                            json.dumps(record.input_snapshot),
                            json.dumps(record.output_payload),
                            record.confidence,
                            record.error_message,
                            record.duration_ms,
                            record.created_at,
                            record.completed_at,
                        ),
                    )
                    for step in record.steps:
                        cur.execute(
                            """
                            INSERT INTO ai_platform.agent_execution_steps (
                                id, execution_id, agent_name, protocol, step_name,
                                payload, duration_ms, created_at
                            ) VALUES (%s, %s, %s, %s, %s, %s, %s, %s)
                            ON CONFLICT (id) DO NOTHING;
                            """,
                            (
                                step.id,
                                record.id,
                                step.agent_name,
                                step.protocol,
                                step.step_name,
                                json.dumps(step.payload),
                                step.duration_ms,
                                step.created_at,
                            ),
                        )
                conn.commit()
        return record

    def list_by_ticket(self, ticket_id: str) -> list[AiExecutionRecord]:
        return [e for e in self._executions.values() if e.ticket_id == ticket_id]

    def list_all(self) -> list[AiExecutionRecord]:
        return sorted(self._executions.values(), key=lambda e: e.created_at, reverse=True)
