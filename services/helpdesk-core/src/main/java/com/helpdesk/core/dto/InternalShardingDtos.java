package com.helpdesk.core.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public final class InternalShardingDtos {

    private InternalShardingDtos() {
    }

    public record HistoryRequest(
        @NotNull(message = "ticketId is required")
        UUID ticketId,
        UUID actorId,
        @NotBlank(message = "action is required")
        String action,
        String oldStatus,
        String newStatus,
        String details
    ) {
    }

    public record ExecutionRequest(
        @NotNull(message = "ticketId is required")
        UUID ticketId,
        @NotBlank(message = "executionType is required")
        String executionType,
        String traceId,
        String status,
        Double confidence
    ) {
    }
}
