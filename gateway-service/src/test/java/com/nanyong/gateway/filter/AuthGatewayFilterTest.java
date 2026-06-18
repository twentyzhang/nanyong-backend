package com.nanyong.gateway.filter;

import com.nanyong.common.jwt.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class AuthGatewayFilterTest {

    JwtService jwt;
    AuthGatewayFilter filter;
    AtomicReference<ServerWebExchange> forwarded;
    GatewayFilterChain chain;

    @BeforeEach
    void setup() {
        jwt = new JwtService("0123456789abcdef0123456789abcdef", 1800, 604800);
        filter = new AuthGatewayFilter(jwt, List.of(
                "/api/users/login", "/api/users/register", "/api/users/refresh"), "test-secret");
        forwarded = new AtomicReference<>();
        chain = exchange -> {
            forwarded.set(exchange);
            return Mono.empty();
        };
    }

    @Test
    void whitelisted_path_passes_through_without_token() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/users/login"));
        filter.filter(exchange, chain).block();
        assertNotNull(forwarded.get(), "白名单应放行");
        assertNotEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        assertEquals("test-secret",
                forwarded.get().getRequest().getHeaders().getFirst("X-Internal-Token"),
                "白名单也应注入内部令牌");
    }

    @Test
    void missing_token_is_rejected_401() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/users/me"));
        filter.filter(exchange, chain).block();
        assertNull(forwarded.get(), "无 token 不应放行");
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void invalid_token_is_rejected_401() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/users/me").header("Authorization", "Bearer not.a.jwt"));
        filter.filter(exchange, chain).block();
        assertNull(forwarded.get());
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void refresh_token_used_as_access_is_rejected_401() {
        String refresh = jwt.generateRefreshToken(5L);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/users/me").header("Authorization", "Bearer " + refresh));
        filter.filter(exchange, chain).block();
        assertNull(forwarded.get());
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void valid_access_token_injects_user_id_header() {
        String access = jwt.generateAccessToken(1001L, "alice");
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/articles")
                        .header("Authorization", "Bearer " + access)
                        .header("X-User-Id", "9999")); // 客户端伪造
        filter.filter(exchange, chain).block();
        assertNotNull(forwarded.get(), "合法 token 应放行");
        assertEquals("1001",
                forwarded.get().getRequest().getHeaders().getFirst("X-User-Id"),
                "应以 token 解出的 userId 覆盖客户端伪造值");
        assertEquals("test-secret",
                forwarded.get().getRequest().getHeaders().getFirst("X-Internal-Token"),
                "鉴权请求应注入内部令牌");
    }

    @Test
    void whitelisted_path_strips_forged_user_id() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/users/login").header("X-User-Id", "evil-fake"));
        filter.filter(exchange, chain).block();
        assertNotNull(forwarded.get(), "白名单应放行");
        assertNull(forwarded.get().getRequest().getHeaders().getFirst("X-User-Id"),
                "白名单应剥离客户端伪造的 X-User-Id");
    }
}
