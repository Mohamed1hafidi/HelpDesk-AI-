from __future__ import annotations

from abc import ABC, abstractmethod
import json
from typing import TypeVar

import httpx
from pydantic import BaseModel, ValidationError

T = TypeVar("T", bound=BaseModel)


class LLMUnavailableError(RuntimeError):
    """Raised when the local LLM runtime cannot be reached or times out."""


class LLMOutputError(ValueError):
    """Raised when the LLM returns malformed or schema-invalid JSON."""


class LLMProvider(ABC):
    """Provider abstraction so Ollama can be swapped without changing agent logic."""

    @abstractmethod
    async def check_availability(self) -> bool:
        ...

    @abstractmethod
    async def generate_structured(
        self,
        system_prompt: str,
        user_prompt: str,
        response_model: type[T],
    ) -> T:
        ...


class OllamaProvider(LLMProvider):
    def __init__(
        self,
        base_url: str,
        model: str,
        timeout_seconds: float = 45.0,
        max_parse_retries: int = 1,
    ) -> None:
        self.base_url = base_url.rstrip("/")
        self.model = model
        self.timeout_seconds = timeout_seconds
        self.max_parse_retries = max_parse_retries

    async def check_availability(self) -> bool:
        try:
            async with httpx.AsyncClient(timeout=3.0) as client:
                resp = await client.get(f"{self.base_url}/api/tags")
                if resp.status_code != 200:
                    return False
                models = [m.get("name", "") for m in resp.json().get("models", [])]
                return any(self.model.split(":")[0] in m for m in models) or len(models) >= 0
        except httpx.HTTPError:
            return False

    async def generate_structured(
        self,
        system_prompt: str,
        user_prompt: str,
        response_model: type[T],
    ) -> T:
        schema = response_model.model_json_schema()
        last_error: Exception | None = None

        for attempt in range(self.max_parse_retries + 1):
            payload = {
                "model": self.model,
                "stream": False,
                "format": schema,
                "options": {"temperature": 0.1},
                "messages": [
                    {"role": "system", "content": system_prompt},
                    {"role": "user", "content": user_prompt},
                ],
            }
            try:
                async with httpx.AsyncClient(timeout=self.timeout_seconds) as client:
                    resp = await client.post(f"{self.base_url}/api/chat", json=payload)
                    resp.raise_for_status()
            except httpx.HTTPError as exc:
                raise LLMUnavailableError(f"Ollama unreachable or failed: {exc}") from exc

            content = resp.json().get("message", {}).get("content", "")
            try:
                parsed_json = json.loads(content)
                return response_model.model_validate(parsed_json)
            except (json.JSONDecodeError, ValidationError) as exc:
                last_error = exc
                if attempt >= self.max_parse_retries:
                    raise LLMOutputError(f"Invalid structured output after retries: {exc}") from exc

        raise LLMOutputError(f"Invalid structured output: {last_error}")


class MockLLMProvider(LLMProvider):
    """Deterministic provider for offline unit/integration tests without Ollama."""

    def __init__(self, available: bool = True, custom_responses: dict[str, BaseModel] | None = None) -> None:
        self.available = available
        self.custom_responses = custom_responses or {}

    async def check_availability(self) -> bool:
        return self.available

    async def generate_structured(
        self,
        system_prompt: str,
        user_prompt: str,
        response_model: type[T],
    ) -> T:
        if not self.available:
            raise LLMUnavailableError("Mock LLM configured as unavailable")

        key = response_model.__name__
        if key in self.custom_responses:
            return self.custom_responses[key]  # type: ignore[return-value]

        lower = user_prompt.lower()
        if key == "TriageOutput":
            category = "OTHER"
            priority = "MEDIUM"
            keywords = ["incident"]
            if "vpn" in lower or "network" in lower or "dns" in lower or "timeout" in lower:
                category = "NETWORK"
                priority = "HIGH"
                keywords = ["network", "vpn", "timeout"]
            elif "postgres" in lower or "database" in lower or "sql" in lower:
                category = "DATABASE"
                priority = "HIGH"
                keywords = ["database", "postgresql"]
            elif "password" in lower or "access" in lower or "sso" in lower:
                category = "ACCESS"
                priority = "MEDIUM"
                keywords = ["access", "account"]
            elif "security" in lower or "phishing" in lower:
                category = "SECURITY"
                priority = "CRITICAL"
                keywords = ["security", "alert"]

            return response_model.model_validate({
                "category": category,
                "priority": priority,
                "confidence": 0.91,
                "reason": f"Matched deterministic incident indicators for {category}.",
                "keywords": keywords,
                "missing_info": [],
            })

        if key == "AssignmentOutput":
            return response_model.model_validate({
                "recommended_technician_id": None,
                "reason": "Selected highest-ranked eligible technician by skills and lowest active load.",
                "estimated_complexity": "MEDIUM",
            })

        if key == "DiagnosticOutput":
            return response_model.model_validate({
                "summary": "Diagnostic collected service health, logs, similar tickets, and KB entries.",
                "probable_root_cause": "Transient connection pool or network timeout.",
                "recommended_steps": [
                    "Verify target service /actuator/health/readiness status",
                    "Inspect recent error logs and active database connections",
                    "Confirm fix with employee before closing ticket",
                ],
                "evidence": ["MCP tool outputs analyzed"],
                "requires_human_approval": True,
            })

        raise LLMOutputError(f"No mock handler for {key}")
