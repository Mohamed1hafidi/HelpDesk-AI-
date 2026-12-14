from __future__ import annotations

import json
from typing import Any
from uuid import uuid4

from a2a.client import ClientConfig, create_client
from a2a.helpers.proto_helpers import new_task_from_user_message
from a2a.server.agent_execution import AgentExecutor, RequestContext
from a2a.server.events.event_queue import EventQueue
from a2a.server.request_handlers import DefaultRequestHandler
from a2a.server.routes import add_a2a_routes_to_fastapi, create_agent_card_routes, create_jsonrpc_routes
from a2a.server.tasks import InMemoryTaskStore, TaskUpdater
from a2a.types import (
    AgentCapabilities,
    AgentCard,
    AgentInterface,
    AgentSkill,
    Message,
    Part,
    Role,
    SendMessageRequest,
)
from fastapi import FastAPI
import httpx

from app.agents.implementations import AssignmentAgent, DiagnosticAgent, TriageAgent


def build_agent_card(
    *,
    name: str,
    description: str,
    rpc_url: str,
    skill_id: str,
    skill_name: str,
    skill_description: str,
    tags: list[str],
) -> AgentCard:
    return AgentCard(
        name=name,
        description=description,
        version="1.0.0",
        supported_interfaces=[
            AgentInterface(
                url=rpc_url,
                protocol_binding="JSONRPC",
                protocol_version="1.0",
            )
        ],
        capabilities=AgentCapabilities(streaming=False, push_notifications=False),
        default_input_modes=["application/json", "text/plain"],
        default_output_modes=["application/json", "text/plain"],
        skills=[
            AgentSkill(
                id=skill_id,
                name=skill_name,
                description=skill_description,
                tags=tags,
            )
        ],
    )


class _JsonAgentExecutor(AgentExecutor):
    def __init__(self, handler) -> None:
        self._handler = handler

    async def execute(self, context: RequestContext, event_queue: EventQueue) -> None:
        user_message = context.message
        task = (
            new_task_from_user_message(user_message)
            if user_message is not None
            else None
        )
        if task is not None:
            await event_queue.enqueue_event(task)
            task_id = task.id
            context_id = task.context_id
        else:
            task_id = context.task_id or str(uuid4())
            context_id = context.context_id or str(uuid4())

        updater = TaskUpdater(event_queue, task_id=task_id, context_id=context_id)
        await updater.start_work()

        try:
            raw_input = context.get_user_input()
            payload = json.loads(raw_input) if raw_input else {}
            result_dict = await self._handler(payload)
            result_part = Part(text=json.dumps(result_dict))
            await updater.add_artifact([result_part], name="structured-result")
            await updater.complete(updater.new_agent_message([result_part]))
        except Exception as exc:
            err_msg = updater.new_agent_message([Part(text=json.dumps({"error": str(exc)}))])
            await updater.failed(err_msg)

    async def cancel(self, context: RequestContext, event_queue: EventQueue) -> None:
        task_id = context.task_id or str(uuid4())
        context_id = context.context_id or str(uuid4())
        updater = TaskUpdater(event_queue, task_id=task_id, context_id=context_id)
        await updater.cancel()


