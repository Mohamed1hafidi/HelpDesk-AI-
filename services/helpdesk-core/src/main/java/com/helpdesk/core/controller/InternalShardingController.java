package com.helpdesk.core.controller;

import com.helpdesk.core.dto.InternalShardingDtos.ExecutionRequest;
import com.helpdesk.core.dto.InternalShardingDtos.HistoryRequest;
import com.helpdesk.core.sharding.ShardedStore;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal, service-to-service demo endpoints for the sharded store (concept 13.8).
 * Protected by {@code InternalServiceAuthFilter} like the other /internal/** routes.
 */
@RestController
@RequestMapping("/internal/shards")
@ConditionalOnProperty(name = "app.sharding.enabled", havingValue = "true")
public class InternalShardingController {

    private final ShardedStore shardedStore;

    public InternalShardingController(ShardedStore shardedStore) {
        this.shardedStore = shardedStore;
    }

    @GetMapping("/stats")
    public Map<String, Object> stats() {
        return shardedStore.stats();
    }

    @PostMapping("/history")
    public ResponseEntity<Map<String, Object>> recordHistory(@Valid @RequestBody HistoryRequest request) {
        UUID id = UUID.randomUUID();
        shardedStore.recordHistory(
            id,
            request.ticketId(),
            request.actorId(),
            request.action(),
            request.oldStatus(),
            request.newStatus(),
            request.details()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
            "id", id,
            "ticketId", request.ticketId(),
            "shard", shardedStore.shardFor(request.ticketId())
        ));
    }

    @GetMapping("/history/{ticketId}")
    public List<Map<String, Object>> history(@PathVariable UUID ticketId) {
        return shardedStore.findHistory(ticketId);
    }

    @PostMapping("/executions")
    public ResponseEntity<Map<String, Object>> recordExecution(@Valid @RequestBody ExecutionRequest request) {
        UUID id = UUID.randomUUID();
        shardedStore.recordExecution(
            id,
            request.ticketId(),
            request.executionType(),
            request.traceId(),
            request.status() == null ? "COMPLETED" : request.status(),
            request.confidence()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
            "id", id,
            "ticketId", request.ticketId(),
            "shard", shardedStore.shardFor(request.ticketId())
        ));
    }
}
