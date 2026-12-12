package com.helpdesk.gateway.filter;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Decorates rate-limited responses with a {@code Retry-After} hint and records the
 * {@code gateway_requests_rate_limited} metric (exposed on {@code /actuator/prometheus}).
 */
@Component
public class RateLimitResponseFilter implements GlobalFilter, Ordered {

    public static final String RATE_LIMITED_METRIC = "gateway_requests_rate_limited";
    private static final String RETRY_AFTER_SECONDS = "1";

    private final MeterRegistry meterRegistry;

    public RateLimitResponseFilter(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        exchange.getResponse().beforeCommit(() -> {
            if (HttpStatus.TOO_MANY_REQUESTS.equals(exchange.getResponse().getStatusCode())) {
                exchange.getResponse().getHeaders().set(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS);
                Counter.builder(RATE_LIMITED_METRIC)
                    .description("Requests rejected by the Redis token-bucket rate limiter")
                    .tag("route", routeId(exchange))
                    .register(meterRegistry)
                    .increment();
            }
            return Mono.empty();
        });
        return chain.filter(exchange);
    }

    private String routeId(ServerWebExchange exchange) {
        Object attribute = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR);
        return attribute instanceof Route route ? route.getId() : "unknown";
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }
}
