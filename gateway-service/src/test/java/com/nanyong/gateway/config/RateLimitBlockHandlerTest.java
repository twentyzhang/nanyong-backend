package com.nanyong.gateway.config;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.reactive.function.server.ServerResponse;

import static org.junit.jupiter.api.Assertions.*;

class RateLimitBlockHandlerTest {

    @Test
    void returns_429_on_block() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/users/login"));
        ServerResponse resp = new RateLimitBlockHandler()
                .handleRequest(exchange, new RuntimeException("blocked")).block();
        assertNotNull(resp);
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, resp.statusCode());
    }
}
