# Phase 1c · user-service 认证（双令牌 JWT）实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 实现 user-service 的注册/登录/刷新/下线/me，采用双令牌（access 30min 无状态 JWT + refresh 7d 存 Redis），refresh 不全量轮换、近过期滑动续期，下线删 Redis。JWT 工具放 common 供网关复用。

**Architecture:** 纯逻辑（`JwtService`、`AuthService`）与存储（`UserRepository`、`RefreshTokenStore`）经接口解耦，用内存假实现 + H2 做 TDD，**不依赖 Docker**。用户 ID 经 Feign 调 id-generator 取 Snowflake（接口 `UserIdProvider`，测试用假实现）。本计划不含网关过滤器（→ Phase 1d）；user-service 中需要身份的接口先从请求头 `X-User-Id` 读取（将来由网关注入，测试手动设置）。

**Tech Stack:** Java 17、Spring Boot 3.2.4、jjwt 0.12.5、spring-security-crypto（BCrypt）、Spring JDBC、H2（测试）、spring-data-redis、OpenFeign、JUnit5/Mockito。

> 设计依据：`docs/架构设计与决策记录.md` 第十节「认证与鉴权设计」、决策 I11–I15；参考 `docs/reference/第05章-用户登录服务.md`（长短令牌、密码单向散列、分布式用户 ID）。

---

## 文件结构（本阶段新增/修改）

```
common/
├── pom.xml                                  # +jjwt
└── src/main/java/com/nanyong/common/jwt/
    ├── JwtService.java                       # 签发/校验 access、refresh
    └── JwtProperties.java                    # secret / ttl 配置载体
user-service/
├── pom.xml                                  # +jdbc +mysql +h2 +security-crypto +redis +openfeign
└── src/
    ├── main/java/com/nanyong/user/
    │   ├── UserApplication.java               # +@EnableFeignClients
    │   ├── config/AuthConfig.java             # JwtService / PasswordEncoder / 配置绑定 Bean
    │   ├── domain/User.java                   # 用户记录
    │   ├── repo/UserRepository.java           # 接口
    │   ├── repo/JdbcUserRepository.java       # JDBC 实现
    │   ├── token/RefreshTokenStore.java       # 接口
    │   ├── token/RedisRefreshTokenStore.java  # Redis 实现
    │   ├── id/UserIdProvider.java             # 接口
    │   ├── id/IdGeneratorClient.java          # Feign → id-generator
    │   ├── id/FeignUserIdProvider.java        # 适配 Feign 为 UserIdProvider
    │   ├── service/AuthService.java           # 注册/登录/刷新/下线编排
    │   ├── service/TokenPair.java             # access+refresh 返回
    │   ├── service/AuthException.java         # 带 code 的业务异常
    │   └── web/AuthController.java            # REST + DTO
    │   └── web/dto/...                        # 请求/响应 DTO
    └── main/resources/
        ├── application.yml                    # +datasource +redis +jwt +feign
        └── schema.sql                         # users 表
```

---

## Task 1: common · JwtService（TDD）

**Files:**
- Modify: `common/pom.xml`
- Create: `common/src/main/java/com/nanyong/common/jwt/JwtProperties.java`
- Test: `common/src/test/java/com/nanyong/common/jwt/JwtServiceTest.java`
- Create: `common/src/main/java/com/nanyong/common/jwt/JwtService.java`

- [ ] **Step 1: 加 jjwt 依赖**

在 `common/pom.xml` 的 `<dependencies>` 内（`spring-boot-starter-test` 之前）追加：
```xml
        <dependency>
            <groupId>io.jsonwebtoken</groupId>
            <artifactId>jjwt-api</artifactId>
            <version>0.12.5</version>
        </dependency>
        <dependency>
            <groupId>io.jsonwebtoken</groupId>
            <artifactId>jjwt-impl</artifactId>
            <version>0.12.5</version>
            <scope>runtime</scope>
        </dependency>
        <dependency>
            <groupId>io.jsonwebtoken</groupId>
            <artifactId>jjwt-jackson</artifactId>
            <version>0.12.5</version>
            <scope>runtime</scope>
        </dependency>
```

- [ ] **Step 2: 写配置载体**

Create `common/src/main/java/com/nanyong/common/jwt/JwtProperties.java`:
```java
package com.nanyong.common.jwt;

/** JWT 配置：密钥与两种令牌的有效期（秒）。 */
public class JwtProperties {
    /** HMAC-SHA256 密钥，至少 32 字节。 */
    private String secret = "change-me-please-32-bytes-minimum-secret!!";
    private long accessTtlSeconds = 1800;       // 30 分钟
    private long refreshTtlSeconds = 604800;    // 7 天

    public String getSecret() { return secret; }
    public void setSecret(String secret) { this.secret = secret; }
    public long getAccessTtlSeconds() { return accessTtlSeconds; }
    public void setAccessTtlSeconds(long v) { this.accessTtlSeconds = v; }
    public long getRefreshTtlSeconds() { return refreshTtlSeconds; }
    public void setRefreshTtlSeconds(long v) { this.refreshTtlSeconds = v; }
}
```

- [ ] **Step 3: 写失败的测试**

