package com.helpdesk.core.dto;

import com.helpdesk.core.domain.enums.Priority;
import com.helpdesk.core.domain.enums.TicketStatus;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.UUID;

public final class InternalAiDtos {

    private InternalAiDtos() {
    }

    public record AiTriageAssignmentRequest(
        @NotBlank(message = "Category code is required")
        String categoryCode,

        Priority priority,

        @DecimalMin("0.0") @DecimalMax("1.0")
        double confidence,

        String reason,

        List<String> keywords,

        UUID recommendedTechnicianId,

        String executionId
    ) {
    }

    public record AiHumanReviewRequest(
        @NotBlank(message = "Reason is required")
        String reason,

        boolean markAiFailed,

        String executionId
    ) {
    }

    public record AiValidationResult(
        UUID ticketId,
        TicketStatus resultingStatus,
        String categoryCode,
        Priority priority,
        UUID assignedTechnicianId,
        boolean autoAssigned,
        boolean humanReviewRequired,
        String message
    ) {
    }

    public record SanitizedSimilarTicket(
        UUID id,
        String reference,
        String title,
        String categoryCode,
        Priority priority,
        TicketStatus status,
        String resolutionReport
    ) {
    }
}
