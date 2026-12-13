package com.helpdesk.core.service;

import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/**
 * Resilient HTTP client to the Python AI Platform protected by Resilience4j
 * CircuitBreaker and Bulkhead. Never blocks core HelpDesk operations on AI outages.
 */
@Service
public class AiPlatformClient {

    private static final Logger log = LoggerFactory.getLogger(AiPlatformClient.class);

    private final RestClient restClient;

    public AiPlatformClient(
        @Value("${app.ai.base-url:http://localhost:8084}") String aiBaseUrl,
        @Value("${app.ai.connect-timeout-ms:2000}") int connectTimeoutMs,
        @Value("${app.ai.read-timeout-ms:5000}") int readTimeoutMs
    ) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        this.restClient = RestClient.builder()
            .baseUrl(aiBaseUrl)
            .requestFactory(factory)
            .build();
    }

    public record DiagnosticTriggerResult(boolean aiAccepted, String status, String message) {
    }

    @CircuitBreaker(name = "aiPlatform", fallbackMethod = "fallbackDiagnostic")
    @Bulkhead(name = "aiPlatform")
    public DiagnosticTriggerResult triggerDiagnostic(UUID ticketId, String correlationId) {
        Map<?, ?> response = restClient.post()
            .uri("/api/ai/diagnostics/trigger")
            .header("X-Correlation-ID", correlationId != null ? correlationId : "")
            .body(Map.of("ticketId", ticketId.toString()))
            .retrieve()
            .body(Map.class);

        String status = response != null && response.get("status") != null
            ? response.get("status").toString()
            : "ACCEPTED";
        return new DiagnosticTriggerResult(true, status, "Diagnostic request accepted by AI Platform");
    }

    public DiagnosticTriggerResult fallbackDiagnostic(UUID ticketId, String correlationId, Throwable ex) {
        log.warn("AI Platform unavailable for ticket {} ({}): {}", ticketId, correlationId, ex.getMessage());
        return new DiagnosticTriggerResult(
            false,
            "DEGRADED_FALLBACK",
            "AI Platform unavailable; ticket remains manageable manually"
        );
    }
}
