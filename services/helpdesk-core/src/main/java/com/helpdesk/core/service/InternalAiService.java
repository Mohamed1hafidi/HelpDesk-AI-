package com.helpdesk.core.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpdesk.core.domain.entity.Category;
import com.helpdesk.core.domain.entity.OutboxEvent;
import com.helpdesk.core.domain.entity.Ticket;
import com.helpdesk.core.domain.entity.TicketHistory;
import com.helpdesk.core.domain.entity.User;
import com.helpdesk.core.domain.enums.Priority;
import com.helpdesk.core.domain.enums.Role;
import com.helpdesk.core.domain.enums.TicketAction;
import com.helpdesk.core.domain.enums.TicketStatus;
import com.helpdesk.core.dto.InternalAiDtos.AiHumanReviewRequest;
import com.helpdesk.core.dto.InternalAiDtos.AiTriageAssignmentRequest;
import com.helpdesk.core.dto.InternalAiDtos.AiValidationResult;
import com.helpdesk.core.dto.InternalAiDtos.SanitizedSimilarTicket;
import com.helpdesk.core.dto.TicketDtos.TicketHistoryResponse;
import com.helpdesk.core.exception.ResourceNotFoundException;
import com.helpdesk.core.repository.CategoryRepository;
import com.helpdesk.core.repository.OutboxEventRepository;
import com.helpdesk.core.repository.TicketHistoryRepository;
import com.helpdesk.core.repository.TicketRepository;
import com.helpdesk.core.repository.UserRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deterministically validates AI agent suggestions before mutating HelpDesk Core state.
 * LLMs never update the database directly.
 */
@Service
public class InternalAiService {

    private final TicketRepository ticketRepository;
    private final CategoryRepository categoryRepository;
    private final UserRepository userRepository;
    private final TicketHistoryRepository historyRepository;
    private final OutboxEventRepository outboxRepository;
    private final ObjectMapper objectMapper;
    private final double confidenceThreshold;

    public InternalAiService(
        TicketRepository ticketRepository,
        CategoryRepository categoryRepository,
        UserRepository userRepository,
        TicketHistoryRepository historyRepository,
        OutboxEventRepository outboxRepository,
        ObjectMapper objectMapper,
        @Value("${app.ai.confidence-threshold:0.65}") double confidenceThreshold
    ) {
        this.ticketRepository = ticketRepository;
        this.categoryRepository = categoryRepository;
        this.userRepository = userRepository;
        this.historyRepository = historyRepository;
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
        this.confidenceThreshold = confidenceThreshold;
    }

    @Transactional
    public AiValidationResult applyTriageAndAssignment(UUID ticketId, AiTriageAssignmentRequest request) {
        Ticket ticket = ticketRepository.findById(ticketId)
            .orElseThrow(() -> new ResourceNotFoundException("Ticket not found"));

        if (ticket.getStatus() == TicketStatus.CLOSED || ticket.getStatus() == TicketStatus.RESOLVED) {
            return new AiValidationResult(
                ticket.getId(),
                ticket.getStatus(),
                ticket.getCategory() != null ? ticket.getCategory().getCode() : "OTHER",
                ticket.getPriority(),
                ticket.getTechnician() != null ? ticket.getTechnician().getId() : null,
                false,
                false,
                "Ticket already resolved or closed; AI suggestion ignored"
            );
        }

        if (request.confidence() < confidenceThreshold) {
            return sendToHumanReview(
                ticketId,
                new AiHumanReviewRequest(
                    "Low AI confidence (" + request.confidence() + "): " + request.reason(),
                    false,
                    request.executionId()
                )
            );
        }

        Category fallbackCategory = ticket.getCategory();
        Category category = categoryRepository.findByCodeIgnoreCase(request.categoryCode().trim())
            .filter(Category::isActive)
            .orElseGet(() -> categoryRepository.findByCodeIgnoreCase("OTHER").orElse(fallbackCategory));

        TicketStatus oldStatus = ticket.getStatus();
        ticket.setCategory(category);
        if (request.priority() != null) {
            ticket.setPriority(request.priority());
        }
        ticket.setStatus(TicketStatus.TRIAGED);

        boolean autoAssigned = false;
        boolean humanReviewRequired = false;
        String note = "AI triage validated (executionId=" + request.executionId() + ")";

        if (request.recommendedTechnicianId() != null) {
            User tech = userRepository.findById(request.recommendedTechnicianId()).orElse(null);
            if (isTechnicianEligible(tech)) {
                ticket.setTechnician(tech);
                ticket.setStatus(TicketStatus.ASSIGNED);
                autoAssigned = true;
                note += "; auto-assigned to " + tech.getEmail();
            } else {
                humanReviewRequired = true;
                note += "; recommended technician unavailable or overloaded, awaiting human assignment";
            }
        } else {
            humanReviewRequired = true;
        }

        ticket = ticketRepository.save(ticket);
        historyRepository.save(new TicketHistory(
            ticket,
            null,
            autoAssigned ? TicketAction.ASSIGNED : TicketAction.AI_TRIAGED,
            oldStatus,
            ticket.getStatus(),
            note
        ));

        if (autoAssigned) {
            enqueueAssignedOutbox(ticket);
        }

        return new AiValidationResult(
            ticket.getId(),
            ticket.getStatus(),
            ticket.getCategory() != null ? ticket.getCategory().getCode() : "OTHER",
            ticket.getPriority(),
            ticket.getTechnician() != null ? ticket.getTechnician().getId() : null,
            autoAssigned,
            humanReviewRequired,
            note
        );
    }

