package com.helpdesk.gateway.config;

import java.net.InetSocketAddress;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Distributes rate-limit token buckets per client. The bucket itself lives in Redis, so the
 * limit is shared across every API Gateway instance (horizontal scaling safe).
 */
@Configuration
public class RateLimitConfig {

    @Bean
    public KeyResolver rateLimitKeyResolver() {
        return exchange -> Mono.just(resolveClientKey(exchange));
    }

    private static final String X_FORWARDED_FOR = "X-Forwarded-For";

    static String resolveClientKey(ServerWebExchange exchange) {
        String forwardedFor = exchange.getRequest().getHeaders().getFirst(X_FORWARDED_FOR);
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            return forwardedFor.split(",")[0].trim();
        }
        InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
        if (remote != null && remote.getAddress() != null) {
            return remote.getAddress().getHostAddress();
        }
        return "unknown";
    }
}
