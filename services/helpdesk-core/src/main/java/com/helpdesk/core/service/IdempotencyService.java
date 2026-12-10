package com.helpdesk.core.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpdesk.core.domain.entity.IdempotencyRecord;
import com.helpdesk.core.exception.ConflictException;
import com.helpdesk.core.repository.IdempotencyRecordRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persists Idempotency-Key request fingerprints and responses to make critical
 * mutations safe against client retries and concurrent duplicate requests.
 */
@Service
public class IdempotencyService {

    private static final Duration DEFAULT_TTL = Duration.ofHours(24);

    private final IdempotencyRecordRepository repository;
    private final ObjectMapper objectMapper;

    public IdempotencyService(IdempotencyRecordRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public <T> ResponseEntity<T> execute(
        String idempotencyKey,
        String endpoint,
        Object requestPayload,
        Class<T> responseType,
        HttpStatus successStatus,
        Supplier<T> action
    ) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return ResponseEntity.status(successStatus).body(action.get());
        }

        String normalizedKey = endpoint + "::" + idempotencyKey.trim();
        String requestHash = sha256(serialize(requestPayload));

        Optional<IdempotencyRecord> existingOpt = repository.findByIdempotencyKey(normalizedKey);
        if (existingOpt.isPresent()) {
            IdempotencyRecord existing = existingOpt.get();
            if (existing.getExpiresAt().isAfter(Instant.now())) {
                if (!existing.getRequestHash().equals(requestHash)) {
                    throw new ConflictException("Idempotency-Key already used with a different request payload");
                }
                if (existing.getResponseStatus() == null) {
                    throw new ConflictException("Concurrent request with the same Idempotency-Key is in progress");
                }
                T cached = deserialize(existing.getResponseBody(), responseType);
                return ResponseEntity.status(existing.getResponseStatus()).body(cached);
            }
            repository.delete(existing);
            repository.flush();
        }

        IdempotencyRecord record = new IdempotencyRecord();
        record.setIdempotencyKey(normalizedKey);
        record.setEndpoint(endpoint);
        record.setRequestHash(requestHash);
        record.setExpiresAt(Instant.now().plus(DEFAULT_TTL));

        try {
            record = repository.saveAndFlush(record);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("Concurrent duplicate Idempotency-Key detected");
        }

        T result = action.get();
        record.setResponseStatus(successStatus.value());
        record.setResponseBody(serialize(result));
        repository.save(record);

        return ResponseEntity.status(successStatus).body(result);
    }

    private String serialize(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize idempotency payload", ex);
        }
    }

    private <T> T deserialize(String json, Class<T> responseType) {
        try {
            return objectMapper.readValue(json, responseType);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to deserialize cached idempotency response", ex);
        }
    }

    private String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
