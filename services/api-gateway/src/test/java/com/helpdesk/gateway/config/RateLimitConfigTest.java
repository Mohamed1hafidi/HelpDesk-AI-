package com.helpdesk.gateway.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.InetSocketAddress;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

class RateLimitConfigTest {

    @Test
    void prefersFirstForwardedForAddress() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/api/tickets")
                .header("X-Forwarded-For", "203.0.113.7, 10.0.0.1")
                .remoteAddress(new InetSocketAddress("10.0.0.5", 1234))
                .build()
        );

        assertEquals("203.0.113.7", RateLimitConfig.resolveClientKey(exchange));
    }

    @Test
    void fallsBackToRemoteAddress() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/api/tickets")
                .remoteAddress(new InetSocketAddress("192.0.2.44", 5555))
                .build()
        );

        assertEquals("192.0.2.44", RateLimitConfig.resolveClientKey(exchange));
    }
}
