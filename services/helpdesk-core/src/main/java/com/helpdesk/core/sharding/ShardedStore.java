package com.helpdesk.core.sharding;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Pedagogical multi-instance store: {@code ticket_history} and {@code ai_agent_executions}
 * rows are routed to the owning shard by {@code ticket_id}. There are no cross-shard joins.
 */
public class ShardedStore {

    public static final String HISTORY_TABLE = "helpdesk_shard.ticket_history";
    public static final String EXECUTIONS_TABLE = "helpdesk_shard.ai_agent_executions";

    private final ShardRouter router;
    private final Map<String, JdbcTemplate> shards;

    public ShardedStore(ShardRouter router, Map<String, JdbcTemplate> shards) {
        this.router = router;
        this.shards = Map.copyOf(shards);
    }

    public String shardFor(UUID ticketId) {
        return router.route(ticketId);
    }

    public void recordHistory(
        UUID id,
        UUID ticketId,
        UUID actorId,
        String action,
        String oldStatus,
        String newStatus,
        String details
    ) {
        JdbcTemplate jdbc = jdbcFor(ticketId);
        jdbc.update(
            "INSERT INTO " + HISTORY_TABLE
                + " (id, ticket_id, actor_id, action, old_status, new_status, details, created_at)"
                + " VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            id,
            ticketId,
            actorId,
            action,
            oldStatus,
            newStatus,
            details,
            Timestamp.from(Instant.now())
        );
    }

    public void recordExecution(
        UUID id,
        UUID ticketId,
        String executionType,
        String traceId,
        String status,
        Double confidence
    ) {
        JdbcTemplate jdbc = jdbcFor(ticketId);
        jdbc.update(
            "INSERT INTO " + EXECUTIONS_TABLE
                + " (id, ticket_id, execution_type, trace_id, status, confidence, created_at)"
                + " VALUES (?, ?, ?, ?, ?, ?, ?)",
            id,
            ticketId,
            executionType,
            traceId,
            status,
            confidence,
            Timestamp.from(Instant.now())
        );
    }

    public List<Map<String, Object>> findHistory(UUID ticketId) {
        return jdbcFor(ticketId).queryForList(
            "SELECT id, ticket_id, actor_id, action, old_status, new_status, details, created_at"
                + " FROM " + HISTORY_TABLE + " WHERE ticket_id = ? ORDER BY created_at DESC",
            ticketId
        );
    }

    public Map<String, Object> stats() {
        Map<String, Long> historyCounts = new LinkedHashMap<>();
        Map<String, Long> executionCounts = new LinkedHashMap<>();
        shards.forEach((shard, jdbc) -> {
            historyCounts.put(shard, count(jdbc, HISTORY_TABLE));
            executionCounts.put(shard, count(jdbc, EXECUTIONS_TABLE));
        });

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("strategy", "consistent-hash-sha256");
        stats.put("virtualNodes", router.virtualNodes());
        stats.put("shards", router.shards());
        stats.put("ticketHistory", historyCounts);
        stats.put("aiAgentExecutions", executionCounts);
        return stats;
    }

    private JdbcTemplate jdbcFor(UUID ticketId) {
        String shard = shardFor(ticketId);
        JdbcTemplate jdbc = shards.get(shard);
        if (jdbc == null) {
            throw new IllegalStateException("No datasource configured for shard " + shard);
        }
        return jdbc;
    }

    private Long count(JdbcTemplate jdbc, String table) {
        Long count = jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
        return count == null ? 0L : count;
    }
}
