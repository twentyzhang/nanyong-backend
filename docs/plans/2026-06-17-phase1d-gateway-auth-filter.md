# Phase 1d · 网关全局鉴权过滤器 实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 在 gateway-service 加全局鉴权过滤器：白名单（login/register/refresh）放行；其余请求校验 access token，失败 401；成功解出 userId 注入下游请求头 `X-User-Id`，并剥离客户端伪造的该头。

**Architecture:** Spring Cloud Gateway 的 `GlobalFilter`（最高优先级，路由前执行）。复用 common 的 `JwtService` 做无状态校验（gateway 仅验签，密钥经配置）。白名单与 jwt 配置走 application.yml。纯逻辑，用 `MockServerWebExchange` 单测，不依赖 Docker。

**Tech Stack:** Spring Cloud Gateway（WebFlux）、common `JwtService`、JUnit5、spring-test（reactive mocks）。

> 设计依据：`docs/架构设计与决策记录.md` 第十节、决策 I11；衔接 Phase 1c（user-service 已发/校验令牌，logout/me 读 `X-User-Id`）。

---

## 文件结构

```
gateway-service/
├── pom.xml                                  # +common +test
├── src/main/java/com/nanyong/gateway/
│   ├── config/GatewayAuthConfig.java         # JwtService + filter Bean、白名单绑定
│   └── filter/AuthGatewayFilter.java         # 全局鉴权过滤器
├── src/main/resources/application.yml        # +jwt +security.whitelist
└── src/test/java/com/nanyong/gateway/filter/AuthGatewayFilterTest.java
```

---

## Task 1: 依赖与配置

**Files:**
- Modify: `gateway-service/pom.xml`
- Modify: `gateway-service/src/main/resources/application.yml`
- Create: `gateway-service/src/main/java/com/nanyong/gateway/config/GatewayAuthConfig.java`

- [ ] **Step 1: 加依赖**

在 `gateway-service/pom.xml` 的 `<dependencies>` 内追加（`spring-cloud-starter-loadbalancer` 之后）：
```xml
        <dependency>
            <groupId>com.nanyong</groupId>
            <artifactId>common</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-test</artifactId>
            <scope>test</scope>
        </dependency>
```

- [ ] **Step 2: 配 application.yml**

在 `gateway-service/src/main/resources/application.yml` 末尾追加（顶层）：
```yaml
jwt:
  secret: "0123456789abcdef0123456789abcdef0123456789abcdef"
  access-ttl-seconds: 1800
  refresh-ttl-seconds: 604800

security:
  whitelist:
    - /api/users/login
    - /api/users/register
    - /api/users/refresh
```
> 注：`jwt.secret` 必须与 user-service 一致（同一密钥验签）。后续可改为 Nacos 共享配置统一下发。

- [ ] **Step 3: 写装配类**

Create `gateway-service/src/main/java/com/nanyong/gateway/config/GatewayAuthConfig.java`:
```java
package com.nanyong.gateway.config;

import com.nanyong.common.jwt.JwtService;
import com.nanyong.gateway.filter.AuthGatewayFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@Configuration
@EnableConfigurationProperties(GatewayAuthConfig.SecurityProperties.class)
public class GatewayAuthConfig {

    @ConfigurationProperties(prefix = "security")
    public static class SecurityProperties {
        private List<String> whitelist = List.of();
        public List<String> getWhitelist() { return whitelist; }
        public void setWhitelist(List<String> whitelist) { this.whitelist = whitelist; }
    }

    @Bean
    public JwtService jwtService(
            @Value("${jwt.secret}") String secret,
            @Value("${jwt.access-ttl-seconds}") long accessTtl,
            @Value("${jwt.refresh-ttl-seconds}") long refreshTtl) {
        return new JwtService(secret, accessTtl, refreshTtl);
    }

    @Bean
    public AuthGatewayFilter authGatewayFilter(JwtService jwtService, SecurityProperties props) {
        return new AuthGatewayFilter(jwtService, props.getWhitelist());
    }
}
```

- [ ] **Step 4: 编译验证（filter 暂未建，预期失败可跳过到 Task 2）**

> 本任务依赖 Task 2 的 `AuthGatewayFilter` 才能编译；与 Task 2 一起验证。先不单独编译。

- [ ] **Step 5: 提交（与 Task 2 合并提交，见 Task 2 Step 6）**

---

## Task 2: AuthGatewayFilter（TDD）

**Files:**
- Test: `gateway-service/src/test/java/com/nanyong/gateway/filter/AuthGatewayFilterTest.java`
- Create: `gateway-service/src/main/java/com/nanyong/gateway/filter/AuthGatewayFilter.java`

- [ ] **Step 1: 写失败的测试**

Create `gateway-service/src/test/java/com/nanyong/gateway/filter/AuthGatewayFilterTest.java`:
```java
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
                "/api/users/login", "/api/users/register", "/api/users/refresh"));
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
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl gateway-service -am test
```
Expected: FAIL，`AuthGatewayFilter` 不存在。

- [ ] **Step 3: 写实现**

Create `gateway-service/src/main/java/com/nanyong/gateway/filter/AuthGatewayFilter.java`:
```java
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
```

- [ ] **Step 4: 运行测试确认通过**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl gateway-service -am test
```
Expected: BUILD SUCCESS，5 tests passed。

- [ ] **Step 5: 全量构建**

Run:
```bash
cd /f/demos/microservice-ai && mvn -B test
```
Expected: 所有模块 BUILD SUCCESS。

- [ ] **Step 6: 提交**

Run:
```bash
git add gateway-service
git commit -m "feat(gateway): add global auth filter (whitelist, access-token verify, X-User-Id inject)"
```

---

## Task 3: 文档

**Files:**
- Modify: `docs/实现细节.md`、`docs/上手指南.md`、`README.md`、`CLAUDE.md`

- [ ] **Step 1: 更新文档**

- `docs/实现细节.md` gateway 小节：补全局鉴权过滤器（白名单、Bearer 校验、注入 `X-User-Id`、剥离伪造头、401 JSON）。
- 进度三处：标记 Phase 1d 完成，Phase 1 地基（id/auth/网关鉴权）完成。

- [ ] **Step 2: 提交**

Run:
```bash
git add docs/ README.md CLAUDE.md
git commit -m "docs: mark phase 1d gateway auth filter done"
```

---

## 待 Docker 后补充

- 端到端冒烟：起 id-generator + Redis（`--profile cache`）+ user-service + gateway，验证：
  - 白名单 `POST /api/users/register`、`/login` 经网关无需 token；
  - `GET /api/users/me` 带 `Authorization: Bearer <access>` 经网关 → 200 且返回正确 userId；无 token → 401。

---

## 自查记录

- **Spec 覆盖**（I11 网关统一校验）：白名单放行 ✅、access 校验 ✅、401 拦截 ✅、注入 X-User-Id ✅、防伪造剥离 ✅、refresh 当 access 拒绝 ✅。
- **占位符扫描**：无。
- **类型一致性**：复用 common `JwtService.parse/isAccessToken/getUserId`；`AuthGatewayFilter(JwtService, List<String>)` 在 config 与 test 中一致。
```
