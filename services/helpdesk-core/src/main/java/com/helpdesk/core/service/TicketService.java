package com.helpdesk.core.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpdesk.core.domain.entity.Category;
import com.helpdesk.core.domain.entity.Comment;
import com.helpdesk.core.domain.entity.OutboxEvent;
import com.helpdesk.core.domain.entity.Ticket;
import com.helpdesk.core.domain.entity.TicketHistory;
import com.helpdesk.core.domain.entity.User;
import com.helpdesk.core.domain.enums.Priority;
import com.helpdesk.core.domain.enums.Role;
import com.helpdesk.core.domain.enums.TicketAction;
import com.helpdesk.core.domain.enums.TicketStatus;
import com.helpdesk.core.domain.service.TicketStateMachine;
import com.helpdesk.core.dto.TicketDtos.AddCommentRequest;
import com.helpdesk.core.dto.TicketDtos.CommentResponse;
import com.helpdesk.core.dto.TicketDtos.CreateTicketRequest;
import com.helpdesk.core.dto.TicketDtos.ReopenTicketRequest;
import com.helpdesk.core.dto.TicketDtos.TicketHistoryResponse;
import com.helpdesk.core.dto.TicketDtos.TicketResponse;
import com.helpdesk.core.dto.TicketDtos.UpdateStatusRequest;
import com.helpdesk.core.dto.TicketDtos.UpdateTicketRequest;
import com.helpdesk.core.exception.BadRequestException;
import com.helpdesk.core.exception.ConflictException;
import com.helpdesk.core.exception.ForbiddenOperationException;
import com.helpdesk.core.exception.InvalidTicketTransitionException;
import com.helpdesk.core.exception.ResourceNotFoundException;
import com.helpdesk.core.repository.CategoryRepository;
import com.helpdesk.core.repository.CommentRepository;
import com.helpdesk.core.repository.OutboxEventRepository;
import com.helpdesk.core.repository.TicketHistoryRepository;
import com.helpdesk.core.repository.TicketRepository;
import com.helpdesk.core.repository.UserRepository;
import com.helpdesk.core.security.UserPrincipal;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.time.Year;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TicketService {

    private final TicketRepository ticketRepository;
    private final CategoryRepository categoryRepository;
    private final UserRepository userRepository;
    private final CommentRepository commentRepository;
    private final TicketHistoryRepository historyRepository;
    private final OutboxEventRepository outboxRepository;
    private final TicketStateMachine stateMachine;
    private final ObjectMapper objectMapper;

    public TicketService(
        TicketRepository ticketRepository,
        CategoryRepository categoryRepository,
        UserRepository userRepository,
        CommentRepository commentRepository,
        TicketHistoryRepository historyRepository,
        OutboxEventRepository outboxRepository,
        TicketStateMachine stateMachine,
        ObjectMapper objectMapper
    ) {
        this.ticketRepository = ticketRepository;
        this.categoryRepository = categoryRepository;
        this.userRepository = userRepository;
        this.commentRepository = commentRepository;
        this.historyRepository = historyRepository;
        this.outboxRepository = outboxRepository;
        this.stateMachine = stateMachine;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public TicketResponse createTicket(CreateTicketRequest request, UserPrincipal principal) {
        User creator = findUserOrThrow(principal.getId());
        Category category = resolveCategory(request.categoryCode());

        Ticket ticket = new Ticket();
        ticket.setReference(generateReference());
        ticket.setTitle(request.title().trim());
        ticket.setDescription(request.description().trim());
        ticket.setCategory(category);
        ticket.setPriority(request.priority() != null ? request.priority() : Priority.MEDIUM);
        ticket.setStatus(TicketStatus.OPEN);
        ticket.setCreator(creator);
        ticket.setAttachmentsMetadata(request.attachmentsMetadata());

        ticket = ticketRepository.save(ticket);
        recordHistory(ticket, creator.getId(), TicketAction.CREATED, null, TicketStatus.OPEN, "Ticket created");
        enqueueOutboxEvent(ticket, "TicketCreated", "ticket.created");

        return toResponse(ticket);
    }

    @Transactional(readOnly = true)
    public TicketResponse getTicket(UUID ticketId, UserPrincipal principal) {
        Ticket ticket = findTicketOrThrow(ticketId);
        enforceReadAccess(ticket, principal);
        return toResponse(ticket);
    }

    @Transactional(readOnly = true)
    public Page<TicketResponse> searchTickets(
        TicketStatus status,
        Priority priority,
        String categoryCode,
        UUID technicianId,
        String keyword,
        Pageable pageable,
        UserPrincipal principal
    ) {
        Specification<Ticket> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            // Enforce role-based data scoping so private tickets are never exposed.
            if (principal.getRole() == Role.EMPLOYEE) {
                predicates.add(cb.equal(root.get("creator").get("id"), principal.getId()));
            } else if (principal.getRole() == Role.TECHNICIAN) {
                predicates.add(cb.equal(root.get("technician").get("id"), principal.getId()));
            } else if (technicianId != null) {
                predicates.add(cb.equal(root.get("technician").get("id"), technicianId));
            }

            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (priority != null) {
                predicates.add(cb.equal(root.get("priority"), priority));
            }
            if (categoryCode != null && !categoryCode.isBlank()) {
                predicates.add(cb.equal(cb.upper(root.get("category").get("code")), categoryCode.trim().toUpperCase()));
            }
            if (keyword != null && !keyword.isBlank()) {
                String pattern = "%" + keyword.trim().toLowerCase() + "%";
                predicates.add(cb.or(
                    cb.like(cb.lower(root.get("title")), pattern),
                    cb.like(cb.lower(root.get("description")), pattern),
                    cb.like(cb.lower(root.get("reference")), pattern)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        return ticketRepository.findAll(spec, pageable).map(this::toResponse);
    }

    @Transactional
    public TicketResponse updateTicketDetails(UUID ticketId, UpdateTicketRequest request, UserPrincipal principal) {
        Ticket ticket = findTicketOrThrow(ticketId);
        if (principal.getRole() != Role.ADMIN && !ticket.getCreator().getId().equals(principal.getId())) {
            throw new ForbiddenOperationException("Only the ticket creator or an ADMIN can edit ticket details");
        }
        if (ticket.getStatus() == TicketStatus.CLOSED) {
            throw new InvalidTicketTransitionException("Closed tickets cannot be modified; reopen the ticket first");
        }
        if (request.title() != null && !request.title().isBlank()) {
            ticket.setTitle(request.title().trim());
        }
        if (request.description() != null && !request.description().isBlank()) {
            ticket.setDescription(request.description().trim());
        }
        if (request.categoryCode() != null && !request.categoryCode().isBlank()) {
            ticket.setCategory(resolveCategory(request.categoryCode()));
        }
        if (request.priority() != null) {
            ticket.setPriority(request.priority());
        }

        ticket = ticketRepository.save(ticket);
        recordHistory(ticket, principal.getId(), TicketAction.UPDATED, ticket.getStatus(), ticket.getStatus(), "Ticket metadata updated");
        return toResponse(ticket);
    }

    @Transactional
    public TicketResponse assignTechnician(UUID ticketId, UUID technicianId, UserPrincipal principal) {
        Ticket ticket = findTicketOrThrow(ticketId);
        if (principal.getRole() == Role.EMPLOYEE) {
            throw new ForbiddenOperationException("Employees cannot assign technicians");
        }
        if (principal.getRole() == Role.TECHNICIAN && !principal.getId().equals(technicianId)) {
            throw new ForbiddenOperationException("Technicians can only self-accept assignments");
        }
        if (ticket.getStatus() == TicketStatus.CLOSED || ticket.getStatus() == TicketStatus.RESOLVED) {
            throw new InvalidTicketTransitionException("Cannot assign a resolved or closed ticket");
        }

        User technician = findUserOrThrow(technicianId);
        if (technician.getRole() != Role.TECHNICIAN) {
            throw new BadRequestException("Target user is not a TECHNICIAN");
        }
        if (!technician.isAvailable()) {
            throw new ConflictException("Technician is currently unavailable");
        }
        long activeCount = ticketRepository.countByTechnicianIdAndStatusIn(
            technician.getId(),
            UserService.ACTIVE_WORKLOAD_STATUSES
        );
        boolean alreadyAssignedToSame = ticket.getTechnician() != null
            && ticket.getTechnician().getId().equals(technician.getId());
        if (!alreadyAssignedToSame && activeCount >= technician.getMaxConcurrentTickets()) {
            throw new ConflictException("Technician has reached maximum concurrent workload");
        }

        TicketStatus oldStatus = ticket.getStatus();
        if (oldStatus != TicketStatus.ASSIGNED) {
            if (!stateMachine.canTransition(oldStatus, TicketStatus.ASSIGNED)) {
                throw new InvalidTicketTransitionException(
                    "Cannot transition ticket from " + oldStatus + " to ASSIGNED"
                );
            }
            ticket.setStatus(TicketStatus.ASSIGNED);
        }
        ticket.setTechnician(technician);
        ticket = ticketRepository.save(ticket);

        recordHistory(
            ticket,
            principal.getId(),
            TicketAction.ASSIGNED,
            oldStatus,
            ticket.getStatus(),
            "Assigned to technician " + technician.getEmail()
        );
        enqueueOutboxEvent(ticket, "TicketAssigned", "ticket.assigned");
        return toResponse(ticket);
    }

    @Transactional
    public TicketResponse updateStatus(UUID ticketId, UpdateStatusRequest request, UserPrincipal principal) {
        Ticket ticket = findTicketOrThrow(ticketId);
        enforceStatusUpdateAccess(ticket, principal);

        TicketStatus oldStatus = ticket.getStatus();
        TicketStatus newStatus = request.status();

        if (!stateMachine.canTransition(oldStatus, newStatus)) {
            throw new InvalidTicketTransitionException(
                "Invalid status transition from " + oldStatus + " to " + newStatus
            );
        }

        if (newStatus == TicketStatus.RESOLVED) {
            String report = request.resolutionReport();
            if ((report == null || report.isBlank())
                && (ticket.getResolutionReport() == null || ticket.getResolutionReport().isBlank())) {
                throw new BadRequestException("A resolution report is required when resolving a ticket");
            }
            if (report != null && !report.isBlank()) {
                ticket.setResolutionReport(report.trim());
            }
            ticket.setResolvedAt(Instant.now());
        } else if (newStatus == TicketStatus.CLOSED) {
            ticket.setClosedAt(Instant.now());
        }

        ticket.setStatus(newStatus);
        ticket = ticketRepository.save(ticket);

        TicketAction action = switch (newStatus) {
            case RESOLVED -> TicketAction.RESOLVED;
            case CLOSED -> TicketAction.CLOSED;
            default -> TicketAction.STATUS_CHANGED;
        };
        recordHistory(ticket, principal.getId(), action, oldStatus, newStatus, request.reason());
        if (newStatus == TicketStatus.RESOLVED) {
            enqueueOutboxEvent(ticket, "TicketResolved", "ticket.resolved");
        }
        return toResponse(ticket);
    }

    @Transactional
    public TicketResponse reopenTicket(UUID ticketId, ReopenTicketRequest request, UserPrincipal principal) {
        Ticket ticket = findTicketOrThrow(ticketId);
        boolean isCreator = ticket.getCreator().getId().equals(principal.getId());
        if (principal.getRole() != Role.ADMIN && !isCreator) {
            throw new ForbiddenOperationException("Only an ADMIN or the ticket creator can reopen a closed ticket");
        }
        if (!stateMachine.canReopen(ticket.getStatus())) {
            throw new InvalidTicketTransitionException("Only CLOSED tickets can be explicitly reopened");
        }

        TicketStatus oldStatus = ticket.getStatus();
        ticket.setStatus(TicketStatus.OPEN);
        ticket.setClosedAt(null);
        ticket = ticketRepository.save(ticket);

        recordHistory(
            ticket,
            principal.getId(),
            TicketAction.REOPENED,
            oldStatus,
            TicketStatus.OPEN,
            "Reopened: " + request.reason().trim()
        );
        return toResponse(ticket);
    }

    @Transactional
    public CommentResponse addComment(UUID ticketId, AddCommentRequest request, UserPrincipal principal) {
        Ticket ticket = findTicketOrThrow(ticketId);
        enforceReadAccess(ticket, principal);
        if (ticket.getStatus() == TicketStatus.CLOSED) {
            throw new InvalidTicketTransitionException("Cannot comment on a CLOSED ticket");
        }
        if (request.resolutionReport() && principal.getRole() == Role.EMPLOYEE) {
            throw new ForbiddenOperationException("Employees cannot mark comments as resolution reports");
        }

        User author = findUserOrThrow(principal.getId());
        Comment comment = commentRepository.save(
            new Comment(ticket, author, request.content().trim(), request.resolutionReport())
        );
        if (request.resolutionReport()) {
            ticket.setResolutionReport(request.content().trim());
            ticketRepository.save(ticket);
        }
        recordHistory(
            ticket,
            author.getId(),
            TicketAction.COMMENT_ADDED,
            ticket.getStatus(),
            ticket.getStatus(),
            request.resolutionReport() ? "Resolution report comment added" : "Comment added"
        );
        return toCommentResponse(comment);
    }

    @Transactional(readOnly = true)
    public List<CommentResponse> listComments(UUID ticketId, UserPrincipal principal) {
        Ticket ticket = findTicketOrThrow(ticketId);
        enforceReadAccess(ticket, principal);
        return commentRepository.findByTicketIdOrderByCreatedAtAsc(ticketId).stream()
            .map(this::toCommentResponse)
            .toList();
    }

    @Transactional(readOnly = true)
    public List<TicketHistoryResponse> getHistory(UUID ticketId, UserPrincipal principal) {
        Ticket ticket = findTicketOrThrow(ticketId);
        enforceReadAccess(ticket, principal);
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

    @Transactional
    public void recordDiagnosticRequest(UUID ticketId, UserPrincipal principal) {
        Ticket ticket = findTicketOrThrow(ticketId);
        enforceStatusUpdateAccess(ticket, principal);
        enqueueOutboxEvent(ticket, "DiagnosticRequested", "ai.diagnostic.requested");
    }

    private void enforceReadAccess(Ticket ticket, UserPrincipal principal) {
        if (principal.getRole() == Role.ADMIN) {
            return;
        }
        if (principal.getRole() == Role.EMPLOYEE && ticket.getCreator().getId().equals(principal.getId())) {
            return;
        }
        if (principal.getRole() == Role.TECHNICIAN
            && ticket.getTechnician() != null
            && ticket.getTechnician().getId().equals(principal.getId())) {
            return;
        }
        throw new ForbiddenOperationException("You do not have access to this ticket");
    }

    private void enforceStatusUpdateAccess(Ticket ticket, UserPrincipal principal) {
        if (principal.getRole() == Role.ADMIN) {
            return;
        }
        if (principal.getRole() == Role.TECHNICIAN
            && ticket.getTechnician() != null
            && ticket.getTechnician().getId().equals(principal.getId())) {
            return;
        }
        throw new ForbiddenOperationException("Only an ADMIN or the assigned TECHNICIAN can update ticket status");
    }

    private Category resolveCategory(String categoryCode) {
        String code = (categoryCode == null || categoryCode.isBlank()) ? "OTHER" : categoryCode.trim().toUpperCase();
        Category category = categoryRepository.findByCodeIgnoreCase(code)
            .orElseThrow(() -> new BadRequestException("Unknown category code: " + code));
        if (!category.isActive()) {
            throw new BadRequestException("Category is inactive: " + code);
        }
        return category;
    }

    private Ticket findTicketOrThrow(UUID ticketId) {
        return ticketRepository.findById(ticketId)
            .orElseThrow(() -> new ResourceNotFoundException("Ticket not found"));
    }

    private User findUserOrThrow(UUID userId) {
        return userRepository.findById(userId)
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    private String generateReference() {
        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        return "TKT-" + Year.now().getValue() + "-" + suffix;
    }

    private void recordHistory(
        Ticket ticket,
        UUID actorId,
        TicketAction action,
        TicketStatus oldStatus,
        TicketStatus newStatus,
        String details
    ) {
        historyRepository.save(new TicketHistory(ticket, actorId, action, oldStatus, newStatus, details));
    }

    private void enqueueOutboxEvent(Ticket ticket, String eventType, String routingKey) {
        try {
            Map<String, Object> eventBody = new java.util.LinkedHashMap<>();
            eventBody.put("ticketId", ticket.getId().toString());
            eventBody.put("reference", ticket.getReference());
            eventBody.put("title", ticket.getTitle());
            eventBody.put("description", ticket.getDescription());
            eventBody.put("status", ticket.getStatus().name());
            eventBody.put("priority", ticket.getPriority().name());
            eventBody.put("categoryCode", ticket.getCategory() != null ? ticket.getCategory().getCode() : "OTHER");
            eventBody.put("creatorId", ticket.getCreator().getId().toString());
            eventBody.put("creatorEmail", ticket.getCreator().getEmail());
            eventBody.put("technicianId", ticket.getTechnician() != null ? ticket.getTechnician().getId().toString() : "");
            eventBody.put("technicianEmail", ticket.getTechnician() != null ? ticket.getTechnician().getEmail() : "");
            String payload = objectMapper.writeValueAsString(eventBody);
            outboxRepository.save(new OutboxEvent("TICKET", ticket.getId().toString(), eventType, routingKey, payload));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize outbox payload", ex);
        }
    }

    private TicketResponse toResponse(Ticket ticket) {
        return new TicketResponse(
            ticket.getId(),
            ticket.getReference(),
            ticket.getTitle(),
            ticket.getDescription(),
            ticket.getCategory() != null ? ticket.getCategory().getCode() : null,
            ticket.getCategory() != null ? ticket.getCategory().getName() : null,
            ticket.getPriority(),
            ticket.getStatus(),
            ticket.getCreator().getId(),
            ticket.getCreator().getFullName(),
            ticket.getTechnician() != null ? ticket.getTechnician().getId() : null,
            ticket.getTechnician() != null ? ticket.getTechnician().getFullName() : null,
            ticket.getAttachmentsMetadata(),
            ticket.getResolutionReport(),
            ticket.getResolvedAt(),
            ticket.getClosedAt(),
            ticket.getCreatedAt(),
            ticket.getUpdatedAt()
        );
    }

    private CommentResponse toCommentResponse(Comment comment) {
        return new CommentResponse(
            comment.getId(),
            comment.getTicket().getId(),
            comment.getAuthor().getId(),
            comment.getAuthor().getFullName(),
            comment.getAuthor().getRole().name(),
            comment.getContent(),
            comment.isResolutionReport(),
            comment.getCreatedAt()
        );
    }
}