Create `common/src/test/java/com/nanyong/common/jwt/JwtServiceTest.java`:
```java
package com.nanyong.common.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef"; // 32 bytes

    private JwtService service(long accessTtl, long refreshTtl) {
        return new JwtService(SECRET, accessTtl, refreshTtl);
    }

    @Test
    void access_token_round_trips_with_claims() {
        JwtService jwt = service(1800, 604800);
        String token = jwt.generateAccessToken(42L, "alice");
        Claims c = jwt.parse(token);
        assertEquals("42", c.getSubject());
        assertEquals("alice", c.get("username"));
        assertEquals("access", c.get("type"));
        assertTrue(jwt.isAccessToken(c));
        assertEquals(42L, jwt.getUserId(c));
    }

    @Test
    void refresh_token_has_type_and_jti() {
        JwtService jwt = service(1800, 604800);
        String token = jwt.generateRefreshToken(7L);
        Claims c = jwt.parse(token);
        assertEquals("7", c.getSubject());
        assertEquals("refresh", c.get("type"));
        assertNotNull(c.getId(), "refresh 应带 jti");
        assertFalse(jwt.isAccessToken(c));
    }

    @Test
    void expired_token_is_rejected() {
        JwtService jwt = service(-1, -1); // 立即过期
        String token = jwt.generateAccessToken(1L, "bob");
        assertThrows(JwtException.class, () -> jwt.parse(token));
    }

    @Test
    void tampered_token_is_rejected() {
        JwtService jwt = service(1800, 604800);
        String token = jwt.generateAccessToken(1L, "bob");
        String tampered = token.substring(0, token.length() - 2) + "xx";
        assertThrows(JwtException.class, () -> jwt.parse(tampered));
    }

    @Test
    void token_signed_with_other_secret_is_rejected() {
        String token = service(1800, 604800).generateAccessToken(1L, "bob");
        JwtService other = new JwtService("ffffffffffffffffffffffffffffffff", 1800, 604800);
        assertThrows(JwtException.class, () -> other.parse(token));
    }

    @Test
    void remaining_seconds_is_positive_for_fresh_token() {
        JwtService jwt = service(1800, 604800);
        Claims c = jwt.parse(jwt.generateRefreshToken(1L));
        assertTrue(jwt.remainingSeconds(c) > 1700);
    }
}
```

- [ ] **Step 4: 运行测试确认失败**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl common test
```
Expected: FAIL，`JwtService` 不存在。

- [ ] **Step 5: 写实现**

Create `common/src/main/java/com/nanyong/common/jwt/JwtService.java`:
```java
package com.nanyong.common.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/** 签发/校验 access 与 refresh 令牌（HMAC-SHA256）。无状态、可在任意服务复用。 */
public class JwtService {

    public static final String TYPE_ACCESS = "access";
    public static final String TYPE_REFRESH = "refresh";

    private final SecretKey key;
    private final long accessTtlSeconds;
    private final long refreshTtlSeconds;

    public JwtService(String secret, long accessTtlSeconds, long refreshTtlSeconds) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.accessTtlSeconds = accessTtlSeconds;
        this.refreshTtlSeconds = refreshTtlSeconds;
    }

    public String generateAccessToken(long userId, String username) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("username", username)
                .claim("type", TYPE_ACCESS)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(accessTtlSeconds)))
                .signWith(key)
                .compact();
    }

    public String generateRefreshToken(long userId) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(String.valueOf(userId))
                .id(UUID.randomUUID().toString())
                .claim("type", TYPE_REFRESH)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(refreshTtlSeconds)))
                .signWith(key)
                .compact();
    }

    /** 校验签名与有效期，返回声明；失败抛 JwtException。 */
    public Claims parse(String token) {
        return Jwts.parser().verifyWith(key).build()
                .parseSignedClaims(token).getPayload();
    }

    public boolean isAccessToken(Claims claims) {
        return TYPE_ACCESS.equals(claims.get("type"));
    }

    public long getUserId(Claims claims) {
        return Long.parseLong(claims.getSubject());
    }

    /** 距过期剩余秒数（用于滑动续期判断）。 */
    public long remainingSeconds(Claims claims) {
        return (claims.getExpiration().getTime() - System.currentTimeMillis()) / 1000;
    }
}
```

- [ ] **Step 6: 运行测试确认通过**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl common test
```
Expected: BUILD SUCCESS，JwtServiceTest 6 + ResultTest 2 通过。

- [ ] **Step 7: 提交**

Run:
```bash
git add common/pom.xml common/src/main/java/com/nanyong/common/jwt common/src/test/java/com/nanyong/common/jwt
git commit -m "feat(common): add JwtService for dual-token issue/verify"
```

---

## Task 2: user-service 依赖 / 配置 / 建表

**Files:**
- Modify: `user-service/pom.xml`
- Modify: `user-service/src/main/resources/application.yml`
- Create: `user-service/src/main/resources/schema.sql`
- Modify: `user-service/src/main/java/com/nanyong/user/UserApplication.java`
- Create: `user-service/src/main/java/com/nanyong/user/config/AuthConfig.java`

- [ ] **Step 1: 加依赖**

