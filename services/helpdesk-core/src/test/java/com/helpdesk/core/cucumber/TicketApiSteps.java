package com.helpdesk.core.cucumber;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpdesk.core.repository.CommentRepository;
import com.helpdesk.core.repository.OutboxEventRepository;
import com.helpdesk.core.repository.RefreshTokenRepository;
import com.helpdesk.core.repository.TechnicianSkillRepository;
import com.helpdesk.core.repository.TicketHistoryRepository;
import com.helpdesk.core.repository.TicketRepository;
import com.helpdesk.core.repository.UserRepository;
import io.cucumber.java.fr.Alors;
import io.cucumber.java.fr.Et;
import io.cucumber.java.fr.Quand;
import io.cucumber.java.fr.Soit;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

public class TicketApiSteps {

    @Autowired
    private TicketHistoryRepository historyRepository;
    @Autowired
    private CommentRepository commentRepository;
    @Autowired
    private OutboxEventRepository outboxRepository;
    @Autowired
    private TicketRepository ticketRepository;
    @Autowired
    private TechnicianSkillRepository skillRepository;
    @Autowired
    private RefreshTokenRepository refreshTokenRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private ObjectMapper objectMapper;

    @Value("${local.server.port}")
    private int port;

    private final HttpClient client = HttpClient.newHttpClient();
    private String accessToken;
    private HttpResponse<String> lastResponse;

    @Soit("une base de tickets réinitialisée")
    public void baseReinitialisee() {
        historyRepository.deleteAll();
        commentRepository.deleteAll();
        outboxRepository.deleteAll();
        ticketRepository.deleteAll();
        skillRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Et("un employé authentifié nommé {string} avec l'email {string}")
    public void employeAuthentifie(String fullName, String email) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
            "email", email,
            "password", "Password123!",
            "fullName", fullName
        ));
        HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl() + "/api/auth/register"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();
        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        assertEquals(201, resp.statusCode(), "Registration failed: " + resp.body());
        JsonNode json = objectMapper.readTree(resp.body());
        accessToken = json.get("accessToken").asText();
    }

    @Quand("l'employé soumet un ticket intitulé {string} de catégorie {string} et priorité {string}")
    public void employeSoumetTicket(String title, String categoryCode, String priority) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
            "title", title,
            "description", "Description détaillée de l'incident technique signalé par l'utilisateur.",
            "categoryCode", categoryCode,
            "priority", priority
        ));
        HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl() + "/api/tickets"))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer " + accessToken)
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();
        lastResponse = client.send(req, HttpResponse.BodyHandlers.ofString());
    }

    @Quand("un visiteur anonyme consulte la liste des tickets")
    public void visiteurAnonymeConsulteTickets() throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl() + "/api/tickets"))
            .GET()
            .build();
        lastResponse = client.send(req, HttpResponse.BodyHandlers.ofString());
    }

    @Alors("le ticket est créé avec succès et le statut {string}")
    public void ticketCreeAvecStatut(String expectedStatus) throws Exception {
        assertEquals(201, lastResponse.statusCode(), "Unexpected response: " + lastResponse.body());
        JsonNode json = objectMapper.readTree(lastResponse.body());
        assertEquals(expectedStatus, json.get("status").asText());
    }

    @Et("la liste des tickets de l'employé contient {int} ticket")
    public void listeContientTickets(int expectedCount) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl() + "/api/tickets"))
            .header("Authorization", "Bearer " + accessToken)
            .GET()
            .build();
        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, resp.statusCode());
        JsonNode json = objectMapper.readTree(resp.body());
        assertEquals(expectedCount, json.get("page").get("totalElements").asInt());
    }

    @Alors("l'accès est refusé pour défaut d'authentification")
    public void accesRefuse() {
        assertEquals(401, lastResponse.statusCode());
    }

    @Alors("la demande est rejetée pour données invalides")
    public void demandeRejetee() {
        assertEquals(400, lastResponse.statusCode());
    }

    private String baseUrl() {
        return "http://localhost:" + port;
    }
}
