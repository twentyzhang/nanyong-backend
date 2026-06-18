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

/** 全局鉴权：白名单放行（注入内部令牌）；其余校验 access token，注入 X-User-Id 与内部令牌；非法 401。 */
public class AuthGatewayFilter implements GlobalFilter, Ordered {

    private static final String USER_ID_HEADER = "X-User-Id";
    private static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";
    private static final String BEARER = "Bearer ";

    private final JwtService jwt;
    private final List<String> whitelist;
    private final String internalSecret;

    public AuthGatewayFilter(JwtService jwt, List<String> whitelist, String internalSecret) {
        this.jwt = jwt;
        this.whitelist = whitelist;
        this.internalSecret = internalSecret;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getPath().value();

        if (isWhitelisted(path)) {
            return chain.filter(mutate(exchange, null));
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
        return chain.filter(mutate(exchange, userId));
    }

    /** 总是注入内部令牌；userId 非空则注入可信 X-User-Id，否则仅剥离客户端伪造值。 */
    private ServerWebExchange mutate(ServerWebExchange exchange, Long userId) {
        return exchange.mutate()
                .request(r -> r.headers(h -> {
                    h.remove(USER_ID_HEADER);
                    if (userId != null) {
                        h.set(USER_ID_HEADER, String.valueOf(userId));
                    }
                    h.set(INTERNAL_TOKEN_HEADER, internalSecret);
                }))
                .build();
    }

    private boolean isWhitelisted(String path) {
        return whitelist.stream().anyMatch(path::startsWith);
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