在 `user-service/pom.xml` 的 `<dependencies>` 内，`spring-boot-starter-test` 之前追加：
```xml
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-jdbc</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-data-redis</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.cloud</groupId>
            <artifactId>spring-cloud-starter-openfeign</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.security</groupId>
            <artifactId>spring-security-crypto</artifactId>
        </dependency>
        <dependency>
            <groupId>com.mysql</groupId>
            <artifactId>mysql-connector-j</artifactId>
            <scope>runtime</scope>
        </dependency>
```
并在 `spring-boot-starter-test` 之后追加 H2：
```xml
        <dependency>
            <groupId>com.h2database</groupId>
            <artifactId>h2</artifactId>
            <scope>test</scope>
        </dependency>
```

- [ ] **Step 2: 配 application.yml**

在 `user-service/src/main/resources/application.yml` 的 `spring:` 下追加（与 `application`/`cloud` 同级）：
```yaml
  datasource:
    url: jdbc:mysql://localhost:3307/nanyong?useSSL=false&serverTimezone=UTC&characterEncoding=utf8mb4
    username: root
    password: root123
    driver-class-name: com.mysql.cj.jdbc.Driver
  data:
    redis:
      host: localhost
      port: 6379
  sql:
    init:
      mode: always
      schema-locations: classpath:schema.sql
```
在文件末尾追加 JWT 配置（顶层）：
```yaml
jwt:
  secret: "0123456789abcdef0123456789abcdef0123456789abcdef"
  access-ttl-seconds: 1800
  refresh-ttl-seconds: 604800
  refresh-renew-threshold-seconds: 86400   # 剩余 < 1 天则滑动续期
```

- [ ] **Step 3: 写建表脚本**

Create `user-service/src/main/resources/schema.sql`:
```sql
CREATE TABLE IF NOT EXISTS users (
    id            BIGINT       NOT NULL COMMENT '全局唯一用户 id（来自 id-generator）',
    username      VARCHAR(64)  NOT NULL COMMENT '登录名',
    password_hash VARCHAR(100) NOT NULL COMMENT 'BCrypt 散列',
    nickname      VARCHAR(64)           DEFAULT NULL,
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

- [ ] **Step 4: 启动类开启 Feign**

修改 `user-service/src/main/java/com/nanyong/user/UserApplication.java`：
```java
package com.nanyong.user;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;

@SpringBootApplication
@EnableFeignClients
public class UserApplication {
    public static void main(String[] args) {
        SpringApplication.run(UserApplication.class, args);
    }
}
```

- [ ] **Step 5: 写装配类（Bean + 配置绑定）**

Create `user-service/src/main/java/com/nanyong/user/config/AuthConfig.java`:
```java
package com.nanyong.user.config;

import com.nanyong.common.jwt.JwtService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration
public class AuthConfig {

    @Bean
    public JwtService jwtService(
            @Value("${jwt.secret}") String secret,
            @Value("${jwt.access-ttl-seconds}") long accessTtl,
            @Value("${jwt.refresh-ttl-seconds}") long refreshTtl) {
        return new JwtService(secret, accessTtl, refreshTtl);
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public com.nanyong.user.service.AuthService authService(
            com.nanyong.user.repo.UserRepository users,
            com.nanyong.user.token.RefreshTokenStore refreshStore,
            JwtService jwtService,
            PasswordEncoder passwordEncoder,
            com.nanyong.user.id.UserIdProvider idProvider,
            @Value("${jwt.refresh-ttl-seconds}") long refreshTtl,
            @Value("${jwt.refresh-renew-threshold-seconds}") long renewThreshold) {
        return new com.nanyong.user.service.AuthService(
                users, refreshStore, jwtService, passwordEncoder, idProvider, refreshTtl, renewThreshold);
    }
}
```

- [ ] **Step 6: 编译验证**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl user-service -am compile
```
Expected: BUILD SUCCESS。

- [ ] **Step 7: 提交**

Run:
```bash
git add user-service/pom.xml user-service/src/main/resources/application.yml user-service/src/main/resources/schema.sql user-service/src/main/java/com/nanyong/user/UserApplication.java user-service/src/main/java/com/nanyong/user/config/AuthConfig.java
git commit -m "build(user): add auth deps, datasource/redis/jwt config and users schema"
```

---

## Task 3: User + UserRepository（TDD，H2）

**Files:**
- Create: `user-service/src/main/java/com/nanyong/user/domain/User.java`
- Create: `user-service/src/main/java/com/nanyong/user/repo/UserRepository.java`
- Test: `user-service/src/test/java/com/nanyong/user/repo/JdbcUserRepositoryTest.java`
- Create: `user-service/src/main/java/com/nanyong/user/repo/JdbcUserRepository.java`

- [ ] **Step 1: 写实体与接口**

Create `user-service/src/main/java/com/nanyong/user/domain/User.java`:
```java
package com.nanyong.user.domain;

public record User(long id, String username, String passwordHash, String nickname) {
}
```

Create `user-service/src/main/java/com/nanyong/user/repo/UserRepository.java`:
```java
package com.nanyong.user.repo;

import com.nanyong.user.domain.User;

import java.util.Optional;

public interface UserRepository {
    boolean existsByUsername(String username);
    void save(User user);
    Optional<User> findByUsername(String username);
}
```

- [ ] **Step 2: 写失败的测试**

Create `user-service/src/test/java/com/nanyong/user/repo/JdbcUserRepositoryTest.java`:
```java
package com.nanyong.user.repo;

import com.nanyong.user.domain.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

@JdbcTest
@Import(JdbcUserRepository.class)
@TestPropertySource(properties = "spring.sql.init.mode=never")
class JdbcUserRepositoryTest {

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    JdbcUserRepository repo;

    @BeforeEach
    void setup() {
        jdbc.execute("CREATE TABLE IF NOT EXISTS users (" +
                "id BIGINT PRIMARY KEY, username VARCHAR(64) NOT NULL UNIQUE, " +
                "password_hash VARCHAR(100) NOT NULL, nickname VARCHAR(64), " +
                "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        jdbc.update("DELETE FROM users");
    }

    @Test
    void save_then_find_by_username() {
        repo.save(new User(100L, "alice", "hash1", "Alice"));
        Optional<User> found = repo.findByUsername("alice");
        assertTrue(found.isPresent());
        assertEquals(100L, found.get().id());
        assertEquals("hash1", found.get().passwordHash());
    }

    @Test
    void exists_by_username() {
        assertFalse(repo.existsByUsername("bob"));
        repo.save(new User(101L, "bob", "h", null));
        assertTrue(repo.existsByUsername("bob"));
    }

    @Test
    void find_missing_returns_empty() {
        assertTrue(repo.findByUsername("ghost").isEmpty());
    }
}
```

- [ ] **Step 3: 运行测试确认失败**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl user-service test -Dtest=JdbcUserRepositoryTest
```
Expected: FAIL，`JdbcUserRepository` 不存在。

- [ ] **Step 4: 写实现**

Create `user-service/src/main/java/com/nanyong/user/repo/JdbcUserRepository.java`:
```java
package com.nanyong.user.repo;

import com.nanyong.user.domain.User;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public class JdbcUserRepository implements UserRepository {

    private static final RowMapper<User> MAPPER = (rs, n) -> new User(
            rs.getLong("id"),
            rs.getString("username"),
            rs.getString("password_hash"),
            rs.getString("nickname"));

    private final JdbcTemplate jdbc;

    public JdbcUserRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean existsByUsername(String username) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(1) FROM users WHERE username = ?", Integer.class, username);
        return n != null && n > 0;
    }

