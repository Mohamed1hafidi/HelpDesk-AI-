package com.helpdesk.core.sharding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@Testcontainers(disabledWithoutDocker = true)
class ShardRouterIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> SHARD_0 = new PostgreSQLContainer<>(
        DockerImageName.parse("postgres:16-alpine")
    ).withDatabaseName("helpdesk_ai");

    @Container
    static final PostgreSQLContainer<?> SHARD_1 = new PostgreSQLContainer<>(
        DockerImageName.parse("postgres:16-alpine")
    ).withDatabaseName("helpdesk_ai");

    static ShardedStore store;

    @BeforeAll
    static void setUp() {
        JdbcTemplate shard0 = jdbcTemplate(SHARD_0);
        JdbcTemplate shard1 = jdbcTemplate(SHARD_1);
        createSchema(shard0);
        createSchema(shard1);

        Map<String, JdbcTemplate> shards = new LinkedHashMap<>();
        shards.put("shard-0", shard0);
        shards.put("shard-1", shard1);
        store = new ShardedStore(new ShardRouter(List.of("shard-0", "shard-1"), 100), shards);
    }

    @Test
    void distributesHistoryAndExecutionsAcrossBothShards() {
        List<UUID> ticketIds = IntStream.range(0, 200)
            .mapToObj(index -> UUID.randomUUID())
            .toList();

        for (UUID ticketId : ticketIds) {
            store.recordHistory(
                UUID.randomUUID(), ticketId, UUID.randomUUID(), "CREATED", null, "OPEN", "shard demo"
            );
            store.recordExecution(
                UUID.randomUUID(), ticketId, "TRIAGE", "trace-" + ticketId, "COMPLETED", 0.91
            );
        }

        Map<String, Object> stats = store.stats();
        Map<String, Long> history = counts(stats, "ticketHistory");
        Map<String, Long> executions = counts(stats, "aiAgentExecutions");

        long historyTotal = history.values().stream().mapToLong(Long::longValue).sum();
        long executionTotal = executions.values().stream().mapToLong(Long::longValue).sum();

        assertEquals(200, historyTotal);
        assertEquals(200, executionTotal);
        assertTrue(history.get("shard-0") > 60, "shard-0 history=" + history.get("shard-0"));
        assertTrue(history.get("shard-1") > 60, "shard-1 history=" + history.get("shard-1"));
        assertTrue(executions.get("shard-0") > 60, "shard-0 executions=" + executions.get("shard-0"));
        assertTrue(executions.get("shard-1") > 60, "shard-1 executions=" + executions.get("shard-1"));

        UUID sample = ticketIds.get(0);
        assertEquals(1, store.findHistory(sample).size());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Long> counts(Map<String, Object> stats, String key) {
        return (Map<String, Long>) stats.get(key);
    }

    private static JdbcTemplate jdbcTemplate(PostgreSQLContainer<?> container) {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
            container.getJdbcUrl(), container.getUsername(), container.getPassword()
        );
        dataSource.setDriverClassName("org.postgresql.Driver");
        return new JdbcTemplate(dataSource);
    }

    private static void createSchema(JdbcTemplate jdbc) {
        jdbc.execute("CREATE SCHEMA IF NOT EXISTS helpdesk_shard");
        jdbc.execute(
            "CREATE TABLE IF NOT EXISTS helpdesk_shard.ticket_history ("
                + "id uuid PRIMARY KEY, ticket_id uuid NOT NULL, actor_id uuid, action varchar(40) NOT NULL,"
                + "old_status varchar(30), new_status varchar(30), details text, created_at timestamptz NOT NULL)"
        );
        jdbc.execute(
            "CREATE TABLE IF NOT EXISTS helpdesk_shard.ai_agent_executions ("
                + "id uuid PRIMARY KEY, ticket_id uuid NOT NULL, execution_type varchar(30) NOT NULL,"
                + "trace_id varchar(120), status varchar(40) NOT NULL, confidence double precision,"
                + "created_at timestamptz NOT NULL)"
        );
    }
}
