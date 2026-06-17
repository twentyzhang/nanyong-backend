package com.nanyong.gateway.filter;

import com.nanyong.common.jwt.JwtService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.List;

/** 全局鉴权：白名单放行；其余校验 access token，注入 X-User-Id；非法 401。 */
public class AuthGatewayFilter implements GlobalFilter, Ordered {

    private static final String USER_ID_HEADER = "X-User-Id";
    private static final String BEARER = "Bearer ";

    private final JwtService jwt;
    private final List<String> whitelist;

    public AuthGatewayFilter(JwtService jwt, List<String> whitelist) {
        this.jwt = jwt;
        this.whitelist = whitelist;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getPath().value();

        if (isWhitelisted(path)) {
            // 白名单也剥离客户端伪造的身份头
            return chain.filter(stripUserId(exchange));
        }

        String token = resolveToken(exchange);
        if (token == null) {
            return unauthorized(exchange, "missing token");
        }
        Claims claims;
        try {
            claims = jwt.parse(token);
        } catch (JwtException e) {
            return unauthorized(exchange, "invalid token");
        }
        if (!jwt.isAccessToken(claims)) {
            return unauthorized(exchange, "not an access token");
        }
        long userId = jwt.getUserId(claims);
        ServerWebExchange mutated = exchange.mutate()
                .request(r -> r.headers(h -> {
                    h.remove(USER_ID_HEADER);
                    h.set(USER_ID_HEADER, String.valueOf(userId));
                }))
                .build();
        return chain.filter(mutated);
    }

    private boolean isWhitelisted(String path) {
        return whitelist.stream().anyMatch(path::startsWith);
    }

    private ServerWebExchange stripUserId(ServerWebExchange exchange) {
        return exchange.mutate()
                .request(r -> r.headers(h -> h.remove(USER_ID_HEADER)))
                .build();
    }

    private String resolveToken(ServerWebExchange exchange) {
        String auth = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (auth != null && auth.startsWith(BEARER)) {
            return auth.substring(BEARER.length());
        }
        return null;
    }

    private Mono<Void> unauthorized(ServerWebExchange exchange, String message) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String body = "{\"code\":401,\"message\":\"" + message + "\",\"data\":null}";
        DataBuffer buffer = response.bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
