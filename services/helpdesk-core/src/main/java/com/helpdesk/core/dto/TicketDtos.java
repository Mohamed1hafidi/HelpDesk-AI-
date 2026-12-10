package com.helpdesk.core.dto;

import com.helpdesk.core.domain.enums.Priority;
import com.helpdesk.core.domain.enums.TicketAction;
import com.helpdesk.core.domain.enums.TicketStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public final class TicketDtos {

    private TicketDtos() {
    }

    public record CreateTicketRequest(
        @NotBlank(message = "Title is required")
        @Size(min = 5, max = 200, message = "Title must be between 5 and 200 characters")
        String title,

        @NotBlank(message = "Description is required")
        @Size(min = 10, max = 5000, message = "Description must be between 10 and 5000 characters")
        String description,

        String categoryCode,

        Priority priority,

        String attachmentsMetadata
    ) {
    }

    public record UpdateTicketRequest(
        @Size(min = 5, max = 200, message = "Title must be between 5 and 200 characters")
        String title,

        @Size(min = 10, max = 5000, message = "Description must be between 10 and 5000 characters")
        String description,

        String categoryCode,

        Priority priority
    ) {
    }

    public record UpdateStatusRequest(
        @NotNull(message = "Target status is required")
        TicketStatus status,

        @Size(max = 5000)
        String resolutionReport,

        @Size(max = 500)
        String reason
    ) {
    }

    public record AssignTicketRequest(
        @NotNull(message = "Technician ID is required")
        UUID technicianId
    ) {
    }

    public record ReopenTicketRequest(
        @NotBlank(message = "Reopen reason is required")
        @Size(min = 5, max = 500, message = "Reopen reason must be between 5 and 500 characters")
        String reason
    ) {
    }

    public record AddCommentRequest(
        @NotBlank(message = "Comment content is required")
        @Size(min = 2, max = 3000, message = "Comment must be between 2 and 3000 characters")
        String content,

        boolean resolutionReport
    ) {
    }

    public record TicketResponse(
        UUID id,
        String reference,
        String title,
        String description,
        String categoryCode,
        String categoryName,
        Priority priority,
        TicketStatus status,
        UUID creatorId,
        String creatorName,
        UUID technicianId,
        String technicianName,
        String attachmentsMetadata,
        String resolutionReport,
        Instant resolvedAt,
        Instant closedAt,
        Instant createdAt,
        Instant updatedAt
    ) {
    }

    public record CommentResponse(
        UUID id,
        UUID ticketId,
        UUID authorId,
        String authorName,
        String authorRole,
        String content,
        boolean resolutionReport,
        Instant createdAt
    ) {
    }

    public record TicketHistoryResponse(
        UUID id,
        UUID ticketId,
        UUID actorId,
        TicketAction action,
        TicketStatus oldStatus,
        TicketStatus newStatus,
        String details,
        Instant createdAt
    ) {
    }

    public record DashboardStatsResponse(
        long totalTickets,
        Map<TicketStatus, Long> byStatus,
        Map<Priority, Long> byPriority,
        long availableTechnicians
    ) {
    }
}