    @Override
    public void save(User user) {
        jdbc.update("INSERT INTO users(id, username, password_hash, nickname) VALUES (?,?,?,?)",
                user.id(), user.username(), user.passwordHash(), user.nickname());
    }

    @Override
    public Optional<User> findByUsername(String username) {
        try {
            return Optional.ofNullable(jdbc.queryForObject(
                    "SELECT id, username, password_hash, nickname FROM users WHERE username = ?",
                    MAPPER, username));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }
}
```

- [ ] **Step 5: 运行测试确认通过**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl user-service test -Dtest=JdbcUserRepositoryTest
```
Expected: BUILD SUCCESS，3 tests passed。

- [ ] **Step 6: 提交**

Run:
```bash
git add user-service/src/main/java/com/nanyong/user/domain user-service/src/main/java/com/nanyong/user/repo user-service/src/test/java/com/nanyong/user/repo
git commit -m "feat(user): add User domain and jdbc repository"
```

---

## Task 4: RefreshTokenStore（接口 + Redis 实现）

**Files:**
- Create: `user-service/src/main/java/com/nanyong/user/token/RefreshTokenStore.java`
- Create: `user-service/src/main/java/com/nanyong/user/token/RedisRefreshTokenStore.java`

> 接口的契约在 Task 6 的 AuthService 测试里用内存假实现覆盖；Redis 实现为运行期装配，端到端冒烟时验证。

- [ ] **Step 1: 写接口**

Create `user-service/src/main/java/com/nanyong/user/token/RefreshTokenStore.java`:
```java
package com.nanyong.user.token;

import java.time.Duration;
import java.util.Optional;

/** 每个用户保存一个有效 refresh token（单设备会话）。 */
public interface RefreshTokenStore {
    void save(long userId, String refreshToken, Duration ttl);
    Optional<String> find(long userId);
    void delete(long userId);
}
```

- [ ] **Step 2: 写 Redis 实现**

Create `user-service/src/main/java/com/nanyong/user/token/RedisRefreshTokenStore.java`:
```java
package com.nanyong.user.token;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

@Component
public class RedisRefreshTokenStore implements RefreshTokenStore {

    private static final String KEY_PREFIX = "refresh:";

    private final StringRedisTemplate redis;

    public RedisRefreshTokenStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    private String key(long userId) {
        return KEY_PREFIX + userId;
    }

    @Override
    public void save(long userId, String refreshToken, Duration ttl) {
        redis.opsForValue().set(key(userId), refreshToken, ttl);
    }

    @Override
    public Optional<String> find(long userId) {
        return Optional.ofNullable(redis.opsForValue().get(key(userId)));
    }

    @Override
    public void delete(long userId) {
        redis.delete(key(userId));
    }
}
```

- [ ] **Step 3: 编译验证**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl user-service -am compile
```
Expected: BUILD SUCCESS。

- [ ] **Step 4: 提交**

Run:
```bash
git add user-service/src/main/java/com/nanyong/user/token
git commit -m "feat(user): add refresh token store interface and redis impl"
```

---

## Task 5: UserIdProvider（Feign → id-generator）

**Files:**
- Create: `user-service/src/main/java/com/nanyong/user/id/UserIdProvider.java`
- Create: `user-service/src/main/java/com/nanyong/user/id/IdGeneratorClient.java`
- Create: `user-service/src/main/java/com/nanyong/user/id/FeignUserIdProvider.java`

> 用户 ID 取自 id-generator 的 Snowflake（防泄露用户量）。AuthService 依赖 `UserIdProvider` 接口，测试用假实现，运行期用 Feign。

- [ ] **Step 1: 写接口**

Create `user-service/src/main/java/com/nanyong/user/id/UserIdProvider.java`:
```java
package com.nanyong.user.id;

public interface UserIdProvider {
    long nextUserId();
}
```

- [ ] **Step 2: 写 Feign 客户端**

Create `user-service/src/main/java/com/nanyong/user/id/IdGeneratorClient.java`:
```java
package com.nanyong.user.id;

import com.nanyong.common.api.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;

@FeignClient(name = "id-generator")
public interface IdGeneratorClient {
    @GetMapping("/api/id/snowflake")
    Result<Long> nextSnowflake();
}
```

- [ ] **Step 3: 写适配器**

Create `user-service/src/main/java/com/nanyong/user/id/FeignUserIdProvider.java`:
```java
package com.nanyong.user.id;

import com.nanyong.common.api.Result;
import org.springframework.stereotype.Component;

@Component
public class FeignUserIdProvider implements UserIdProvider {

