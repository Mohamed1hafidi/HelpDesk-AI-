from __future__ import annotations

from pathlib import Path
import re
from typing import Any
from uuid import UUID

import httpx
from mcp.server import MCPServer

from app.config import Settings

ALLOWED_SERVICES = {
    "helpdesk-core": "http://helpdesk-core:8082/actuator/health/readiness",
    "api-gateway": "http://api-gateway:8081/actuator/health/readiness",
    "notification-service": "http://notification-service:8083/actuator/health/readiness",
    "ollama": "http://ollama:11434/api/tags",
}

SECRET_PATTERNS = [
    re.compile(r"(Bearer\s+)[A-Za-z0-9\-._~+/]+=*", re.IGNORECASE),
    re.compile(r"(password|secret|token|authorization)\s*[:=]\s*[^\s,;]+", re.IGNORECASE),
]


def redact_secrets(text: str) -> str:
    sanitized = text
    for pattern in SECRET_PATTERNS:
        sanitized = pattern.sub(r"\1=[REDACTED]", sanitized)
    return sanitized


def create_helpdesk_mcp_server(settings: Settings) -> MCPServer:
    mcp = MCPServer(
        name="helpdesk-diagnostics-mcp",
        title="HelpDesk AI Read-Only Diagnostic MCP Server",
        instructions="Provides controlled read-only diagnostic tools for IT incident analysis.",
    )

    @mcp.tool()
    async def get_service_health(service_name: str) -> dict[str, Any]:
        """Check health status of an allowlisted HelpDesk microservice."""
        key = service_name.strip().lower()
        if key not in ALLOWED_SERVICES:
            return {
                "service": key,
                "status": "REJECTED",
                "error": f"Unknown service '{key}'. Allowed: {sorted(ALLOWED_SERVICES.keys())}",
            }

        url = ALLOWED_SERVICES[key]
        if key == "helpdesk-core":
            url = f"{settings.helpdesk_core_url.rstrip('/')}/actuator/health/readiness"
        elif key == "ollama":
            url = f"{settings.ollama_base_url.rstrip('/')}/api/tags"

        try:
            async with httpx.AsyncClient(timeout=3.0) as client:
                resp = await client.get(url)
                return {
                    "service": key,
                    "http_status": resp.status_code,
                    "healthy": resp.status_code == 200,
                    "details": redact_secrets(resp.text[:400]),
                }
        except httpx.HTTPError as exc:
            return {"service": key, "healthy": False, "status": "UNAVAILABLE", "error": str(exc)}

    @mcp.tool()
    async def get_kubernetes_pods(namespace: str = "helpdesk-ai") -> dict[str, Any]:
        """Inspect pod status in the confined helpdesk-ai Kubernetes namespace (read-only)."""
        ns = namespace.strip()
        if ns != settings.kubernetes_namespace:
            return {
                "namespace": ns,
                "status": "REJECTED",
                "error": f"Access confined to namespace '{settings.kubernetes_namespace}'",
            }
        sa_token_path = Path("/var/run/secrets/kubernetes.io/serviceaccount/token")
        if not sa_token_path.exists():
            return {
                "namespace": ns,
                "status": "KUBERNETES_NOT_ACTIVE",
                "pods": [],
                "note": "Running outside Kubernetes cluster; pod inspection unavailable in Compose dev mode.",
            }
        try:
            token = sa_token_path.read_text(encoding="utf-8").strip()
            k8s_url = f"https://kubernetes.default.svc/api/v1/namespaces/{ns}/pods"
            async with httpx.AsyncClient(timeout=3.0, verify="/var/run/secrets/kubernetes.io/serviceaccount/ca.crt") as client:
                resp = await client.get(k8s_url, headers={"Authorization": f"Bearer {token}"})
                resp.raise_for_status()
                items = resp.json().get("items", [])[:20]
                pods = [
                    {
                        "name": p.get("metadata", {}).get("name"),
                        "phase": p.get("status", {}).get("phase"),
                    }
                    for p in items
                ]
                return {"namespace": ns, "status": "OK", "pods": pods}
        except Exception as exc:
            return {"namespace": ns, "status": "UNAVAILABLE", "error": str(exc)}

    @mcp.tool()
    async def get_recent_logs(service_name: str, limit: int = 30) -> dict[str, Any]:
        """Retrieve sanitized recent log lines for an allowlisted service (max 100 lines)."""
        key = service_name.strip().lower()
        if key not in ALLOWED_SERVICES:
            return {"service": key, "status": "REJECTED", "error": "Service not allowlisted"}
        capped_limit = max(1, min(limit, 100))
        # In Phase 9 Loki integration, this queries Loki API; falls back cleanly before Loki is started
        return {
            "service": key,
            "limit": capped_limit,
            "status": "LOG_BACKEND_NOT_CONFIGURED",
            "lines": [
                redact_secrets(f"[INFO] {key} diagnostic probe executed (Loki activated in Phase 9)")
            ],
        }

    @mcp.tool()
    async def search_similar_tickets(query: str, category: str = "", limit: int = 5) -> dict[str, Any]:
        """Search sanitized resolved/closed tickets from HelpDesk Core."""
        safe_limit = max(1, min(limit, 10))
        try:
            async with httpx.AsyncClient(timeout=4.0) as client:
                resp = await client.get(
                    f"{settings.helpdesk_core_url.rstrip('/')}/internal/ai/tickets/search-similar",
                    params={"query": query[:120], "category": category[:40], "limit": safe_limit},
                    headers={"X-Internal-Service-Token": settings.internal_service_token},
                )
                resp.raise_for_status()
                return {"status": "OK", "results": resp.json()}
        except httpx.HTTPError as exc:
            return {"status": "UNAVAILABLE", "results": [], "error": str(exc)}

    @mcp.tool()
    async def get_ticket_history(ticket_id: str) -> dict[str, Any]:
        """Fetch audit history of a specific ticket UUID from HelpDesk Core."""
        try:
            validated_uuid = str(UUID(ticket_id.strip()))
        except ValueError:
            return {"status": "REJECTED", "error": "Invalid ticket_id UUID"}

        try:
            async with httpx.AsyncClient(timeout=4.0) as client:
                resp = await client.get(
                    f"{settings.helpdesk_core_url.rstrip('/')}/internal/ai/tickets/{validated_uuid}/history",
                    headers={"X-Internal-Service-Token": settings.internal_service_token},
                )
                resp.raise_for_status()
                return {"status": "OK", "history": resp.json()[:25]}
        except httpx.HTTPError as exc:
            return {"status": "UNAVAILABLE", "history": [], "error": str(exc)}

    @mcp.tool()
    async def search_knowledge_base(query: str, limit: int = 3) -> dict[str, Any]:
        """Search local Markdown knowledge base files under docs/kb."""
        kb_root = Path(settings.kb_dir).resolve()
        if not kb_root.exists():
            return {"status": "EMPTY", "matches": []}

        terms = [t.lower() for t in query.split() if len(t) >= 2][:6]
        safe_limit = max(1, min(limit, 5))
        matches: list[dict[str, Any]] = []

        for md_file in sorted(kb_root.glob("*.md")):
            content = md_file.read_text(encoding="utf-8")
            lowered = content.lower()
            score = sum(1 for term in terms if term in lowered) if terms else 1
            if score > 0:
                matches.append({
                    "article": md_file.name,
                    "score": score,
                    "excerpt": redact_secrets(content[:500]),
                })

        matches.sort(key=lambda m: m["score"], reverse=True)
        return {"status": "OK", "matches": matches[:safe_limit]}

    return mcp
