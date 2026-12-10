package com.helpdesk.gateway.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

class CorrelationIdFilterTest {

    private final CorrelationIdFilter filter = new CorrelationIdFilter();

    @Test
    void generatesCorrelationIdWhenMissing() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/api/tickets").build()
        );
        GatewayFilterChain chain = ex -> {
            String header = ex.getRequest().getHeaders().getFirst(CorrelationIdFilter.CORRELATION_HEADER);
            assertNotNull(header);
            assertFalse(header.isBlank());
            return Mono.empty();
        };

        filter.filter(exchange, chain).block();
        assertNotNull(exchange.getResponse().getHeaders().getFirst(CorrelationIdFilter.CORRELATION_HEADER));
    }

    @Test
    void preservesIncomingCorrelationId() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/api/tickets")
                .header(CorrelationIdFilter.CORRELATION_HEADER, "trace-req-123")
                .build()
        );
        GatewayFilterChain chain = ex -> {
            assertEquals("trace-req-123", ex.getRequest().getHeaders().getFirst(CorrelationIdFilter.CORRELATION_HEADER));
            return Mono.empty();
        };

        filter.filter(exchange, chain).block();
        assertEquals("trace-req-123", exchange.getResponse().getHeaders().getFirst(CorrelationIdFilter.CORRELATION_HEADER));
    }
}