    private final IdGeneratorClient client;

    public FeignUserIdProvider(IdGeneratorClient client) {
        this.client = client;
    }

    @Override
    public long nextUserId() {
        Result<Long> r = client.nextSnowflake();
        if (r == null || r.getData() == null) {
            throw new IllegalStateException("id-generator returned no id");
        }
        return r.getData();
    }
}
```

- [ ] **Step 4: 编译验证**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl user-service -am compile
```
Expected: BUILD SUCCESS。

- [ ] **Step 5: 提交**

Run:
```bash
git add user-service/src/main/java/com/nanyong/user/id
git commit -m "feat(user): add userId provider backed by id-generator via feign"
```

---

## Task 6: AuthService（TDD，纯单测）

**Files:**
- Create: `user-service/src/main/java/com/nanyong/user/service/TokenPair.java`
- Create: `user-service/src/main/java/com/nanyong/user/service/AuthException.java`
- Test: `user-service/src/test/java/com/nanyong/user/service/AuthServiceTest.java`
- Create: `user-service/src/main/java/com/nanyong/user/service/AuthService.java`

- [ ] **Step 1: 写返回类型与异常**

Create `user-service/src/main/java/com/nanyong/user/service/TokenPair.java`:
```java
package com.nanyong.user.service;

public record TokenPair(String accessToken, String refreshToken) {
}
```

Create `user-service/src/main/java/com/nanyong/user/service/AuthException.java`:
```java
package com.nanyong.user.service;

/** 带业务码的认证异常（401 凭证错误、409 用户名占用等）。 */
public class AuthException extends RuntimeException {
    private final int code;

    public AuthException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
```

- [ ] **Step 2: 写失败的测试**

Create `user-service/src/test/java/com/nanyong/user/service/AuthServiceTest.java`:
```java
package com.nanyong.user.service;

import com.nanyong.common.jwt.JwtService;
import com.nanyong.user.domain.User;
import com.nanyong.user.id.UserIdProvider;
import com.nanyong.user.repo.UserRepository;
import com.nanyong.user.token.RefreshTokenStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class AuthServiceTest {

    // —— 内存假实现 ——
    static class InMemoryUserRepo implements UserRepository {
        final Map<String, User> byName = new HashMap<>();
        public boolean existsByUsername(String u) { return byName.containsKey(u); }
        public void save(User user) { byName.put(user.username(), user); }
        public Optional<User> findByUsername(String u) { return Optional.ofNullable(byName.get(u)); }
    }

    static class InMemoryRefreshStore implements RefreshTokenStore {
        final Map<Long, String> map = new HashMap<>();
        public void save(long id, String t, Duration ttl) { map.put(id, t); }
        public Optional<String> find(long id) { return Optional.ofNullable(map.get(id)); }
        public void delete(long id) { map.remove(id); }
    }

    InMemoryUserRepo users;
    InMemoryRefreshStore store;
    JwtService jwt;
    PasswordEncoder encoder;
    AtomicLong idSeq;
    AuthService auth;

    @BeforeEach
    void setup() {
        users = new InMemoryUserRepo();
        store = new InMemoryRefreshStore();
        jwt = new JwtService("0123456789abcdef0123456789abcdef", 1800, 604800);
        encoder = new BCryptPasswordEncoder();
        idSeq = new AtomicLong(1000);
        UserIdProvider idProvider = idSeq::incrementAndGet;
        auth = new AuthService(users, store, jwt, encoder, idProvider, 604800, 86400);
    }

    @Test
    void register_creates_hashed_user() {
        long id = auth.register("alice", "pw123456");
        assertEquals(1001L, id);
        User u = users.findByUsername("alice").orElseThrow();
        assertNotEquals("pw123456", u.passwordHash(), "密码必须散列存储");
        assertTrue(encoder.matches("pw123456", u.passwordHash()));
    }

    @Test
    void register_duplicate_username_throws_409() {
        auth.register("alice", "pw123456");
        AuthException ex = assertThrows(AuthException.class, () -> auth.register("alice", "other"));
        assertEquals(409, ex.getCode());
    }

    @Test
    void login_returns_tokens_and_stores_refresh() {
        long id = auth.register("alice", "pw123456");
        TokenPair tp = auth.login("alice", "pw123456");
        assertTrue(jwt.isAccessToken(jwt.parse(tp.accessToken())));
        assertEquals(tp.refreshToken(), store.find(id).orElseThrow());
    }

    @Test
    void login_wrong_password_throws_401() {
        auth.register("alice", "pw123456");
        AuthException ex = assertThrows(AuthException.class, () -> auth.login("alice", "wrong"));
        assertEquals(401, ex.getCode());
    }

    @Test
    void login_unknown_user_throws_401() {
        AuthException ex = assertThrows(AuthException.class, () -> auth.login("ghost", "x"));
        assertEquals(401, ex.getCode());
    }

    @Test
    void refresh_returns_new_access_and_keeps_refresh_when_far_from_expiry() {
        long id = auth.register("alice", "pw123456");
        TokenPair login = auth.login("alice", "pw123456");
        TokenPair refreshed = auth.refresh(login.refreshToken());
        assertTrue(jwt.isAccessToken(jwt.parse(refreshed.accessToken())));
        // 远未过期 → refresh 不变
        assertEquals(login.refreshToken(), refreshed.refreshToken());
    }

    @Test
    void refresh_rotates_when_near_expiry() {
        long id = auth.register("alice", "pw123456");
        // refresh 有效期仅 100s，阈值 86400 → 必然 < 阈值 → 滑动续期
        JwtService shortJwt = new JwtService("0123456789abcdef0123456789abcdef", 1800, 100);
        AuthService a2 = new AuthService(users, store, shortJwt, encoder, idSeq::incrementAndGet, 100, 86400);
        TokenPair login = a2.login("alice", "pw123456");
        TokenPair refreshed = a2.refresh(login.refreshToken());
        assertNotEquals(login.refreshToken(), refreshed.refreshToken(), "近过期应换新 refresh");
        assertEquals(refreshed.refreshToken(), store.find(id).orElseThrow());
    }

    @Test
    void refresh_rejects_token_not_in_store() {
        long id = auth.register("alice", "pw123456");
        TokenPair login = auth.login("alice", "pw123456");
        auth.logout(id); // 删掉存储的 refresh
        AuthException ex = assertThrows(AuthException.class, () -> auth.refresh(login.refreshToken()));
        assertEquals(401, ex.getCode());
    }

    @Test
    void refresh_rejects_access_token_used_as_refresh() {
        auth.register("alice", "pw123456");
        TokenPair login = auth.login("alice", "pw123456");
        AuthException ex = assertThrows(AuthException.class, () -> auth.refresh(login.accessToken()));
        assertEquals(401, ex.getCode());
    }

    @Test
    void logout_deletes_refresh() {
        long id = auth.register("alice", "pw123456");
        auth.login("alice", "pw123456");
        auth.logout(id);
        assertTrue(store.find(id).isEmpty());
    }
}
```

- [ ] **Step 3: 运行测试确认失败**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl user-service test -Dtest=AuthServiceTest
```
Expected: FAIL，`AuthService` 不存在。

- [ ] **Step 4: 写实现**

Create `user-service/src/main/java/com/nanyong/user/service/AuthService.java`:
```java
package com.nanyong.user.service;

import com.nanyong.common.jwt.JwtService;
import com.nanyong.user.domain.User;
import com.nanyong.user.id.UserIdProvider;
import com.nanyong.user.repo.UserRepository;
import com.nanyong.user.token.RefreshTokenStore;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;

/** 普通类（非 @Service），由 AuthConfig 以 @Bean + @Value 装配，便于注入配置的 ttl/阈值。 */
public class AuthService {

