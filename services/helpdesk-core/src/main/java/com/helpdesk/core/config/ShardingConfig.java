package com.helpdesk.core.config;

import com.helpdesk.core.sharding.ShardRouter;
import com.helpdesk.core.sharding.ShardedStore;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Enables the pedagogical sharded store for {@code ticket_history} and
 * {@code ai_agent_executions} when {@code app.sharding.enabled=true}.
 */
@Configuration
@ConditionalOnProperty(name = "app.sharding.enabled", havingValue = "true")
public class ShardingConfig {

    @Bean
    public ShardRouter shardRouter(
        @Value("${app.sharding.shards:shard-0,shard-1}") String shards,
        @Value("${app.sharding.virtual-nodes:100}") int virtualNodes
    ) {
        List<String> names = Arrays.stream(shards.split(","))
            .map(String::trim)
            .filter(name -> !name.isEmpty())
            .toList();
        return new ShardRouter(names, virtualNodes);
    }

    @Bean
    public ShardedStore shardedStore(
        ShardRouter router,
        @Value("${app.sharding.shard-0-url}") String shard0Url,
        @Value("${app.sharding.shard-1-url}") String shard1Url,
        @Value("${app.sharding.username}") String username,
        @Value("${app.sharding.password}") String password
    ) {
        Map<String, JdbcTemplate> shards = new LinkedHashMap<>();
        shards.put("shard-0", jdbcTemplate(shard0Url, username, password));
        shards.put("shard-1", jdbcTemplate(shard1Url, username, password));
        return new ShardedStore(router, shards);
    }

    private JdbcTemplate jdbcTemplate(String url, String username, String password) {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(url, username, password);
        dataSource.setDriverClassName("org.postgresql.Driver");
        return new JdbcTemplate(dataSource);
    }
}
