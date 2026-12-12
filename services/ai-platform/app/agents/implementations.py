from __future__ import annotations

from typing import Any
import httpx
from mcp.server import MCPServer

from app.agents.schemas import AssignmentOutput, DiagnosticOutput, TriageOutput
from app.config import Settings
from app.llm.provider import LLMProvider


class TriageAgent:
    def __init__(self, llm: LLMProvider) -> None:
        self.llm = llm

    async def analyze(self, title: str, description: str) -> TriageOutput:
        system_prompt = (
            "You are an IT HelpDesk Triage Agent. Classify the incident into one category "
            "(NETWORK, DATABASE, ACCESS, HARDWARE, SOFTWARE, SECURITY, OTHER), assign priority "
            "(LOW, MEDIUM, HIGH, CRITICAL), estimate confidence (0.0-1.0), extract keywords, "
            "and list missing_info if unclear. Respond strictly in JSON matching the schema."
        )
        user_prompt = f"Ticket Title: {title}\nTicket Description: {description}"
        return await self.llm.generate_structured(system_prompt, user_prompt, TriageOutput)


class AssignmentAgent:
    def __init__(self, llm: LLMProvider, settings: Settings) -> None:
        self.llm = llm
        self.settings = settings

    async def fetch_workloads(self) -> list[dict[str, Any]]:
        try:
            async with httpx.AsyncClient(timeout=4.0) as client:
                resp = await client.get(
                    f"{self.settings.helpdesk_core_url.rstrip('/')}/internal/ai/technicians/eligible",
                    headers={"X-Internal-Service-Token": self.settings.internal_service_token},
                )
                resp.raise_for_status()
                return resp.json()
        except httpx.HTTPError:
            return []

    async def recommend(
        self,
        category: str,
        priority: str,
        title: str,
        workloads_override: list[dict[str, Any]] | None = None,
    ) -> AssignmentOutput:
        workloads = workloads_override if workloads_override is not None else await self.fetch_workloads()
        # Deterministic backend filter: never allow LLM to recommend unavailable or full technicians
        eligible = [w for w in workloads if w.get("eligibleForAssignment") is True]
        if not eligible:
            return AssignmentOutput(
                recommended_technician_id=None,
                reason="No eligible technician available under deterministic workload limits.",
                estimated_complexity="HIGH" if priority in ("HIGH", "CRITICAL") else "MEDIUM",
            )

        def score(tech: dict[str, Any]) -> tuple[int, int]:
            skill_level = 0
            for skill in tech.get("skills", []):
                if str(skill.get("categoryCode", "")).upper() == category.upper():
                    skill_level = int(skill.get("proficiencyLevel", 0))
                    break
            active = int(tech.get("activeTickets", 0))
            return (skill_level, -active)

        ranked = sorted(eligible, key=score, reverse=True)
        best = ranked[0]

        llm_result = await self.llm.generate_structured(
            "You are an IT HelpDesk Assignment Agent. Rank the pre-filtered eligible technicians "
            "without inventing availability. Explain the recommendation concisely in JSON.",
            (
                f"Incident: {title} | Category: {category} | Priority: {priority}\n"
                f"Eligible Technicians (ranked by skill & load): {ranked[:3]}"
            ),
            AssignmentOutput,
        )

        eligible_ids = {str(item["technicianId"]) for item in eligible}
        chosen_id = (
            llm_result.recommended_technician_id
            if llm_result.recommended_technician_id in eligible_ids
            else str(best["technicianId"])
        )
        return AssignmentOutput(
            recommended_technician_id=chosen_id,
            reason=llm_result.reason,
            estimated_complexity=llm_result.estimated_complexity,
        )


class DiagnosticAgent:
    def __init__(self, llm: LLMProvider, mcp_server: MCPServer) -> None:
        self.llm = llm
        self.mcp_server = mcp_server

    async def diagnose(
        self,
        ticket_id: str,
        title: str,
        description: str,
        category: str = "OTHER",
    ) -> tuple[DiagnosticOutput, list[str]]:
        # Real MCP tool discovery
        tools = await self.mcp_server.list_tools()
        discovered_names = [t.name for t in tools]

        # Controlled read-only MCP invocations
        evidence_bundle: dict[str, Any] = {"discovered_mcp_tools": discovered_names}
        invoked: list[str] = []

        target_service = "helpdesk-core"
        if "gateway" in description.lower():
            target_service = "api-gateway"

        for tool_name, args in [
            ("get_service_health", {"service_name": target_service}),
            ("search_knowledge_base", {"query": f"{category} {title}", "limit": 2}),
            ("search_similar_tickets", {"query": title, "category": category, "limit": 3}),
            ("get_ticket_history", {"ticket_id": ticket_id}),
            ("get_recent_logs", {"service_name": target_service, "limit": 15}),
        ]:
            if tool_name in discovered_names:
                raw_res = await self.mcp_server.call_tool(tool_name, args)
                evidence_bundle[tool_name] = str(raw_res)[:800]
                invoked.append(tool_name)

        output = await self.llm.generate_structured(
            "You are an IT HelpDesk Diagnostic Agent. Summarize probable root cause and safe, "
            "non-destructive next steps based strictly on the MCP tool evidence. "
            "Always set requires_human_approval=true.",
            f"Ticket {ticket_id}: {title}\nDescription: {description}\nMCP Evidence: {evidence_bundle}",
            DiagnosticOutput,
        )
        output.requires_human_approval = True
        return output, invoked