    private final UserRepository users;
    private final RefreshTokenStore refreshStore;
    private final JwtService jwt;
    private final PasswordEncoder encoder;
    private final UserIdProvider idProvider;
    private final long refreshTtlSeconds;
    private final long renewThresholdSeconds;

    public AuthService(UserRepository users, RefreshTokenStore refreshStore, JwtService jwt,
                       PasswordEncoder encoder, UserIdProvider idProvider,
                       long refreshTtlSeconds, long renewThresholdSeconds) {
        this.users = users;
        this.refreshStore = refreshStore;
        this.jwt = jwt;
        this.encoder = encoder;
        this.idProvider = idProvider;
        this.refreshTtlSeconds = refreshTtlSeconds;
        this.renewThresholdSeconds = renewThresholdSeconds;
    }

    public long register(String username, String rawPassword) {
        if (users.existsByUsername(username)) {
            throw new AuthException(409, "username already taken");
        }
        long userId = idProvider.nextUserId();
        String hash = encoder.encode(rawPassword);
        users.save(new User(userId, username, hash, "用户" + userId));
        return userId;
    }

    public TokenPair login(String username, String rawPassword) {
        User user = users.findByUsername(username)
                .orElseThrow(() -> new AuthException(401, "bad credentials"));
        if (!encoder.matches(rawPassword, user.passwordHash())) {
            throw new AuthException(401, "bad credentials");
        }
        String access = jwt.generateAccessToken(user.id(), user.username());
        String refresh = jwt.generateRefreshToken(user.id());
        refreshStore.save(user.id(), refresh, Duration.ofSeconds(refreshTtlSeconds));
        return new TokenPair(access, refresh);
    }

