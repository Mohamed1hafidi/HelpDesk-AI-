package com.helpdesk.core.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpdesk.core.domain.entity.Category;
import com.helpdesk.core.domain.entity.OutboxEvent;
import com.helpdesk.core.domain.entity.Ticket;
import com.helpdesk.core.domain.entity.TicketHistory;
import com.helpdesk.core.domain.entity.User;
import com.helpdesk.core.domain.enums.Priority;
import com.helpdesk.core.domain.enums.Role;
import com.helpdesk.core.domain.enums.TicketStatus;
import com.helpdesk.core.domain.service.TicketStateMachine;
import com.helpdesk.core.dto.TicketDtos.CreateTicketRequest;
import com.helpdesk.core.dto.TicketDtos.TicketResponse;
import com.helpdesk.core.dto.TicketDtos.UpdateStatusRequest;
import com.helpdesk.core.exception.BadRequestException;
import com.helpdesk.core.exception.ConflictException;
import com.helpdesk.core.exception.ForbiddenOperationException;
import com.helpdesk.core.exception.InvalidTicketTransitionException;
import com.helpdesk.core.repository.CategoryRepository;
import com.helpdesk.core.repository.CommentRepository;
import com.helpdesk.core.repository.OutboxEventRepository;
import com.helpdesk.core.repository.TicketHistoryRepository;
import com.helpdesk.core.repository.TicketRepository;
import com.helpdesk.core.repository.UserRepository;
import com.helpdesk.core.security.UserPrincipal;
import java.lang.reflect.Field;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TicketServiceTest {

    @Mock
    private TicketRepository ticketRepository;
    @Mock
    private CategoryRepository categoryRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private CommentRepository commentRepository;
    @Mock
    private TicketHistoryRepository historyRepository;
    @Mock
    private OutboxEventRepository outboxRepository;

    private TicketService ticketService;

    @BeforeEach
    void setUp() {
        ticketService = new TicketService(
            ticketRepository,
            categoryRepository,
            userRepository,
            commentRepository,
            historyRepository,
            outboxRepository,
            new TicketStateMachine(),
            new ObjectMapper()
        );
    }

    @Test
    void createTicketPersistsTicketHistoryAndOutboxEvent() throws Exception {
        UUID employeeId = UUID.randomUUID();
        User employee = userWithId(employeeId, "emp@helpdesk.local", "Alice Employee", Role.EMPLOYEE);
        Category network = new Category("NETWORK", "Network", "VPN and Wi-Fi");

        when(userRepository.findById(employeeId)).thenReturn(Optional.of(employee));
        when(categoryRepository.findByCodeIgnoreCase("NETWORK")).thenReturn(Optional.of(network));
        when(ticketRepository.save(any(Ticket.class))).thenAnswer(inv -> {
            Ticket t = inv.getArgument(0);
            setField(t, "id", UUID.randomUUID());
            return t;
        });

        TicketResponse response = ticketService.createTicket(
            new CreateTicketRequest("VPN connection drops", "Cannot reach internal git server over VPN", "NETWORK", Priority.HIGH, null),
            new UserPrincipal(employee)
        );

        assertEquals(TicketStatus.OPEN, response.status());
        assertEquals(Priority.HIGH, response.priority());
        assertEquals("NETWORK", response.categoryCode());
        verify(historyRepository).save(any(TicketHistory.class));
        verify(outboxRepository).save(any(OutboxEvent.class));
    }

    @Test
    void employeeCannotReadAnotherEmployeesTicket() throws Exception {
        User owner = userWithId(UUID.randomUUID(), "owner@helpdesk.local", "Owner", Role.EMPLOYEE);
        User other = userWithId(UUID.randomUUID(), "other@helpdesk.local", "Other", Role.EMPLOYEE);
        Ticket ticket = new Ticket();
        setField(ticket, "id", UUID.randomUUID());
        ticket.setCreator(owner);
        ticket.setStatus(TicketStatus.OPEN);

        when(ticketRepository.findById(ticket.getId())).thenReturn(Optional.of(ticket));

        assertThrows(
            ForbiddenOperationException.class,
            () -> ticketService.getTicket(ticket.getId(), new UserPrincipal(other))
        );
    }

    @Test
    void assignTechnicianRejectsTechnicianAtMaxWorkload() throws Exception {
        User admin = userWithId(UUID.randomUUID(), "admin@helpdesk.local", "Admin", Role.ADMIN);
        User creator = userWithId(UUID.randomUUID(), "emp@helpdesk.local", "Emp", Role.EMPLOYEE);
        User tech = userWithId(UUID.randomUUID(), "tech@helpdesk.local", "Tech", Role.TECHNICIAN);
        tech.setAvailable(true);
        tech.setMaxConcurrentTickets(2);

        Ticket ticket = new Ticket();
        setField(ticket, "id", UUID.randomUUID());
        ticket.setCreator(creator);
        ticket.setStatus(TicketStatus.TRIAGED);

        when(ticketRepository.findById(ticket.getId())).thenReturn(Optional.of(ticket));
        when(userRepository.findById(tech.getId())).thenReturn(Optional.of(tech));
        when(ticketRepository.countByTechnicianIdAndStatusIn(tech.getId(), UserService.ACTIVE_WORKLOAD_STATUSES))
            .thenReturn(2L);

        assertThrows(
            ConflictException.class,
            () -> ticketService.assignTechnician(ticket.getId(), tech.getId(), new UserPrincipal(admin))
        );
    }

    @Test
    void resolvingTicketRequiresResolutionReport() throws Exception {
        User tech = userWithId(UUID.randomUUID(), "tech@helpdesk.local", "Tech", Role.TECHNICIAN);
        User creator = userWithId(UUID.randomUUID(), "emp@helpdesk.local", "Emp", Role.EMPLOYEE);
        Ticket ticket = new Ticket();
        setField(ticket, "id", UUID.randomUUID());
        ticket.setCreator(creator);
        ticket.setTechnician(tech);
        ticket.setStatus(TicketStatus.IN_PROGRESS);

        when(ticketRepository.findById(ticket.getId())).thenReturn(Optional.of(ticket));

        assertThrows(
            BadRequestException.class,
            () -> ticketService.updateStatus(
                ticket.getId(),
                new UpdateStatusRequest(TicketStatus.RESOLVED, "", "Missing report"),
                new UserPrincipal(tech)
            )
        );
    }

    @Test
    void closedTicketCannotTransitionViaOrdinaryStatusUpdate() throws Exception {
        User admin = userWithId(UUID.randomUUID(), "admin@helpdesk.local", "Admin", Role.ADMIN);
        User creator = userWithId(UUID.randomUUID(), "emp@helpdesk.local", "Emp", Role.EMPLOYEE);
        Ticket ticket = new Ticket();
        setField(ticket, "id", UUID.randomUUID());
        ticket.setCreator(creator);
        ticket.setStatus(TicketStatus.CLOSED);

        when(ticketRepository.findById(ticket.getId())).thenReturn(Optional.of(ticket));

        assertThrows(
            InvalidTicketTransitionException.class,
            () -> ticketService.updateStatus(
                ticket.getId(),
                new UpdateStatusRequest(TicketStatus.OPEN, null, "Attempt direct reopen"),
                new UserPrincipal(admin)
            )
        );
    }

    private User userWithId(UUID id, String email, String name, Role role) throws Exception {
        User user = new User(email, "hashed", name, role);
        setField(user, "id", id);
        return user;
    }

    private void setField(Object target, String fieldName, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(target, value);
    }
}
