package com.helpdesk.core.controller;

import com.helpdesk.core.dto.InternalAiDtos.AiHumanReviewRequest;
import com.helpdesk.core.dto.InternalAiDtos.AiTriageAssignmentRequest;
import com.helpdesk.core.dto.InternalAiDtos.AiValidationResult;
import com.helpdesk.core.dto.InternalAiDtos.SanitizedSimilarTicket;
import com.helpdesk.core.dto.TicketDtos.TicketHistoryResponse;
import com.helpdesk.core.dto.UserDtos.TechnicianWorkloadResponse;
import com.helpdesk.core.service.InternalAiService;
import com.helpdesk.core.service.UserService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/ai")
@PreAuthorize("hasRole('INTERNAL_AI')")
public class InternalAiController {

    private final InternalAiService internalAiService;
    private final UserService userService;

    public InternalAiController(InternalAiService internalAiService, UserService userService) {
        this.internalAiService = internalAiService;
        this.userService = userService;
    }

    @GetMapping("/technicians/eligible")
    public ResponseEntity<List<TechnicianWorkloadResponse>> eligibleTechnicians() {
        return ResponseEntity.ok(userService.getTechnicianWorkloads());
    }

    @PostMapping("/tickets/{id}/triage-assignment")
    public ResponseEntity<AiValidationResult> applyTriageAssignment(
        @PathVariable UUID id,
        @Valid @RequestBody AiTriageAssignmentRequest request
    ) {
        return ResponseEntity.ok(internalAiService.applyTriageAndAssignment(id, request));
    }

    @PostMapping("/tickets/{id}/human-review")
    public ResponseEntity<AiValidationResult> humanReview(
        @PathVariable UUID id,
        @Valid @RequestBody AiHumanReviewRequest request
    ) {
        return ResponseEntity.ok(internalAiService.sendToHumanReview(id, request));
    }

    @GetMapping("/tickets/search-similar")
    public ResponseEntity<List<SanitizedSimilarTicket>> searchSimilar(
        @RequestParam(required = false) String query,
        @RequestParam(required = false) String category,
        @RequestParam(defaultValue = "5") int limit
    ) {
        return ResponseEntity.ok(internalAiService.searchSimilarResolvedTickets(query, category, limit));
    }

    @GetMapping("/tickets/{id}/history")
    public ResponseEntity<List<TicketHistoryResponse>> ticketHistory(@PathVariable UUID id) {
        return ResponseEntity.ok(internalAiService.getTicketHistory(id));
    }
}