    public TokenPair refresh(String refreshToken) {
        Claims claims;
        try {
            claims = jwt.parse(refreshToken);
        } catch (JwtException e) {
            throw new AuthException(401, "invalid refresh token");
        }
        if (jwt.isAccessToken(claims)) {
            throw new AuthException(401, "not a refresh token");
        }
        long userId = jwt.getUserId(claims);
        String stored = refreshStore.find(userId)
                .orElseThrow(() -> new AuthException(401, "refresh token revoked"));
        if (!stored.equals(refreshToken)) {
            throw new AuthException(401, "refresh token mismatch");
        }

        String newAccess = jwt.generateAccessToken(userId, claims.get("username", String.class));
        String resultRefresh = refreshToken;
        // 近过期则滑动续期
        if (jwt.remainingSeconds(claims) < renewThresholdSeconds) {
            resultRefresh = jwt.generateRefreshToken(userId);
            refreshStore.save(userId, resultRefresh, Duration.ofSeconds(refreshTtlSeconds));
        }
        return new TokenPair(newAccess, resultRefresh);
    }

    public void logout(long userId) {
        refreshStore.delete(userId);
    }
}
```

> 注：access token 的 `username` claim 在 refresh 续期时从原 refresh 取不到（refresh 不含 username），上面 `claims.get("username")` 对 refresh 为 null。修正：登录时 refresh 也带 username，或 refresh 时回查用户。**采用回查**——见下方修订实现。

- [ ] **Step 5: 修订 refresh 中的 username 来源（回查用户）**

将 `AuthService.refresh` 中
```java
        String newAccess = jwt.generateAccessToken(userId, claims.get("username", String.class));
```
改为（回查用户名，refresh 不携带 username）：
```java
        String username = users.findById(userId)
                .map(User::username)
                .orElseThrow(() -> new AuthException(401, "user not found"));
        String newAccess = jwt.generateAccessToken(userId, username);
```
并在 `UserRepository` 接口与实现、内存假实现中补 `findById`：

`UserRepository.java` 增加：
```java
    java.util.Optional<User> findById(long id);
```
`JdbcUserRepository.java` 增加：
```java
    @Override
    public Optional<User> findById(long id) {
        try {
            return Optional.ofNullable(jdbc.queryForObject(
                    "SELECT id, username, password_hash, nickname FROM users WHERE id = ?",
                    MAPPER, id));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }
```
`AuthServiceTest` 的 `InMemoryUserRepo` 增加：
```java
        public Optional<User> findById(long id) {
            return byName.values().stream().filter(u -> u.id() == id).findFirst();
        }
```

- [ ] **Step 6: 运行测试确认通过**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl user-service test -Dtest=AuthServiceTest
```
Expected: BUILD SUCCESS，全部用例通过。

- [ ] **Step 7: 提交**

Run:
```bash
git add user-service/src/main/java/com/nanyong/user/service user-service/src/main/java/com/nanyong/user/repo user-service/src/test/java/com/nanyong/user/service
git commit -m "feat(user): add AuthService for register/login/refresh(sliding)/logout"
```

---

## Task 7: AuthController + DTO（TDD，web 切片）

**Files:**
- Create: `user-service/src/main/java/com/nanyong/user/web/dto/AuthDtos.java`
- Test: `user-service/src/test/java/com/nanyong/user/web/AuthControllerTest.java`
- Create: `user-service/src/main/java/com/nanyong/user/web/AuthController.java`

- [ ] **Step 1: 写 DTO**

Create `user-service/src/main/java/com/nanyong/user/web/dto/AuthDtos.java`:
```java
package com.nanyong.user.web.dto;

public class AuthDtos {
    public record RegisterRequest(String username, String password) {}
    public record LoginRequest(String username, String password) {}
    public record RefreshRequest(String refreshToken) {}
    public record TokenResponse(String accessToken, String refreshToken) {}
    public record RegisterResponse(long userId) {}
}
```

- [ ] **Step 2: 写失败的 controller 测试**

Create `user-service/src/test/java/com/nanyong/user/web/AuthControllerTest.java`:
```java
package com.nanyong.user.web;

import com.nanyong.user.service.AuthException;
import com.nanyong.user.service.AuthService;
import com.nanyong.user.service.TokenPair;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(AuthController.class)
class AuthControllerTest {

    @Autowired
    MockMvc mockMvc;
    @MockBean
    AuthService authService;

    @Test
    void register_returns_user_id() throws Exception {
        when(authService.register(eq("alice"), eq("pw123456"))).thenReturn(1001L);
        mockMvc.perform(post("/api/users/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"password\":\"pw123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.userId").value(1001));
    }

    @Test
    void login_returns_tokens() throws Exception {
        when(authService.login(eq("alice"), eq("pw123456")))
                .thenReturn(new TokenPair("acc", "ref"));
        mockMvc.perform(post("/api/users/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"password\":\"pw123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").value("acc"))
                .andExpect(jsonPath("$.data.refreshToken").value("ref"));
    }

    @Test
    void login_bad_credentials_returns_code_401() throws Exception {
        when(authService.login(anyString(), anyString()))
                .thenThrow(new AuthException(401, "bad credentials"));
        mockMvc.perform(post("/api/users/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"a\",\"password\":\"b\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(401));
    }

    @Test
    void logout_reads_user_id_header() throws Exception {
        mockMvc.perform(post("/api/users/logout").header("X-User-Id", "1001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        verify(authService).logout(1001L);
    }

    @Test
    void me_returns_user_id_from_header() throws Exception {
        mockMvc.perform(get("/api/users/me").header("X-User-Id", "1001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(1001));
    }
}
```

- [ ] **Step 3: 运行测试确认失败**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl user-service test -Dtest=AuthControllerTest
```
Expected: FAIL，`AuthController` 不存在。

- [ ] **Step 4: 写 controller**

Create `user-service/src/main/java/com/nanyong/user/web/AuthController.java`:
```java
package com.nanyong.user.web;

import com.nanyong.common.api.Result;
import com.nanyong.user.service.AuthException;
import com.nanyong.user.service.AuthService;
import com.nanyong.user.service.TokenPair;
import com.nanyong.user.web.dto.AuthDtos.*;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/users")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    public Result<RegisterResponse> register(@RequestBody RegisterRequest req) {
        try {
            long id = authService.register(req.username(), req.password());
            return Result.ok(new RegisterResponse(id));
        } catch (AuthException e) {
            return Result.fail(e.getCode(), e.getMessage());
        }
    }