def mount_a2a_agents(
    app: FastAPI,
    base_url: str,
    triage_agent: TriageAgent,
    assignment_agent: AssignmentAgent,
    diagnostic_agent: DiagnosticAgent,
) -> dict[str, AgentCard]:
    base = base_url.rstrip("/")

    async def handle_triage(payload: dict[str, Any]) -> dict[str, Any]:
        out = await triage_agent.analyze(payload["title"], payload["description"])
        return out.model_dump()

    async def handle_assignment(payload: dict[str, Any]) -> dict[str, Any]:
        out = await assignment_agent.recommend(
            category=payload["category"],
            priority=payload["priority"],
            title=payload["title"],
            workloads_override=payload.get("workloads"),
        )
        return out.model_dump()

    async def handle_diagnostic(payload: dict[str, Any]) -> dict[str, Any]:
        out, tools_used = await diagnostic_agent.diagnose(
            ticket_id=payload["ticket_id"],
            title=payload["title"],
            description=payload["description"],
            category=payload.get("category", "OTHER"),
        )
        data = out.model_dump()
        data["mcp_tools_used"] = tools_used
        return data

    specs = [
        (
            "triage",
            build_agent_card(
                name="HelpDesk Triage Agent",
                description="Classifies incoming IT incidents and estimates priority/confidence.",
                rpc_url=f"{base}/a2a/triage/rpc",
                skill_id="triage_incident",
                skill_name="Incident Triage",
                skill_description="Categorize incident, assign priority, extract keywords.",
                tags=["helpdesk", "triage", "classification"],
            ),
            handle_triage,
            "/a2a/triage",
        ),
        (
            "assignment",
            build_agent_card(
                name="HelpDesk Assignment Agent",
                description="Ranks eligible technicians using deterministic backend workloads and skills.",
                rpc_url=f"{base}/a2a/assignment/rpc",
                skill_id="recommend_technician",
                skill_name="Technician Recommendation",
                skill_description="Select best eligible technician without inventing capacity.",
                tags=["helpdesk", "assignment", "scheduling"],
            ),
            handle_assignment,
            "/a2a/assignment",
        ),
        (
            "diagnostic",
            build_agent_card(
                name="HelpDesk Diagnostic Agent",
                description="Collects evidence via MCP read-only tools and proposes safe remediation.",
                rpc_url=f"{base}/a2a/diagnostic/rpc",
                skill_id="diagnose_incident",
                skill_name="Incident Diagnostics",
                skill_description="Inspect service health, logs, KB, and similar tickets via MCP.",
                tags=["helpdesk", "diagnostic", "mcp"],
            ),
            handle_diagnostic,
            "/a2a/diagnostic",
        ),
    ]

    cards: dict[str, AgentCard] = {}
    for key, card, handler, prefix in specs:
        cards[key] = card
        req_handler = DefaultRequestHandler(
            agent_executor=_JsonAgentExecutor(handler),
            task_store=InMemoryTaskStore(),
            agent_card=card,
        )
        card_routes = create_agent_card_routes(
            agent_card=card,
            card_url=f"{prefix}/.well-known/agent-card.json",
        )
        rpc_routes = create_jsonrpc_routes(
            request_handler=req_handler,
            rpc_url=f"{prefix}/rpc",
        )
        add_a2a_routes_to_fastapi(app, agent_card_routes=card_routes, jsonrpc_routes=rpc_routes)

    return cards


class A2AAgentClient:
    """Sends real A2A JSON-RPC SendMessage requests between orchestrator and agents."""

    def __init__(
        self,
        app: FastAPI,
        cards: dict[str, AgentCard],
        base_url: str = "http://localhost:8084",
        timeout_seconds: float = 180.0,
    ) -> None:
        self.app = app
        self.cards = cards
        self.base_url = base_url
        self.timeout_seconds = timeout_seconds

    async def invoke(self, agent_key: str, payload: dict[str, Any], execution_id: str) -> tuple[dict[str, Any], str]:
        card = self.cards[agent_key]
        async with httpx.AsyncClient(
            transport=httpx.ASGITransport(app=self.app),
            base_url=self.base_url,
            timeout=self.timeout_seconds,
        ) as http_client:
            client = await create_client(
                card,
                client_config=ClientConfig(streaming=False, httpx_client=http_client),
            )
            request = SendMessageRequest(
                message=Message(
                    message_id=str(uuid4()),
                    context_id=execution_id,
                    role=Role.ROLE_USER,
                    parts=[Part(text=json.dumps(payload))],
                )
            )

            final_task_id = ""
            extracted_json: dict[str, Any] | None = None

            async for stream_resp in client.send_message(request):
                if stream_resp.HasField("task"):
                    task = stream_resp.task
                    final_task_id = task.id
                    if task.status.state == 4:  # TASK_STATE_FAILED
                        err_text = task.status.message.parts[0].text if task.status.message.parts else "{}"
                        raise RuntimeError(f"A2A task {task.id} failed for {agent_key}: {err_text}")
                    if task.artifacts and task.artifacts[0].parts:
                        extracted_json = json.loads(task.artifacts[0].parts[0].text)
                    elif task.status.message.parts:
                        extracted_json = json.loads(task.status.message.parts[0].text)
                elif stream_resp.HasField("message"):
                    msg = stream_resp.message
                    if msg.parts:
                        extracted_json = json.loads(msg.parts[0].text)

            if extracted_json is None:
                raise RuntimeError(f"A2A agent '{agent_key}' returned no structured payload")
            return extracted_json, final_task_id
