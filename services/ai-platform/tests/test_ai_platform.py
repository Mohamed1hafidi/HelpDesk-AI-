from __future__ import annotations

import pathlib
from typing import Any
from uuid import uuid4

import httpx
import pytest

from app.agents.implementations import AssignmentAgent
from app.agents.schemas import TriageOutput
from app.config import Settings
from app.llm.provider import MockLLMProvider
from app.main import create_app
from app.mcp_server.server import create_helpdesk_mcp_server, redact_secrets


KB_DIR = str((pathlib.Path(__file__).resolve().parents[3] / "docs" / "kb").resolve())


def make_settings() -> Settings:
    return Settings(
        ai_provider="mock",
        enable_rabbitmq_consumer=False,
        kb_dir=KB_DIR,
        helpdesk_core_url="http://127.0.0.1:19998",
    )


@pytest.mark.asyncio
async def test_a2a_agent_cards_exposed_over_http() -> None:
    app = create_app(settings=make_settings(), llm_provider=MockLLMProvider())
    async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://test") as client:
        for agent in ("triage", "assignment", "diagnostic"):
            resp = await client.get(f"/a2a/{agent}/.well-known/agent-card.json")
            assert resp.status_code == 200
            card = resp.json()
            assert "skills" in card and len(card["skills"]) == 1


@pytest.mark.asyncio
async def test_langgraph_a2a_triage_and_assignment_workflow() -> None:
    app = create_app(settings=make_settings(), llm_provider=MockLLMProvider())
    orchestrator = app.state.orchestrator
    tech_id = str(uuid4())

    record = await orchestrator.run_triage_and_assignment(
        ticket_id=str(uuid4()),
        title="Corporate VPN timeout",
        description="Cannot reach internal git server over corporate VPN tunnel.",
        workloads_override=[
            {
                "technicianId": str(uuid4()),
                "eligibleForAssignment": False,
                "activeTickets": 5,
                "skills": [{"categoryCode": "NETWORK", "proficiencyLevel": 5}],
            },
            {
                "technicianId": tech_id,
                "eligibleForAssignment": True,
                "activeTickets": 1,
                "skills": [{"categoryCode": "NETWORK", "proficiencyLevel": 4}],
            },
        ],
    )

    assert record.status == "COMPLETED"
    assert record.output_payload["triage"]["category"] == "NETWORK"
    assert record.output_payload["assignment"]["recommended_technician_id"] == tech_id
    assert any(s.protocol == "A2A" and s.agent_name == "triage" for s in record.steps)
    assert any(s.protocol == "A2A" and s.agent_name == "assignment" for s in record.steps)


@pytest.mark.asyncio
async def test_low_confidence_routes_to_human_review() -> None:
    low_conf = TriageOutput(
        category="OTHER",
        priority="LOW",
        confidence=0.38,
        reason="Insufficient details provided.",
        keywords=["unknown"],
        missing_info=["error message"],
    )
    llm = MockLLMProvider(custom_responses={"TriageOutput": low_conf})
    app = create_app(settings=make_settings(), llm_provider=llm)

    record = await app.state.orchestrator.run_triage_and_assignment(
        ticket_id=str(uuid4()),
        title="Something broke",
        description="It stopped working yesterday afternoon.",
    )

    assert record.status == "HUMAN_REVIEW_REQUIRED"
    assert record.output_payload["assignment"] is None


@pytest.mark.asyncio
async def test_assignment_never_picks_unavailable_technician() -> None:
    agent = AssignmentAgent(MockLLMProvider(), make_settings())
    result = await agent.recommend(
        category="DATABASE",
        priority="HIGH",
        title="Postgres slow query",
        workloads_override=[
            {"technicianId": str(uuid4()), "eligibleForAssignment": False, "activeTickets": 5, "skills": []}
        ],
    )
    assert result.recommended_technician_id is None


@pytest.mark.asyncio
async def test_mcp_server_discovery_and_security_controls() -> None:
    mcp = create_helpdesk_mcp_server(make_settings())
    tools = await mcp.list_tools()
    tool_names = {t.name for t in tools}

    assert tool_names == {
        "get_service_health",
        "get_kubernetes_pods",
        "get_recent_logs",
        "search_similar_tickets",
        "get_ticket_history",
        "search_knowledge_base",
    }

    bad_service = await mcp.call_tool("get_service_health", {"service_name": "http://169.254.169.254"})
    assert "REJECTED" in str(bad_service)

    bad_ns = await mcp.call_tool("get_kubernetes_pods", {"namespace": "kube-system"})
    assert "REJECTED" in str(bad_ns)

    bad_uuid = await mcp.call_tool("get_ticket_history", {"ticket_id": "not-a-uuid"})
    assert "REJECTED" in str(bad_uuid)

    kb = await mcp.call_tool("search_knowledge_base", {"query": "VPN timeout", "limit": 2})
    assert "network-vpn-troubleshooting.md" in str(kb)

    assert "[REDACTED]" in redact_secrets("Authorization: Bearer secret-jwt-token-123")


@pytest.mark.asyncio
async def test_diagnostic_agent_uses_a2a_and_mcp_and_requires_human_approval() -> None:
    app = create_app(settings=make_settings(), llm_provider=MockLLMProvider())
    async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://test") as client:
        resp = await client.post(
            "/api/ai/diagnostics/trigger",
            json={
                "ticketId": str(uuid4()),
                "title": "VPN gateway timeout",
                "description": "Users cannot connect to VPN",
                "categoryCode": "NETWORK",
            },
        )
        assert resp.status_code == 200
        data: dict[str, Any] = resp.json()
        assert data["status"] == "COMPLETED"
        assert data["result"]["requires_human_approval"] is True
        assert "get_service_health" in data["result"]["mcp_tools_used"]
        assert "search_knowledge_base" in data["result"]["mcp_tools_used"]


@pytest.mark.asyncio
async def test_prometheus_metrics_exposed_and_tracing_opt_in() -> None:
    app = create_app(settings=make_settings(), llm_provider=MockLLMProvider())
    async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://test") as client:
        health = await client.get("/health")
        assert health.status_code == 200
        metrics = await client.get("/metrics")
        assert metrics.status_code == 200
        assert "python_gc_objects_collected_total" in metrics.text

    assert app.state.telemetry_enabled is False


@pytest.mark.asyncio
async def test_graceful_degradation_when_ollama_is_unavailable() -> None:
    app = create_app(settings=make_settings(), llm_provider=MockLLMProvider(available=False))
    async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://test") as client:
        health = await client.get("/health")
        assert health.status_code == 200
        assert health.json()["llm_available"] is False

    record = await app.state.orchestrator.run_triage_and_assignment(
        ticket_id=str(uuid4()),
        title="Network issue",
        description="Timeout reaching internal database",
    )
    assert record.status == "FAILED"
    assert record.error_message is not None