    @PostMapping("/login")
    public Result<TokenResponse> login(@RequestBody LoginRequest req) {
        try {
            TokenPair tp = authService.login(req.username(), req.password());
            return Result.ok(new TokenResponse(tp.accessToken(), tp.refreshToken()));
        } catch (AuthException e) {
            return Result.fail(e.getCode(), e.getMessage());
        }
    }

    @PostMapping("/refresh")
    public Result<TokenResponse> refresh(@RequestBody RefreshRequest req) {
        try {
            TokenPair tp = authService.refresh(req.refreshToken());
            return Result.ok(new TokenResponse(tp.accessToken(), tp.refreshToken()));
        } catch (AuthException e) {
            return Result.fail(e.getCode(), e.getMessage());
        }
    }

    @PostMapping("/logout")
    public Result<Void> logout(@RequestHeader("X-User-Id") long userId) {
        authService.logout(userId);
        return Result.ok(null);
    }

    @GetMapping("/me")
    public Result<Map<String, Object>> me(@RequestHeader("X-User-Id") long userId) {
        return Result.ok(Map.of("userId", userId));
    }
}
```

- [ ] **Step 5: 运行测试确认通过**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl user-service test -Dtest=AuthControllerTest
```
Expected: BUILD SUCCESS，5 tests passed。

- [ ] **Step 6: 提交**

Run:
```bash
git add user-service/src/main/java/com/nanyong/user/web user-service/src/test/java/com/nanyong/user/web/AuthControllerTest.java
git commit -m "feat(user): add auth rest endpoints (register/login/refresh/logout/me)"
```

---

## Task 8: 全量构建 + 文档

**Files:**
- Modify: `docs/实现细节.md`、`docs/上手指南.md`、`README.md`、`CLAUDE.md`

- [ ] **Step 1: 全量测试**

Run:
```bash
cd /f/demos/microservice-ai && mvn -B test
```
Expected: 全部 BUILD SUCCESS（common JwtService、user repo/service/controller、id-generator 既有测试）。

- [ ] **Step 2: 更新文档**

- `docs/实现细节.md`：新增 user-service 认证小节（令牌模型、表结构、各组件、接口、测试覆盖）。
- `docs/上手指南.md` 服务表/进度、`README.md` 进度、`CLAUDE.md` 进度：标记 Phase 1c 完成（端到端待 Docker/Redis）。

- [ ] **Step 3: 提交**

Run:
```bash
git add docs/ README.md CLAUDE.md
git commit -m "docs: mark phase 1c user-auth (jwt dual-token) done"
```

---

## 待 Docker/Redis 后补充（不属于本计划）

- 端到端冒烟：起 id-generator + Redis（`--profile cache`），register→login→refresh→logout 全链路。
- **Phase 1d**：网关全局鉴权过滤器（白名单放行 login/register/refresh；校验 access token；注入 `X-User-Id`；401 拦截）。

---

## 自查记录

- **Spec 覆盖**（第十节认证设计）：双令牌 ✅(T1/T6)、access 30min/refresh 7d ✅(配置)、refresh 存 Redis ✅(T4)、滑动续期不轮换 ✅(T6)、下线删 Redis ✅(T6)、BCrypt 散列 ✅(T2/T6)、用户 ID 取自 id-generator ✅(T5)、接口 register/login/refresh/logout/me ✅(T7)。网关校验移交 Phase 1d。
- **占位符扫描**：无 TBD/TODO。Task 6 含一处「先写后修订」的 username 来源修正（T6 Step5），已给出完整改动。
- **类型一致性**：`JwtService(secret,accessTtl,refreshTtl)`、`AuthService(users,refreshStore,jwt,encoder,idProvider,renewThreshold)`、`TokenPair(access,refresh)`、`UserRepository{existsByUsername,save,findByUsername,findById}`、`RefreshTokenStore{save,find,delete}`、`UserIdProvider.nextUserId()` 跨任务一致。
```
