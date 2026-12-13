package com.helpdesk.core.controller;

import com.helpdesk.core.domain.enums.Priority;
import com.helpdesk.core.domain.enums.TicketStatus;
import com.helpdesk.core.dto.TicketDtos.AddCommentRequest;
import com.helpdesk.core.dto.TicketDtos.AssignTicketRequest;
import com.helpdesk.core.dto.TicketDtos.CommentResponse;
import com.helpdesk.core.dto.TicketDtos.CreateTicketRequest;
import com.helpdesk.core.dto.TicketDtos.ReopenTicketRequest;
import com.helpdesk.core.dto.TicketDtos.TicketHistoryResponse;
import com.helpdesk.core.dto.TicketDtos.TicketResponse;
import com.helpdesk.core.dto.TicketDtos.UpdateStatusRequest;
import com.helpdesk.core.dto.TicketDtos.UpdateTicketRequest;
import com.helpdesk.core.security.UserPrincipal;
import com.helpdesk.core.service.AiPlatformClient;
import com.helpdesk.core.service.AiPlatformClient.DiagnosticTriggerResult;
import com.helpdesk.core.service.IdempotencyService;
import com.helpdesk.core.service.TicketService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/tickets")
public class TicketController {

    private final TicketService ticketService;
    private final IdempotencyService idempotencyService;
    private final AiPlatformClient aiPlatformClient;

    public TicketController(
        TicketService ticketService,
        IdempotencyService idempotencyService,
        AiPlatformClient aiPlatformClient
    ) {
        this.ticketService = ticketService;
        this.idempotencyService = idempotencyService;
        this.aiPlatformClient = aiPlatformClient;
    }

    @PostMapping
    public ResponseEntity<TicketResponse> create(
        @Valid @RequestBody CreateTicketRequest request,
        @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
        @AuthenticationPrincipal UserPrincipal principal
    ) {
        return idempotencyService.execute(
            idempotencyKey,
            "POST:/api/tickets:" + principal.getId(),
            request,
            TicketResponse.class,
            HttpStatus.CREATED,
            () -> ticketService.createTicket(request, principal)
        );
    }

    @GetMapping
    public ResponseEntity<Page<TicketResponse>> search(
        @RequestParam(required = false) TicketStatus status,
        @RequestParam(required = false) Priority priority,
        @RequestParam(required = false) String categoryCode,
        @RequestParam(required = false) UUID technicianId,
        @RequestParam(required = false) String keyword,
        @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
        @AuthenticationPrincipal UserPrincipal principal
    ) {
        return ResponseEntity.ok(ticketService.searchTickets(
            status, priority, categoryCode, technicianId, keyword, pageable, principal
        ));
    }

    @GetMapping("/{id}")
    public ResponseEntity<TicketResponse> getById(
        @PathVariable UUID id,
        @AuthenticationPrincipal UserPrincipal principal
    ) {
        return ResponseEntity.ok(ticketService.getTicket(id, principal));
    }

    @PatchMapping("/{id}")
    public ResponseEntity<TicketResponse> updateDetails(
        @PathVariable UUID id,
        @Valid @RequestBody UpdateTicketRequest request,
        @AuthenticationPrincipal UserPrincipal principal
    ) {
        return ResponseEntity.ok(ticketService.updateTicketDetails(id, request, principal));
    }

    @PostMapping("/{id}/assign")
    @PreAuthorize("hasAnyRole('ADMIN', 'TECHNICIAN')")
    public ResponseEntity<TicketResponse> assign(
        @PathVariable UUID id,
        @Valid @RequestBody AssignTicketRequest request,
        @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
        @AuthenticationPrincipal UserPrincipal principal
    ) {
        return idempotencyService.execute(
            idempotencyKey,
            "POST:/api/tickets/" + id + "/assign",
            request,
            TicketResponse.class,
            HttpStatus.OK,
            () -> ticketService.assignTechnician(id, request.technicianId(), principal)
        );
    }

    @PostMapping("/{id}/diagnostic")
    @PreAuthorize("hasAnyRole('ADMIN', 'TECHNICIAN')")
    public ResponseEntity<DiagnosticTriggerResult> requestDiagnostic(
        @PathVariable UUID id,
        @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId,
        @AuthenticationPrincipal UserPrincipal principal
    ) {
        ticketService.recordDiagnosticRequest(id, principal);
        DiagnosticTriggerResult result = aiPlatformClient.triggerDiagnostic(id, correlationId);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(result);
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAnyRole('ADMIN', 'TECHNICIAN')")
    public ResponseEntity<TicketResponse> updateStatus(
        @PathVariable UUID id,
        @Valid @RequestBody UpdateStatusRequest request,
        @AuthenticationPrincipal UserPrincipal principal
    ) {
        return ResponseEntity.ok(ticketService.updateStatus(id, request, principal));
    }

    @PostMapping("/{id}/reopen")
    public ResponseEntity<TicketResponse> reopen(
        @PathVariable UUID id,
        @Valid @RequestBody ReopenTicketRequest request,
        @AuthenticationPrincipal UserPrincipal principal
    ) {
        return ResponseEntity.ok(ticketService.reopenTicket(id, request, principal));
    }

    @PostMapping("/{id}/comments")
    public ResponseEntity<CommentResponse> addComment(
        @PathVariable UUID id,
        @Valid @RequestBody AddCommentRequest request,
        @AuthenticationPrincipal UserPrincipal principal
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ticketService.addComment(id, request, principal));
    }

    @GetMapping("/{id}/comments")
    public ResponseEntity<List<CommentResponse>> listComments(
        @PathVariable UUID id,
        @AuthenticationPrincipal UserPrincipal principal
    ) {
        return ResponseEntity.ok(ticketService.listComments(id, principal));
    }

    @GetMapping("/{id}/history")
    public ResponseEntity<List<TicketHistoryResponse>> getHistory(
        @PathVariable UUID id,
        @AuthenticationPrincipal UserPrincipal principal
    ) {
        return ResponseEntity.ok(ticketService.getHistory(id, principal));
    }
}
