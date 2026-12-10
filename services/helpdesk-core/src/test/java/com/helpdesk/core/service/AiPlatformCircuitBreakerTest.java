package com.helpdesk.core.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.helpdesk.core.service.AiPlatformClient.DiagnosticTriggerResult;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class AiPlatformCircuitBreakerTest {

    @Autowired
    private AiPlatformClient aiPlatformClient;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @Test
    void opensCircuitOnRepeatedFailuresAndRecoversGracefully() {
        CircuitBreaker cb = circuitBreakerRegistry.circuitBreaker("aiPlatform");
        cb.reset();
        assertEquals(CircuitBreaker.State.CLOSED, cb.getState());

        // Trigger 3 consecutive failures against closed port 19999 -> slidingWindow minimumNumberOfCalls=3
        for (int i = 0; i < 3; i++) {
            DiagnosticTriggerResult res = aiPlatformClient.triggerDiagnostic(UUID.randomUUID(), "corr-" + i);
            assertFalse(res.aiAccepted());
            assertEquals("DEGRADED_FALLBACK", res.status());
        }

        assertEquals(CircuitBreaker.State.OPEN, cb.getState());

        // While OPEN, calls short-circuit immediately to fallback
        DiagnosticTriggerResult openRes = aiPlatformClient.triggerDiagnostic(UUID.randomUUID(), "corr-open");
        assertFalse(openRes.aiAccepted());
        assertEquals("DEGRADED_FALLBACK", openRes.status());

        // Verify state machine can transition through HALF_OPEN back to CLOSED
        cb.transitionToHalfOpenState();
        assertEquals(CircuitBreaker.State.HALF_OPEN, cb.getState());
        cb.transitionToClosedState();
        assertEquals(CircuitBreaker.State.CLOSED, cb.getState());
    }
}
