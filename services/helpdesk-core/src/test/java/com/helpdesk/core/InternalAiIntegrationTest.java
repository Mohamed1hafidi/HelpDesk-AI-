package com.helpdesk.core;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpdesk.core.domain.entity.Ticket;
import com.helpdesk.core.domain.entity.User;
import com.helpdesk.core.domain.enums.Priority;
import com.helpdesk.core.domain.enums.Role;
import com.helpdesk.core.domain.enums.TicketStatus;
import com.helpdesk.core.repository.CategoryRepository;
import com.helpdesk.core.repository.CommentRepository;
import com.helpdesk.core.repository.IdempotencyRecordRepository;
import com.helpdesk.core.repository.OutboxEventRepository;
import com.helpdesk.core.repository.RefreshTokenRepository;
import com.helpdesk.core.repository.TechnicianSkillRepository;
import com.helpdesk.core.repository.TicketHistoryRepository;
import com.helpdesk.core.repository.TicketRepository;
import com.helpdesk.core.repository.UserRepository;
import com.helpdesk.core.security.InternalServiceAuthFilter;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class InternalAiIntegrationTest {

    private static final String INTERNAL_TOKEN = "test-internal-service-token";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private CategoryRepository categoryRepository;
    @Autowired
    private TicketRepository ticketRepository;
    @Autowired
    private CommentRepository commentRepository;
    @Autowired
    private TicketHistoryRepository historyRepository;
    @Autowired
    private OutboxEventRepository outboxRepository;
    @Autowired
    private IdempotencyRecordRepository idempotencyRepository;
    @Autowired
    private TechnicianSkillRepository skillRepository;
    @Autowired
    private RefreshTokenRepository refreshTokenRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private User technician;
    private Ticket ticket;

    @BeforeEach
    void setUp() {
        historyRepository.deleteAll();
        commentRepository.deleteAll();
        outboxRepository.deleteAll();
        idempotencyRepository.deleteAll();
        ticketRepository.deleteAll();
        skillRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        userRepository.deleteAll();

        User creator = userRepository.save(new User("emp@helpdesk.local", passwordEncoder.encode("Pass1234!"), "Emp", Role.EMPLOYEE));
        technician = userRepository.save(new User("tech@helpdesk.local", passwordEncoder.encode("Pass1234!"), "Tech", Role.TECHNICIAN));

        ticket = new Ticket();
        ticket.setReference("TKT-2026-AI001");
        ticket.setTitle("VPN tunnel keeps dropping");
        ticket.setDescription("Timeout errors when connecting to VPN gateway.");
        ticket.setCategory(categoryRepository.findByCodeIgnoreCase("OTHER").orElseThrow());
        ticket.setPriority(Priority.MEDIUM);
        ticket.setStatus(TicketStatus.AI_PENDING);
        ticket.setCreator(creator);
        ticket = ticketRepository.save(ticket);
    }

    @Test
    void rejectsInternalEndpointsWithoutValidServiceToken() throws Exception {
        mockMvc.perform(get("/internal/ai/technicians/eligible"))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/internal/ai/technicians/eligible")
                .header(InternalServiceAuthFilter.TOKEN_HEADER, "wrong-token"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void validatesAndAppliesTriageAndAssignmentWithValidToken() throws Exception {
        mockMvc.perform(post("/internal/ai/tickets/" + ticket.getId() + "/triage-assignment")
                .header(InternalServiceAuthFilter.TOKEN_HEADER, INTERNAL_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "categoryCode", "NETWORK",
                    "priority", "HIGH",
                    "confidence", 0.91,
                    "reason", "Network timeout symptoms",
                    "keywords", List.of("vpn", "timeout"),
                    "recommendedTechnicianId", technician.getId().toString(),
                    "executionId", "exec-001"
                ))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.resultingStatus").value("ASSIGNED"))
            .andExpect(jsonPath("$.categoryCode").value("NETWORK"))
            .andExpect(jsonPath("$.autoAssigned").value(true));
    }

    @Test
    void routesLowConfidenceToHumanReviewWithoutAutoAssigning() throws Exception {
        mockMvc.perform(post("/internal/ai/tickets/" + ticket.getId() + "/triage-assignment")
                .header(InternalServiceAuthFilter.TOKEN_HEADER, INTERNAL_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "categoryCode", "NETWORK",
                    "priority", "LOW",
                    "confidence", 0.42,
                    "reason", "Ambiguous description",
                    "recommendedTechnicianId", technician.getId().toString(),
                    "executionId", "exec-002"
                ))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.autoAssigned").value(false))
            .andExpect(jsonPath("$.humanReviewRequired").value(true))
            .andExpect(jsonPath("$.resultingStatus").value("AI_PENDING"));
    }
}