    @Transactional
    public AiValidationResult sendToHumanReview(UUID ticketId, AiHumanReviewRequest request) {
        Ticket ticket = ticketRepository.findById(ticketId)
            .orElseThrow(() -> new ResourceNotFoundException("Ticket not found"));

        TicketStatus oldStatus = ticket.getStatus();
        if (request.markAiFailed()
            && (oldStatus == TicketStatus.OPEN || oldStatus == TicketStatus.AI_PENDING)) {
            ticket.setStatus(TicketStatus.AI_FAILED);
            ticket = ticketRepository.save(ticket);
        }

        historyRepository.save(new TicketHistory(
            ticket,
            null,
            TicketAction.AI_FAILED,
            oldStatus,
            ticket.getStatus(),
            "Human review requested (" + request.executionId() + "): " + request.reason()
        ));

        return new AiValidationResult(
            ticket.getId(),
            ticket.getStatus(),
            ticket.getCategory() != null ? ticket.getCategory().getCode() : "OTHER",
            ticket.getPriority(),
            ticket.getTechnician() != null ? ticket.getTechnician().getId() : null,
            false,
            true,
            request.reason()
        );
    }

    @Transactional(readOnly = true)
    public List<SanitizedSimilarTicket> searchSimilarResolvedTickets(String query, String categoryCode, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 10));
        Specification<Ticket> spec = (root, q, cb) -> {
            var resolvedOrClosed = root.get("status").in(TicketStatus.RESOLVED, TicketStatus.CLOSED);
            if (categoryCode != null && !categoryCode.isBlank()) {
                var catMatch = cb.equal(cb.upper(root.get("category").get("code")), categoryCode.trim().toUpperCase());
                if (query != null && !query.isBlank()) {
                    String pattern = "%" + query.trim().toLowerCase() + "%";
                    return cb.and(resolvedOrClosed, catMatch, cb.or(
                        cb.like(cb.lower(root.get("title")), pattern),
                        cb.like(cb.lower(root.get("description")), pattern)
                    ));
                }
                return cb.and(resolvedOrClosed, catMatch);
            }
            if (query != null && !query.isBlank()) {
                String pattern = "%" + query.trim().toLowerCase() + "%";
                return cb.and(resolvedOrClosed, cb.or(
                    cb.like(cb.lower(root.get("title")), pattern),
                    cb.like(cb.lower(root.get("description")), pattern)
                ));
            }
            return resolvedOrClosed;
        };

        return ticketRepository.findAll(
            spec,
            PageRequest.of(0, safeLimit, Sort.by(Sort.Direction.DESC, "resolvedAt"))
        ).getContent().stream()
            .map(t -> new SanitizedSimilarTicket(
                t.getId(),
                t.getReference(),
                t.getTitle(),
                t.getCategory() != null ? t.getCategory().getCode() : "OTHER",
                t.getPriority(),
                t.getStatus(),
                t.getResolutionReport()
            ))
            .toList();
    }

    @Transactional(readOnly = true)
    public List<TicketHistoryResponse> getTicketHistory(UUID ticketId) {
        if (!ticketRepository.existsById(ticketId)) {
            throw new ResourceNotFoundException("Ticket not found");
        }
        return historyRepository.findByTicketIdOrderByCreatedAtDesc(ticketId).stream()
            .map(h -> new TicketHistoryResponse(
                h.getId(),
                h.getTicket().getId(),
                h.getActorId(),
                h.getAction(),
                h.getOldStatus(),
                h.getNewStatus(),
                h.getDetails(),
                h.getCreatedAt()
            ))
            .toList();
    }

    private boolean isTechnicianEligible(User tech) {
        if (tech == null || tech.getRole() != Role.TECHNICIAN || !tech.isAvailable()) {
            return false;
        }
        long activeCount = ticketRepository.countByTechnicianIdAndStatusIn(
            tech.getId(),
            UserService.ACTIVE_WORKLOAD_STATUSES
        );
        return activeCount < tech.getMaxConcurrentTickets();
    }

    private void enqueueAssignedOutbox(Ticket ticket) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("ticketId", ticket.getId().toString());
            body.put("reference", ticket.getReference());
            body.put("title", ticket.getTitle());
            body.put("status", ticket.getStatus().name());
            body.put("priority", ticket.getPriority().name());
            body.put("categoryCode", ticket.getCategory() != null ? ticket.getCategory().getCode() : "OTHER");
            body.put("creatorId", ticket.getCreator().getId().toString());
            body.put("creatorEmail", ticket.getCreator().getEmail());
            body.put("technicianId", ticket.getTechnician().getId().toString());
            body.put("technicianEmail", ticket.getTechnician().getEmail());
            outboxRepository.save(new OutboxEvent(
                "TICKET",
                ticket.getId().toString(),
                "TicketAssigned",
                "ticket.assigned",
                objectMapper.writeValueAsString(body)
            ));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize outbox payload", ex);
        }
    }
}
