package com.helpdesk.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "management.tracing.enabled=false"
)
class ApiGatewayApplicationTests {

    @Test
    void contextLoads() {
    }
}
