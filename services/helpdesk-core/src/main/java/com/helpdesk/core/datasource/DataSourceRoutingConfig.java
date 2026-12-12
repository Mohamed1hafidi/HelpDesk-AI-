package com.helpdesk.core.datasource;

import com.zaxxer.hikari.HikariDataSource;
import java.util.HashMap;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.datasource.LazyConnectionDataSourceProxy;

/**
 * When {@code app.datasource.replication.enabled=true}, replaces the single datasource with a
 * routing datasource: write transactions go to the primary, {@code readOnly} ones to the replica.
 */
@Configuration
@ConditionalOnProperty(name = "app.datasource.replication.enabled", havingValue = "true")
public class DataSourceRoutingConfig {

    @Bean
    @Primary
    public DataSource dataSource(
        @Value("${spring.datasource.url}") String primaryUrl,
        @Value("${spring.datasource.username}") String username,
        @Value("${spring.datasource.password}") String password,
        @Value("${app.datasource.replica-url:}") String replicaUrl
    ) {
        String effectiveReplicaUrl = (replicaUrl == null || replicaUrl.isBlank()) ? primaryUrl : replicaUrl;

        Map<Object, Object> targets = new HashMap<>();
        targets.put(ReplicationRoutingDataSource.PRIMARY, build(primaryUrl, username, password, "primary"));
        targets.put(ReplicationRoutingDataSource.REPLICA, build(effectiveReplicaUrl, username, password, "replica"));

        ReplicationRoutingDataSource routing = new ReplicationRoutingDataSource();
        routing.setTargetDataSources(targets);
        routing.setDefaultTargetDataSource(targets.get(ReplicationRoutingDataSource.PRIMARY));
        routing.afterPropertiesSet();

        return new LazyConnectionDataSourceProxy(routing);
    }

    private DataSource build(String url, String username, String password, String poolName) {
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(url);
        dataSource.setUsername(username);
        dataSource.setPassword(password);
        dataSource.setDriverClassName("org.postgresql.Driver");
        dataSource.setPoolName("helpdesk-" + poolName);
        dataSource.setMaximumPoolSize(5);
        dataSource.setMinimumIdle(1);
        dataSource.setConnectionTimeout(3000);
        return dataSource;
    }
}
