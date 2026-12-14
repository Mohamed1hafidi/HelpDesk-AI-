from __future__ import annotations

from contextlib import asynccontextmanager
from typing import Any

from fastapi import FastAPI
from pydantic import BaseModel

from app.a2a.protocol import A2AAgentClient, mount_a2a_agents
from app.agents.implementations import AssignmentAgent, DiagnosticAgent, TriageAgent
from app.config import Settings
from app.llm.provider import LLMProvider, MockLLMProvider, OllamaProvider
from app.mcp_server.server import create_helpdesk_mcp_server
from app.observability import configure_observability
from app.orchestrator.consumer import RabbitMqAiConsumer
from app.orchestrator.workflow import HelpdeskAiOrchestrator
from app.persistence.execution_store import ExecutionStore


class TriageTriggerRequest(BaseModel):
    ticketId: str
    title: str
    description: str
    traceId: str = ""


class DiagnosticTriggerRequest(BaseModel):
    ticketId: str
    title: str = "Incident diagnostic"
    description: str = "Automated diagnostic request"
    categoryCode: str = "OTHER"


def build_llm_provider(settings: Settings, override_llm: LLMProvider | None = None) -> LLMProvider:
    if override_llm is not None:
        return override_llm
    if settings.ai_provider.lower() == "mock":
        return MockLLMProvider()
    return OllamaProvider(
        base_url=settings.ollama_base_url,
        model=settings.ollama_model,
        timeout_seconds=settings.ai_timeout_seconds,
    )


def create_app(
    settings: Settings | None = None,
    llm_provider: LLMProvider | None = None,
) -> FastAPI:
    cfg = settings or Settings()
    llm = build_llm_provider(cfg, llm_provider)
    store = ExecutionStore(cfg.postgres_dsn)
    mcp_server = create_helpdesk_mcp_server(cfg)

    triage_agent = TriageAgent(llm)
    assignment_agent = AssignmentAgent(llm, cfg)
    diagnostic_agent = DiagnosticAgent(llm, mcp_server)

    consumer_holder: dict[str, RabbitMqAiConsumer] = {}

    @asynccontextmanager
    async def lifespan(_: FastAPI):
        await consumer_holder["consumer"].start()
        try:
            yield
        finally:
            await consumer_holder["consumer"].stop()

    app = FastAPI(title="HelpDesk AI Platform", version="0.1.0", lifespan=lifespan)
    telemetry_enabled = configure_observability(
        app,
        service_name=cfg.otel_service_name,
        traces_endpoint=cfg.otel_exporter_otlp_traces_endpoint,
        sample_ratio=cfg.otel_tracing_sampling_probability,
    )

    cards = mount_a2a_agents(
        app=app,
        base_url=f"http://localhost:{cfg.service_port}",
        triage_agent=triage_agent,
        assignment_agent=assignment_agent,
        diagnostic_agent=diagnostic_agent,
    )
    a2a_client = A2AAgentClient(app=app, cards=cards, timeout_seconds=cfg.a2a_timeout_seconds)
    orchestrator = HelpdeskAiOrchestrator(cfg, a2a_client, store)
    consumer_holder["consumer"] = RabbitMqAiConsumer(cfg, orchestrator, store)

    app.state.settings = cfg
    app.state.telemetry_enabled = telemetry_enabled
    app.state.llm = llm
    app.state.mcp_server = mcp_server
    app.state.orchestrator = orchestrator
    app.state.store = store
    app.state.a2a_cards = cards

    @app.get("/health")
    async def health() -> dict[str, Any]:
        ollama_ok = await llm.check_availability()
        return {
            "status": "UP",
            "ai_provider": cfg.ai_provider,
            "model": cfg.ollama_model,
            "llm_available": ollama_ok,
            "a2a_agents": list(cards.keys()),
        }

    @app.get("/api/ai/mcp/tools")
    async def list_mcp_tools() -> dict[str, Any]:
        tools = await mcp_server.list_tools()
        return {"tools": [{"name": t.name, "description": t.description} for t in tools]}

    @app.post("/api/ai/triage/run")
    async def run_triage(req: TriageTriggerRequest) -> dict[str, Any]:
        record = await orchestrator.run_triage_and_assignment(
            ticket_id=req.ticketId,
            title=req.title,
            description=req.description,
            trace_id=req.traceId,
        )
        return record.model_dump()

    @app.post("/api/ai/diagnostics/trigger")
    async def trigger_diagnostic(req: DiagnosticTriggerRequest) -> dict[str, Any]:
        record = await orchestrator.run_diagnostic(
            ticket_id=req.ticketId,
            title=req.title,
            description=req.description,
            category=req.categoryCode,
        )
        return {"status": record.status, "executionId": record.id, "result": record.output_payload}

    @app.get("/api/ai/executions")
    async def list_executions() -> list[dict[str, Any]]:
        return [e.model_dump() for e in store.list_all()]

    @app.get("/api/ai/executions/{ticket_id}")
    async def executions_for_ticket(ticket_id: str) -> list[dict[str, Any]]:
        return [e.model_dump() for e in store.list_by_ticket(ticket_id)]

    return app


app = create_app()
