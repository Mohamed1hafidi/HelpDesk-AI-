package com.helpdesk.gateway.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

class RateLimitResponseFilterTest {

    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final RateLimitResponseFilter filter = new RateLimitResponseFilter(meterRegistry);

    @Test
    void addsRetryAfterAndCountsRejectedRequest() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/api/auth/login").build()
        );
        exchange.getResponse().setStatusCode(HttpStatus.TOO_MANY_REQUESTS);

        filter.filter(exchange, ex -> Mono.empty()).block();
        exchange.getResponse().setComplete().block();

        assertEquals("1", exchange.getResponse().getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
        assertEquals(
            1.0,
            meterRegistry.get(RateLimitResponseFilter.RATE_LIMITED_METRIC)
                .tag("route", "unknown")
                .counter()
                .count(),
            0.001
        );
    }

    @Test
    void ignoresNonRateLimitedResponses() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/api/tickets").build()
        );
        exchange.getResponse().setStatusCode(HttpStatus.OK);

        filter.filter(exchange, ex -> Mono.empty()).block();
        exchange.getResponse().setComplete().block();

        assertNull(exchange.getResponse().getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
        assertNull(meterRegistry.find(RateLimitResponseFilter.RATE_LIMITED_METRIC).counter());
    }
}
