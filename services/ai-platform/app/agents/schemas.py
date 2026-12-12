from __future__ import annotations

from typing import Literal
from pydantic import BaseModel, Field

AllowedCategory = Literal[
    "NETWORK",
    "DATABASE",
    "ACCESS",
    "HARDWARE",
    "SOFTWARE",
    "SECURITY",
    "OTHER",
]
AllowedPriority = Literal["LOW", "MEDIUM", "HIGH", "CRITICAL"]


class TriageOutput(BaseModel):
    category: AllowedCategory
    priority: AllowedPriority
    confidence: float = Field(ge=0.0, le=1.0)
    reason: str = Field(min_length=3, max_length=600)
    keywords: list[str] = Field(default_factory=list, max_length=10)
    missing_info: list[str] = Field(default_factory=list, max_length=5)


class AssignmentOutput(BaseModel):
    recommended_technician_id: str | None = None
    reason: str = Field(min_length=3, max_length=600)
    estimated_complexity: Literal["LOW", "MEDIUM", "HIGH"] = "MEDIUM"


class DiagnosticOutput(BaseModel):
    summary: str = Field(min_length=5, max_length=1000)
    probable_root_cause: str = Field(min_length=3, max_length=600)
    recommended_steps: list[str] = Field(default_factory=list, max_length=8)
    evidence: list[str] = Field(default_factory=list, max_length=10)
    requires_human_approval: bool = True
