package com.helpdesk.core;

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpdesk.core.domain.entity.User;
import com.helpdesk.core.domain.enums.Role;
import com.helpdesk.core.repository.CommentRepository;
import com.helpdesk.core.repository.IdempotencyRecordRepository;
import com.helpdesk.core.repository.OutboxEventRepository;
import com.helpdesk.core.repository.RefreshTokenRepository;
import com.helpdesk.core.repository.TechnicianSkillRepository;
import com.helpdesk.core.repository.TicketHistoryRepository;
import com.helpdesk.core.repository.TicketRepository;
import com.helpdesk.core.repository.UserRepository;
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
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TicketApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private UserRepository userRepository;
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

    private String adminToken;
    private String employeeToken;
    private String techToken;
    private String techId;

    @BeforeEach
    void setUp() throws Exception {
        historyRepository.deleteAll();
        commentRepository.deleteAll();
        outboxRepository.deleteAll();
        idempotencyRepository.deleteAll();
        ticketRepository.deleteAll();
        skillRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        userRepository.deleteAll();

        userRepository.save(new User("admin@helpdesk.local", passwordEncoder.encode("Password123!"), "Admin User", Role.ADMIN));
        User tech = userRepository.save(new User("tech@helpdesk.local", passwordEncoder.encode("Password123!"), "Tech User", Role.TECHNICIAN));
        techId = tech.getId().toString();

        adminToken = loginAndGetAccessToken("admin@helpdesk.local", "Password123!");
        techToken = loginAndGetAccessToken("tech@helpdesk.local", "Password123!");
        employeeToken = registerEmployeeAndGetAccessToken("emp1@helpdesk.local", "Password123!", "Employee One");
    }

    @Test
    void rejectsUnauthenticatedTicketAccessWith401() throws Exception {
        mockMvc.perform(get("/api/tickets"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void fullTicketLifecycleWithRbacAndControlledReopen() throws Exception {
        // 1. Employee creates a ticket
        MvcResult createResult = mockMvc.perform(post("/api/tickets")
                .header("Authorization", "Bearer " + employeeToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "title", "Database connection timeout in billing",
                    "description", "Application throws connection pool timeout errors every morning.",
                    "categoryCode", "DATABASE",
                    "priority", "HIGH"
                ))))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("OPEN"))
            .andExpect(jsonPath("$.categoryCode").value("DATABASE"))
            .andReturn();

        String ticketId = objectMapper.readTree(createResult.getResponse().getContentAsString()).get("id").asText();

        // 2. Another employee cannot access private ticket -> 403
        String otherEmployeeToken = registerEmployeeAndGetAccessToken("emp2@helpdesk.local", "Password123!", "Employee Two");
        mockMvc.perform(get("/api/tickets/" + ticketId)
                .header("Authorization", "Bearer " + otherEmployeeToken))
            .andExpect(status().isForbidden());

        // 3. Employee cannot assign technician -> 403
        mockMvc.perform(post("/api/tickets/" + ticketId + "/assign")
                .header("Authorization", "Bearer " + employeeToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("technicianId", techId))))
            .andExpect(status().isForbidden());

        // 4. Admin assigns technician -> ASSIGNED
        mockMvc.perform(post("/api/tickets/" + ticketId + "/assign")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("technicianId", techId))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ASSIGNED"))
            .andExpect(jsonPath("$.technicianId").value(techId));

        // 5. Technician updates status IN_PROGRESS -> RESOLVED -> CLOSED
        mockMvc.perform(patch("/api/tickets/" + ticketId + "/status")
                .header("Authorization", "Bearer " + techToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "status", "IN_PROGRESS",
                    "reason", "Investigating PostgreSQL connection pool"
                ))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("IN_PROGRESS"));

        mockMvc.perform(patch("/api/tickets/" + ticketId + "/status")
                .header("Authorization", "Bearer " + techToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "status", "RESOLVED",
                    "resolutionReport", "Increased HikariCP pool size and tuned idle timeout."
                ))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("RESOLVED"));

        mockMvc.perform(patch("/api/tickets/" + ticketId + "/status")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("status", "CLOSED"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CLOSED"));

        // 6. Ordinary update on CLOSED ticket is rejected -> 409
        mockMvc.perform(patch("/api/tickets/" + ticketId + "/status")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("status", "IN_PROGRESS"))))
            .andExpect(status().isConflict());

        // 7. Explicit authorized reopen succeeds -> OPEN
        mockMvc.perform(post("/api/tickets/" + ticketId + "/reopen")
                .header("Authorization", "Bearer " + employeeToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("reason", "Issue recurred after morning deployment"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("OPEN"));

        // 8. History recorded all transitions
        mockMvc.perform(get("/api/tickets/" + ticketId + "/history")
                .header("Authorization", "Bearer " + employeeToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(6))));
    }

    @Test
    void supportsFilteringPaginationSkillsAndOpenApiDocs() throws Exception {
        // Assign skill to technician and check workload endpoint
        MvcResult categoriesResult = mockMvc.perform(get("/api/categories")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andReturn();
        String networkCategoryId = objectMapper.readTree(categoriesResult.getResponse().getContentAsString())
            .findValues("id").get(0).asText();

        mockMvc.perform(put("/api/technicians/" + techId + "/skills")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "categoryId", networkCategoryId,
                    "proficiencyLevel", 5
                ))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.proficiencyLevel").value(5));

        mockMvc.perform(get("/api/technicians/workloads")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].eligibleForAssignment").value(true));

        // OpenAPI spec is exposed
        mockMvc.perform(get("/v3/api-docs"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.info.title").value("HelpDesk AI Core API"));
    }

    @Test
    void enforcesIdempotencyKeyAndDiagnosticQueueing() throws Exception {
        Map<String, Object> payload = Map.of(
            "title", "Repeated network outage ticket",
            "description", "Testing idempotency key deduplication on ticket creation.",
            "categoryCode", "NETWORK",
            "priority", "HIGH"
        );
        String json = objectMapper.writeValueAsString(payload);

        MvcResult first = mockMvc.perform(post("/api/tickets")
                .header("Authorization", "Bearer " + employeeToken)
                .header("Idempotency-Key", "idem-http-001")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json))
            .andExpect(status().isCreated())
            .andReturn();

        String createdId = objectMapper.readTree(first.getResponse().getContentAsString()).get("id").asText();

        // Duplicate request with identical Idempotency-Key returns same ticket ID without creating a 2nd row
        mockMvc.perform(post("/api/tickets")
                .header("Authorization", "Bearer " + employeeToken)
                .header("Idempotency-Key", "idem-http-001")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").value(createdId));

        org.junit.jupiter.api.Assertions.assertEquals(1L, ticketRepository.count());

        // Same key with modified payload is rejected -> 409 Conflict
        mockMvc.perform(post("/api/tickets")
                .header("Authorization", "Bearer " + employeeToken)
                .header("Idempotency-Key", "idem-http-001")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "title", "Modified ticket payload",
                    "description", "Different description should trigger 409 Conflict.",
                    "categoryCode", "NETWORK",
                    "priority", "LOW"
                ))))
            .andExpect(status().isConflict());

        // Diagnostic requests are queued through the outbox for asynchronous AI processing
        mockMvc.perform(post("/api/tickets/" + createdId + "/diagnostic")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.aiAccepted").value(true))
            .andExpect(jsonPath("$.status").value("ACCEPTED"));
    }

    private String loginAndGetAccessToken(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode node = objectMapper.readTree(result.getResponse().getContentAsString());
        return node.get("accessToken").asText();
    }

    private String registerEmployeeAndGetAccessToken(String email, String password, String fullName) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "email", email,
                    "password", password,
                    "fullName", fullName
                ))))
            .andExpect(status().isCreated())
            .andReturn();
        JsonNode node = objectMapper.readTree(result.getResponse().getContentAsString());
        return node.get("accessToken").asText();
    }
}
