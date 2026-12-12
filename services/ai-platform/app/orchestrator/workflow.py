from __future__ import annotations

from datetime import datetime, timezone
import time
from typing import Any, TypedDict
from uuid import uuid4

import httpx
from langgraph.graph import END, StateGraph

from app.a2a.protocol import A2AAgentClient
from app.config import Settings
from app.persistence.execution_store import AgentStepRecord, AiExecutionRecord, ExecutionStore


class TriageWorkflowState(TypedDict, total=False):
    ticket_id: str
    title: str
    description: str
    trace_id: str
    execution_id: str
    triage_result: dict[str, Any]
    assignment_result: dict[str, Any]
    backend_result: dict[str, Any]
    workloads_override: list[dict[str, Any]] | None
    error: str | None
    steps: list[AgentStepRecord]


class HelpdeskAiOrchestrator:
    def __init__(
        self,
        settings: Settings,
        a2a_client: A2AAgentClient,
        store: ExecutionStore,
    ) -> None:
        self.settings = settings
        self.a2a_client = a2a_client
        self.store = store
        self._graph = self._build_triage_graph()

    def _build_triage_graph(self):
        graph = StateGraph(TriageWorkflowState)
        graph.add_node("triage_agent", self._triage_node)
        graph.add_node("assignment_agent", self._assignment_node)
        graph.add_node("validate_backend", self._validate_backend_node)
        graph.add_node("human_review", self._human_review_node)

        graph.set_entry_point("triage_agent")
        graph.add_conditional_edges(
            "triage_agent",
            self._route_after_triage,
            {
                "assign": "assignment_agent",
                "human_review": "human_review",
            },
        )
        graph.add_edge("assignment_agent", "validate_backend")
        graph.add_edge("validate_backend", END)
        graph.add_edge("human_review", END)
        return graph.compile()

    async def _triage_node(self, state: TriageWorkflowState) -> dict[str, Any]:
        t0 = time.perf_counter()
        steps = list(state.get("steps", []))
        try:
            triage_json, task_id = await self.a2a_client.invoke(
                "triage",
                {"title": state["title"], "description": state["description"]},
                state["execution_id"],
            )
            steps.append(AgentStepRecord(
                agent_name="triage",
                protocol="A2A",
                step_name=f"triage_task_{task_id}",
                payload=triage_json,
                duration_ms=int((time.perf_counter() - t0) * 1000),
            ))
            return {"triage_result": triage_json, "steps": steps, "error": None}
        except Exception as exc:
            steps.append(AgentStepRecord(
                agent_name="triage",
                protocol="A2A",
                step_name="triage_failed",
                payload={"error": str(exc)},
                duration_ms=int((time.perf_counter() - t0) * 1000),
            ))
            return {"error": str(exc), "steps": steps}

    def _route_after_triage(self, state: TriageWorkflowState) -> str:
        if state.get("error"):
            return "human_review"
        triage = state.get("triage_result", {})
        if float(triage.get("confidence", 0.0)) < self.settings.ai_confidence_threshold:
            return "human_review"
        return "assign"

    async def _assignment_node(self, state: TriageWorkflowState) -> dict[str, Any]:
        t0 = time.perf_counter()
        steps = list(state.get("steps", []))
        triage = state["triage_result"]
        try:
            assign_json, task_id = await self.a2a_client.invoke(
                "assignment",
                {
                    "category": triage["category"],
                    "priority": triage["priority"],
                    "title": state["title"],
                    "workloads": state.get("workloads_override"),
                },
                state["execution_id"],
            )
            steps.append(AgentStepRecord(
                agent_name="assignment",
                protocol="A2A",
                step_name=f"assignment_task_{task_id}",
                payload=assign_json,
                duration_ms=int((time.perf_counter() - t0) * 1000),
            ))
            return {"assignment_result": assign_json, "steps": steps}
        except Exception as exc:
            steps.append(AgentStepRecord(
                agent_name="assignment",
                protocol="A2A",
                step_name="assignment_failed",
                payload={"error": str(exc)},
                duration_ms=int((time.perf_counter() - t0) * 1000),
            ))
            return {
                "assignment_result": {"recommended_technician_id": None, "reason": str(exc)},
                "steps": steps,
            }

    async def _validate_backend_node(self, state: TriageWorkflowState) -> dict[str, Any]:
        triage = state["triage_result"]
        assign = state.get("assignment_result", {})
        body = {
            "categoryCode": triage["category"],
            "priority": triage["priority"],
            "confidence": triage["confidence"],
            "reason": triage["reason"],
            "keywords": triage.get("keywords", []),
            "recommendedTechnicianId": assign.get("recommended_technician_id"),
            "executionId": state["execution_id"],
        }
        backend_result = await self._post_internal(
            f"/internal/ai/tickets/{state['ticket_id']}/triage-assignment",
            body,
        )
        return {"backend_result": backend_result}

    async def _human_review_node(self, state: TriageWorkflowState) -> dict[str, Any]:
        error = state.get("error")
        triage = state.get("triage_result", {})
        reason = error or f"Low confidence ({triage.get('confidence', 0.0)}): {triage.get('reason', '')}"
        backend_result = await self._post_internal(
            f"/internal/ai/tickets/{state['ticket_id']}/human-review",
            {
                "reason": reason[:500],
                "markAiFailed": bool(error),
                "executionId": state["execution_id"],
            },
        )
        return {"backend_result": backend_result}

    async def _post_internal(self, path: str, payload: dict[str, Any]) -> dict[str, Any]:
        try:
            async with httpx.AsyncClient(timeout=5.0) as client:
                resp = await client.post(
                    f"{self.settings.helpdesk_core_url.rstrip('/')}{path}",
                    json=payload,
                    headers={"X-Internal-Service-Token": self.settings.internal_service_token},
                )
                return {"http_status": resp.status_code, "body": resp.json()}
        except Exception as exc:
            return {"http_status": 0, "error": str(exc)}

    async def run_triage_and_assignment(
        self,
        *,
        ticket_id: str,
        title: str,
        description: str,
        trace_id: str = "",
        workloads_override: list[dict[str, Any]] | None = None,
    ) -> AiExecutionRecord:
        t0 = time.perf_counter()
        execution_id = str(uuid4())
        record = AiExecutionRecord(
            id=execution_id,
            ticket_id=ticket_id,
            execution_type="TRIAGE",
            trace_id=trace_id or execution_id,
            input_snapshot={"title": title, "description": description},
        )
        self.store.save_execution(record)

        final_state = await self._graph.ainvoke({
            "ticket_id": ticket_id,
            "title": title,
            "description": description,
            "trace_id": record.trace_id,
            "execution_id": execution_id,
            "workloads_override": workloads_override,
            "steps": [],
        })

        triage = final_state.get("triage_result", {})
        err = final_state.get("error")
        record.steps = final_state.get("steps", [])
        record.confidence = triage.get("confidence")
        record.error_message = err
        record.output_payload = {
            "triage": triage,
            "assignment": final_state.get("assignment_result"),
            "backend_validation": final_state.get("backend_result"),
        }
        if err:
            record.status = "FAILED"
        elif float(triage.get("confidence", 0.0)) < self.settings.ai_confidence_threshold:
            record.status = "HUMAN_REVIEW_REQUIRED"
        else:
            record.status = "COMPLETED"
        record.duration_ms = int((time.perf_counter() - t0) * 1000)
        record.completed_at = datetime.now(timezone.utc)
        return self.store.save_execution(record)

    async def run_diagnostic(
        self,
        *,
        ticket_id: str,
        title: str,
        description: str,
        category: str = "OTHER",
        trace_id: str = "",
    ) -> AiExecutionRecord:
        t0 = time.perf_counter()
        execution_id = str(uuid4())
        record = AiExecutionRecord(
            id=execution_id,
            ticket_id=ticket_id,
            execution_type="DIAGNOSTIC",
            trace_id=trace_id or execution_id,
            input_snapshot={"title": title, "category": category},
        )
        self.store.save_execution(record)

        try:
            diag_json, task_id = await self.a2a_client.invoke(
                "diagnostic",
                {
                    "ticket_id": ticket_id,
                    "title": title,
                    "description": description,
                    "category": category,
                },
                execution_id,
            )
            record.steps = [
                AgentStepRecord(
                    agent_name="diagnostic",
                    protocol="A2A+MCP",
                    step_name=f"diagnostic_task_{task_id}",
                    payload=diag_json,
                    duration_ms=int((time.perf_counter() - t0) * 1000),
                )
            ]
            record.output_payload = diag_json
            record.status = "COMPLETED"
        except Exception as exc:
            record.error_message = str(exc)
            record.status = "FAILED"

        record.duration_ms = int((time.perf_counter() - t0) * 1000)
        record.completed_at = datetime.now(timezone.utc)
        return self.store.save_execution(record)
