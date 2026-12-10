package com.helpdesk.core.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpdesk.core.domain.entity.IdempotencyRecord;
import com.helpdesk.core.exception.ConflictException;
import com.helpdesk.core.repository.IdempotencyRecordRepository;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

@ExtendWith(MockitoExtension.class)
class IdempotencyServiceTest {

    @Mock
    private IdempotencyRecordRepository repository;

    private IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        idempotencyService = new IdempotencyService(repository, objectMapper);
    }

    @Test
    void returnsCachedResponseForDuplicateKeyWithSamePayload() throws Exception {
        Map<String, String> payload = Map.of("title", "VPN down");
        IdempotencyRecord existing = new IdempotencyRecord();
        existing.setIdempotencyKey("POST:/api/tickets::key-1");
        existing.setEndpoint("POST:/api/tickets");
        existing.setResponseStatus(201);
        existing.setResponseBody("{\"id\":\"123\"}");
        existing.setExpiresAt(Instant.now().plusSeconds(3600));

        // Compute exact hash by running once on empty repo first
        when(repository.findByIdempotencyKey("POST:/api/tickets::key-1")).thenReturn(Optional.empty());
        when(repository.saveAndFlush(any(IdempotencyRecord.class))).thenAnswer(inv -> inv.getArgument(0));
        when(repository.save(any(IdempotencyRecord.class))).thenAnswer(inv -> {
            IdempotencyRecord saved = inv.getArgument(0);
            existing.setRequestHash(saved.getRequestHash());
            return saved;
        });

        AtomicInteger executions = new AtomicInteger(0);
        ResponseEntity<Map> first = idempotencyService.execute(
            "key-1",
            "POST:/api/tickets",
            payload,
            Map.class,
            HttpStatus.CREATED,
            () -> {
                executions.incrementAndGet();
                return Map.of("id", "123");
            }
        );
        assertEquals(HttpStatus.CREATED, first.getStatusCode());
        assertEquals(1, executions.get());

        // Second invocation hits stored record and skips supplier
        when(repository.findByIdempotencyKey("POST:/api/tickets::key-1")).thenReturn(Optional.of(existing));
        ResponseEntity<Map> second = idempotencyService.execute(
            "key-1",
            "POST:/api/tickets",
            payload,
            Map.class,
            HttpStatus.CREATED,
            () -> {
                executions.incrementAndGet();
                return Map.of("id", "999");
            }
        );
        assertEquals(HttpStatus.CREATED, second.getStatusCode());
        assertEquals("123", second.getBody().get("id"));
        assertEquals(1, executions.get());
        verify(repository, times(1)).saveAndFlush(any());
    }

    @Test
    void rejectsReuseOfKeyWithDifferentPayload() {
        IdempotencyRecord existing = new IdempotencyRecord();
        existing.setIdempotencyKey("POST:/api/tickets::key-2");
        existing.setRequestHash("different-sha256-hash");
        existing.setResponseStatus(201);
        existing.setExpiresAt(Instant.now().plusSeconds(3600));

        when(repository.findByIdempotencyKey("POST:/api/tickets::key-2")).thenReturn(Optional.of(existing));

        assertThrows(
            ConflictException.class,
            () -> idempotencyService.execute(
                "key-2",
                "POST:/api/tickets",
                Map.of("title", "Modified payload"),
                Map.class,
                HttpStatus.CREATED,
                () -> Map.of()
            )
        );
    }

    @Test
    void rejectsConcurrentInProgressRequest() {
        when(repository.findByIdempotencyKey("POST:/api/tickets::key-3")).thenReturn(Optional.empty());
        when(repository.saveAndFlush(any(IdempotencyRecord.class))).thenAnswer(inv -> {
            IdempotencyRecord rec = inv.getArgument(0);
            when(repository.findByIdempotencyKey("POST:/api/tickets::key-3")).thenReturn(Optional.of(rec));
            return rec;
        });

        // Simulate concurrent record with responseStatus == null
        IdempotencyRecord inProgress = new IdempotencyRecord();
        inProgress.setIdempotencyKey("POST:/api/tickets::key-4");
        inProgress.setExpiresAt(Instant.now().plusSeconds(3600));
        inProgress.setResponseStatus(null);
        // First capture hash by matching empty string or testing direct mismatch vs null
        assertThrows(ConflictException.class, () -> {
            idempotencyService.execute(
                "key-3",
                "POST:/api/tickets",
                Map.of("title", "First"),
                Map.class,
                HttpStatus.CREATED,
                () -> {
                    // Concurrent duplicate arrives before supplier returns
                    idempotencyService.execute(
                        "key-3",
                        "POST:/api/tickets",
                        Map.of("title", "First"),
                        Map.class,
                        HttpStatus.CREATED,
                        () -> Map.of()
                    );
                    return Map.of();
                }
            );
        });
    }
}
