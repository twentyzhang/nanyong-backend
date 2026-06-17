# Phase 1b · id-generator（号段/Leaf-segment 模式）实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 给 `id-generator` 增加号段模式：从 MySQL `leaf_alloc` 表按 `step` 批量取号段，配双 buffer 预加载（消耗到约 10% 时异步取下一段），经 `/api/id/segment?bizTag=` 暴露。

**Architecture:** 分两层——① **缓冲层**（纯内存：`Segment`/`SegmentBuffer`/`SegmentIdService`），通过注入 `SegmentAllocator` 接口取号段，便于用假实现确定性单测；② **存储层** `JdbcSegmentAllocator`（`UPDATE max_id=max_id+step` + `SELECT` 在同一事务里原子取段），用 Testcontainers 起 MySQL 做集成测试。号段模式与 Snowflake 模式并存，各自独立 Controller/Config，互不耦合测试切片。

**Tech Stack:** Java 17、Spring Boot 3.2.4（JDBC、`spring.sql.init`）、MySQL 8、Testcontainers、JUnit5。

> 设计依据：`docs/架构设计与决策记录.md`（I3 id 拆分、I8 端口）；参考 `docs/reference/第04章-唯一ID生成器.md` 4.4 节（Leaf-segment、双 buffer）。
> 前置：基础设施已起（MySQL 宿主端口 **3307**，库 `nanyong`）。Testcontainers 测试需要 Docker 在运行。

---

## 文件结构（本阶段新增/修改）

```
id-generator/
├── pom.xml                                   # +jdbc +mysql +testcontainers
└── src/
    ├── main/
    │   ├── java/com/nanyong/id/
    │   │   ├── segment/SegmentRange.java       # 号段区间值对象
    │   │   ├── segment/Segment.java            # 单个号段（游标+上限）
    │   │   ├── segment/SegmentBuffer.java      # 双 buffer 容器
    │   │   ├── segment/SegmentAllocator.java   # 取号段接口
    │   │   ├── segment/SegmentIdService.java   # 缓冲+预加载核心
    │   │   ├── segment/JdbcSegmentAllocator.java # MySQL 实现
    │   │   ├── config/SegmentConfig.java       # 装配 SegmentIdService
    │   │   └── web/SegmentController.java       # /api/id/segment
    │   └── resources/
    │       ├── application.yml                  # +datasource +sql.init
    │       └── schema.sql                       # leaf_alloc 建表+种子
    └── test/java/com/nanyong/id/
        ├── segment/SegmentIdServiceTest.java        # 缓冲逻辑（假 allocator）
        ├── segment/JdbcSegmentAllocatorContainerTest.java # Testcontainers
        └── web/SegmentControllerTest.java           # web 切片（mock service）
```

---

## Task 1: 依赖与数据源配置 + 建表脚本

**Files:**
- Modify: `id-generator/pom.xml`
- Modify: `id-generator/src/main/resources/application.yml`
- Create: `id-generator/src/main/resources/schema.sql`

- [ ] **Step 1: 加依赖**

在 `id-generator/pom.xml` 的 `<dependencies>` 内、`spring-boot-starter-test` 之前追加：
```xml
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-jdbc</artifactId>
        </dependency>
        <dependency>
            <groupId>com.mysql</groupId>
            <artifactId>mysql-connector-j</artifactId>
            <scope>runtime</scope>
        </dependency>
```
并在 `spring-boot-starter-test` 之后追加 Testcontainers（版本由 Spring Boot BOM 管理）：
```xml
        <dependency>
            <groupId>org.testcontainers</groupId>
            <artifactId>junit-jupiter</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.testcontainers</groupId>
            <artifactId>mysql</artifactId>
            <scope>test</scope>
        </dependency>
```

- [ ] **Step 2: 配数据源 + 启动建表**

在 `id-generator/src/main/resources/application.yml` 的 `spring:` 节点下追加（与 `application`、`cloud` 同级）：
```yaml
  datasource:
    url: jdbc:mysql://localhost:3307/nanyong?useSSL=false&serverTimezone=UTC&characterEncoding=utf8mb4
    username: root
    password: root123
    driver-class-name: com.mysql.cj.jdbc.Driver
  sql:
    init:
      mode: always
      schema-locations: classpath:schema.sql
```

- [ ] **Step 3: 写建表脚本**

Create `id-generator/src/main/resources/schema.sql`:
```sql
CREATE TABLE IF NOT EXISTS leaf_alloc (
    biz_tag     VARCHAR(64)  NOT NULL DEFAULT ''  COMMENT '业务标识',
    max_id      BIGINT       NOT NULL DEFAULT 0   COMMENT '当前已分配的最大 id',
    step        INT          NOT NULL             COMMENT '号段步长',
    description VARCHAR(256)          DEFAULT NULL COMMENT '说明',
    update_time TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (biz_tag)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO leaf_alloc (biz_tag, max_id, step, description)
VALUES ('content', 0, 1000, '内容 id'),
       ('comment', 0, 1000, '评论 id')
ON DUPLICATE KEY UPDATE biz_tag = biz_tag;
```

- [ ] **Step 4: 编译验证**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl id-generator -am compile
```
Expected: BUILD SUCCESS。

- [ ] **Step 5: 提交**

Run:
```bash
git add id-generator/pom.xml id-generator/src/main/resources/application.yml id-generator/src/main/resources/schema.sql
git commit -m "build(id): add jdbc/mysql/testcontainers deps, datasource and leaf_alloc schema"
```

---

## Task 2: 号段值对象（Segment / SegmentRange / SegmentBuffer）

**Files:**
- Create: `id-generator/src/main/java/com/nanyong/id/segment/SegmentRange.java`
- Create: `id-generator/src/main/java/com/nanyong/id/segment/Segment.java`
- Create: `id-generator/src/main/java/com/nanyong/id/segment/SegmentBuffer.java`
- Create: `id-generator/src/main/java/com/nanyong/id/segment/SegmentAllocator.java`

> 这些是简单数据结构，逻辑在 Task 3 测试里被覆盖；本任务不单独写测试。

- [ ] **Step 1: 写 SegmentRange（取号段返回的区间）**

Create `id-generator/src/main/java/com/nanyong/id/segment/SegmentRange.java`:
```java
package com.nanyong.id.segment;

/** 一个号段区间：[start, max] 闭区间，step 为步长。 */
public record SegmentRange(long start, long max, int step) {
}
```

- [ ] **Step 2: 写 Segment（单个号段的游标）**

Create `id-generator/src/main/java/com/nanyong/id/segment/Segment.java`:
```java
package com.nanyong.id.segment;

import java.util.concurrent.atomic.AtomicLong;

/** 单个号段：value 为下一个待发放的 id（含），max 为本段上限（含）。 */
class Segment {
    final AtomicLong value;
    final long max;
    final int step;

    Segment(SegmentRange range) {
        this.value = new AtomicLong(range.start());
        this.max = range.max();
        this.step = range.step();
    }

    /** 剩余可发放数量（用于判断是否触发预加载）。 */
    long idle() {
        return max - value.get() + 1;
    }
}
```

- [ ] **Step 3: 写 SegmentBuffer（双 buffer 容器）**

Create `id-generator/src/main/java/com/nanyong/id/segment/SegmentBuffer.java`:
```java
package com.nanyong.id.segment;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

/** 某个 bizTag 的双 buffer：两个槽轮换，nextReady 表示备用槽已就绪。 */
class SegmentBuffer {
    final String bizTag;
    final Segment[] segments = new Segment[2];
    volatile int currentPos = 0;
    volatile boolean nextReady = false;
    /** 预加载在途标记，避免重复触发。 */
    final AtomicBoolean preloading = new AtomicBoolean(false);
    /** 切换号段时的互斥锁。 */
    final ReentrantLock switchLock = new ReentrantLock();

    SegmentBuffer(String bizTag) {
        this.bizTag = bizTag;
    }

    Segment current() {
        return segments[currentPos];
    }
}
```

- [ ] **Step 4: 写 SegmentAllocator 接口**

Create `id-generator/src/main/java/com/nanyong/id/segment/SegmentAllocator.java`:
```java
package com.nanyong.id.segment;

/** 取下一个号段；实现可为 DB、内存假实现等。 */
public interface SegmentAllocator {
    SegmentRange nextSegment(String bizTag);
}
```

- [ ] **Step 5: 编译验证**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl id-generator -am compile
```
Expected: BUILD SUCCESS。

- [ ] **Step 6: 提交**

Run:
```bash
git add id-generator/src/main/java/com/nanyong/id/segment/SegmentRange.java id-generator/src/main/java/com/nanyong/id/segment/Segment.java id-generator/src/main/java/com/nanyong/id/segment/SegmentBuffer.java id-generator/src/main/java/com/nanyong/id/segment/SegmentAllocator.java
git commit -m "feat(id): add segment value objects and allocator interface"
```

---

## Task 3: 缓冲核心 SegmentIdService（TDD，假 allocator）

**Files:**
- Test: `id-generator/src/test/java/com/nanyong/id/segment/SegmentIdServiceTest.java`
- Create: `id-generator/src/main/java/com/nanyong/id/segment/SegmentIdService.java`

- [ ] **Step 1: 写失败的测试**

Create `id-generator/src/test/java/com/nanyong/id/segment/SegmentIdServiceTest.java`:
```java
package com.nanyong.id.segment;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class SegmentIdServiceTest {

    /** 假 allocator：每个 bizTag 维护自己的 max，按 step 顺序发段，并记录调用次数。 */
    static class FakeAllocator implements SegmentAllocator {
        private final int step;
        private final ConcurrentHashMap<String, Long> max = new ConcurrentHashMap<>();
        final ConcurrentHashMap<String, AtomicInteger> calls = new ConcurrentHashMap<>();

        FakeAllocator(int step) {
            this.step = step;
        }

        @Override
        public synchronized SegmentRange nextSegment(String bizTag) {
            calls.computeIfAbsent(bizTag, t -> new AtomicInteger()).incrementAndGet();
            long start = max.getOrDefault(bizTag, 0L) + 1;
            long newMax = start + step - 1;
            max.put(bizTag, newMax);
            return new SegmentRange(start, newMax, step);
        }

        int callCount(String bizTag) {
            return calls.getOrDefault(bizTag, new AtomicInteger()).get();
        }
    }

    @Test
    void produces_contiguous_increasing_ids_within_a_segment() {
        FakeAllocator alloc = new FakeAllocator(100);
        SegmentIdService svc = new SegmentIdService(alloc, Runnable::run); // 同步预加载，结果确定
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            ids.add(svc.nextId("order"));
        }
        assertEquals(List.of(1L, 2L, 3L, 4L, 5L), ids);
    }

    @Test
    void switches_to_next_segment_seamlessly_across_boundary() {
        FakeAllocator alloc = new FakeAllocator(5); // 段1 [1,5]，段2 [6,10]
        SegmentIdService svc = new SegmentIdService(alloc, Runnable::run);
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            ids.add(svc.nextId("c"));
        }
        // 跨段后 id 连续无缝
        assertEquals(List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L), ids);
        assertTrue(alloc.callCount("c") >= 2, "应至少取过两个号段");
    }

    @Test
    void isolates_ids_per_biz_tag() {
        FakeAllocator alloc = new FakeAllocator(10);
        SegmentIdService svc = new SegmentIdService(alloc, Runnable::run);
        assertEquals(1L, svc.nextId("a"));
        assertEquals(1L, svc.nextId("b")); // 各 bizTag 独立
        assertEquals(2L, svc.nextId("a"));
        assertEquals(2L, svc.nextId("b"));
    }

    @Test
    void triggers_preload_after_consuming_about_ten_percent() {
        FakeAllocator alloc = new FakeAllocator(100); // 段1 [1,100]
        SegmentIdService svc = new SegmentIdService(alloc, Runnable::run);
        // 阈值：剩余 < 0.9*step（即消耗 >10%）触发预加载。step=100 → 消耗到 v=11 时触发
        for (int i = 0; i < 11; i++) {
            svc.nextId("p");
        }
        assertEquals(2, alloc.callCount("p"), "首次初始化 1 次 + 预加载 1 次");
    }

    @Test
    void concurrent_generation_has_no_duplicates() throws InterruptedException {
        FakeAllocator alloc = new FakeAllocator(50);
        ExecutorService preload = Executors.newSingleThreadExecutor();
        SegmentIdService svc = new SegmentIdService(alloc, preload);

        int threads = 16, perThread = 2000;
        Set<Long> all = ConcurrentHashMap.newKeySet();
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        for (int t = 0; t < threads; t++) {
            pool.submit(() -> {
                try {
                    start.await();
                    for (int i = 0; i < perThread; i++) {
                        all.add(svc.nextId("hot"));
                    }
                } catch (InterruptedException ignored) {
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        done.await();
        pool.shutdown();
        preload.shutdown();
        assertEquals(threads * perThread, all.size(), "并发取号不应有重复");
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl id-generator test -Dtest=SegmentIdServiceTest
```
Expected: FAIL，编译错误 `SegmentIdService` 不存在。

- [ ] **Step 3: 写实现**

Create `id-generator/src/main/java/com/nanyong/id/segment/SegmentIdService.java`:
```java
package com.nanyong.id.segment;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/**
 * 号段缓冲 + 双 buffer 预加载。
 * 热路径用 AtomicLong 无锁自增；切换/加载走锁；消耗到约 10% 时异步预加载下一段。
 */
public class SegmentIdService {

    /** 剩余低于 step 的该比例时预加载（Leaf 风格：idle < 0.9*step 即消耗>10%）。 */
    private static final double PRELOAD_FACTOR = 0.9;

    private final SegmentAllocator allocator;
    private final Executor preloadExecutor;
    private final ConcurrentHashMap<String, SegmentBuffer> buffers = new ConcurrentHashMap<>();

    public SegmentIdService(SegmentAllocator allocator, Executor preloadExecutor) {
        this.allocator = allocator;
        this.preloadExecutor = preloadExecutor;
    }

    public long nextId(String bizTag) {
        SegmentBuffer buffer = buffers.computeIfAbsent(bizTag, this::initBuffer);
        for (int attempt = 0; attempt < 5; attempt++) {
            Segment current = buffer.current();
            long v = current.value.getAndIncrement();
            if (v <= current.max) {
                maybePreload(buffer, current, v);
                return v;
            }
            switchOrLoad(buffer);
        }
        throw new IllegalStateException("failed to allocate id for bizTag=" + bizTag);
    }

    private SegmentBuffer initBuffer(String bizTag) {
        SegmentBuffer buffer = new SegmentBuffer(bizTag);
        buffer.segments[0] = new Segment(allocator.nextSegment(bizTag));
        return buffer;
    }

    /** 消耗过 10% 且备用槽未就绪时，异步取下一段填入备用槽。 */
    private void maybePreload(SegmentBuffer buffer, Segment current, long v) {
        if (buffer.nextReady) {
            return;
        }
        if ((current.max - v) >= PRELOAD_FACTOR * current.step) {
            return; // 还没消耗到 10%
        }
        if (!buffer.preloading.compareAndSet(false, true)) {
            return; // 已有预加载在途
        }
        int targetSlot = 1 - buffer.currentPos;
        preloadExecutor.execute(() -> {
            try {
                buffer.segments[targetSlot] = new Segment(allocator.nextSegment(buffer.bizTag));
                buffer.nextReady = true;
            } finally {
                buffer.preloading.set(false);
            }
        });
    }

    /** 当前段用尽：切到已就绪的备用槽；若未就绪则同步加载后切换。 */
    private void switchOrLoad(SegmentBuffer buffer) {
        buffer.switchLock.lock();
        try {
            Segment current = buffer.current();
            if (current.value.get() <= current.max) {
                return; // 其他线程已切换，当前段仍可用
            }
            if (buffer.nextReady) {
                buffer.currentPos = 1 - buffer.currentPos;
                buffer.nextReady = false;
            } else {
                int targetSlot = 1 - buffer.currentPos;
                buffer.segments[targetSlot] = new Segment(allocator.nextSegment(buffer.bizTag));
                buffer.currentPos = targetSlot;
            }
        } finally {
            buffer.switchLock.unlock();
        }
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl id-generator test -Dtest=SegmentIdServiceTest
```
Expected: BUILD SUCCESS，5 tests passed。

- [ ] **Step 5: 提交**

Run:
```bash
git add id-generator/src/main/java/com/nanyong/id/segment/SegmentIdService.java id-generator/src/test/java/com/nanyong/id/segment/SegmentIdServiceTest.java
git commit -m "feat(id): add buffered segment id service with double-buffer preload"
```

---

## Task 4: JdbcSegmentAllocator（TDD，Testcontainers）

**Files:**
- Test: `id-generator/src/test/java/com/nanyong/id/segment/JdbcSegmentAllocatorContainerTest.java`
- Create: `id-generator/src/main/java/com/nanyong/id/segment/JdbcSegmentAllocator.java`

> 该测试用 Testcontainers 起独立 MySQL 容器，**需要 Docker 在运行**。命名为 `...ContainerTest` 以便 `mvn test` 执行。

- [ ] **Step 1: 写失败的集成测试**

Create `id-generator/src/test/java/com/nanyong/id/segment/JdbcSegmentAllocatorContainerTest.java`:
```java
package com.nanyong.id.segment;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.junit.jupiter.api.Assertions.*;

@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JdbcSegmentAllocator.class)
@Testcontainers
class JdbcSegmentAllocatorContainerTest {

    @Container
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0").withDatabaseName("nanyong");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
    }

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    JdbcSegmentAllocator allocator;

    @BeforeEach
    void setup() {
        jdbc.execute("CREATE TABLE IF NOT EXISTS leaf_alloc (" +
                "biz_tag VARCHAR(64) NOT NULL DEFAULT '', max_id BIGINT NOT NULL DEFAULT 0, " +
                "step INT NOT NULL, description VARCHAR(256), " +
                "update_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP, " +
                "PRIMARY KEY(biz_tag))");
        jdbc.update("DELETE FROM leaf_alloc");
        jdbc.update("INSERT INTO leaf_alloc(biz_tag, max_id, step) VALUES ('test', 0, 100)");
    }

    @Test
    void next_segment_advances_max_id_by_step() {
        SegmentRange r1 = allocator.nextSegment("test");
        assertEquals(1, r1.start());
        assertEquals(100, r1.max());
        assertEquals(100, r1.step());

        SegmentRange r2 = allocator.nextSegment("test");
        assertEquals(101, r2.start());
        assertEquals(200, r2.max());
    }

    @Test
    void unknown_biz_tag_throws() {
        assertThrows(IllegalArgumentException.class, () -> allocator.nextSegment("nope"));
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl id-generator test -Dtest=JdbcSegmentAllocatorContainerTest
```
Expected: FAIL，编译错误 `JdbcSegmentAllocator` 不存在。

- [ ] **Step 3: 写实现**

Create `id-generator/src/main/java/com/nanyong/id/segment/JdbcSegmentAllocator.java`:
```java
package com.nanyong.id.segment;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 从 leaf_alloc 表原子取号段：先 UPDATE 推进 max_id，再 SELECT 读回区间。 */
@Component
public class JdbcSegmentAllocator implements SegmentAllocator {

    private final JdbcTemplate jdbc;

    public JdbcSegmentAllocator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public SegmentRange nextSegment(String bizTag) {
        int updated = jdbc.update(
                "UPDATE leaf_alloc SET max_id = max_id + step WHERE biz_tag = ?", bizTag);
        if (updated == 0) {
            throw new IllegalArgumentException("unknown bizTag: " + bizTag);
        }
        return jdbc.queryForObject(
                "SELECT max_id, step FROM leaf_alloc WHERE biz_tag = ?",
                (rs, rowNum) -> {
                    long newMax = rs.getLong("max_id");
                    int step = rs.getInt("step");
                    return new SegmentRange(newMax - step + 1, newMax, step);
                },
                bizTag);
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl id-generator test -Dtest=JdbcSegmentAllocatorContainerTest
```
Expected: BUILD SUCCESS，2 tests passed（首次会拉/启 MySQL 容器，稍慢）。

- [ ] **Step 5: 提交**

Run:
```bash
git add id-generator/src/main/java/com/nanyong/id/segment/JdbcSegmentAllocator.java id-generator/src/test/java/com/nanyong/id/segment/JdbcSegmentAllocatorContainerTest.java
git commit -m "feat(id): add jdbc segment allocator with testcontainers integration test"
```

---

## Task 5: 装配 + REST 接口（TDD，web 切片 mock）

**Files:**
- Create: `id-generator/src/main/java/com/nanyong/id/config/SegmentConfig.java`
- Test: `id-generator/src/test/java/com/nanyong/id/web/SegmentControllerTest.java`
- Create: `id-generator/src/main/java/com/nanyong/id/web/SegmentController.java`

- [ ] **Step 1: 写装配类**

Create `id-generator/src/main/java/com/nanyong/id/config/SegmentConfig.java`:
```java
package com.nanyong.id.config;

import com.nanyong.id.segment.SegmentAllocator;
import com.nanyong.id.segment.SegmentIdService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

@Configuration
public class SegmentConfig {

    @Bean
    public SegmentIdService segmentIdService(SegmentAllocator allocator) {
        Executor preload = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "segment-preload");
            t.setDaemon(true);
            return t;
        });
        return new SegmentIdService(allocator, preload);
    }
}
```

- [ ] **Step 2: 写失败的 controller 测试**

Create `id-generator/src/test/java/com/nanyong/id/web/SegmentControllerTest.java`:
```java
package com.nanyong.id.web;

import com.nanyong.id.segment.SegmentIdService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(SegmentController.class)
class SegmentControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private SegmentIdService segmentIdService;

    @Test
    void returns_id_for_biz_tag() throws Exception {
        when(segmentIdService.nextId(eq("content"))).thenReturn(42L);
        mockMvc.perform(get("/api/id/segment").param("bizTag", "content"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data").value(42));
    }

    @Test
    void unknown_biz_tag_returns_400() throws Exception {
        when(segmentIdService.nextId(eq("nope")))
                .thenThrow(new IllegalArgumentException("unknown bizTag: nope"));
        mockMvc.perform(get("/api/id/segment").param("bizTag", "nope"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));
    }
}
```

- [ ] **Step 3: 运行测试确认失败**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl id-generator test -Dtest=SegmentControllerTest
```
Expected: FAIL，编译错误 `SegmentController` 不存在。

- [ ] **Step 4: 写 controller**

Create `id-generator/src/main/java/com/nanyong/id/web/SegmentController.java`:
```java
package com.nanyong.id.web;

import com.nanyong.common.api.Result;
import com.nanyong.id.segment.SegmentIdService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/id")
public class SegmentController {

    private final SegmentIdService segmentIdService;

    public SegmentController(SegmentIdService segmentIdService) {
        this.segmentIdService = segmentIdService;
    }

    @GetMapping("/segment")
    public Result<Long> segment(@RequestParam String bizTag) {
        try {
            return Result.ok(segmentIdService.nextId(bizTag));
        } catch (IllegalArgumentException e) {
            return Result.fail(400, e.getMessage());
        }
    }
}
```

- [ ] **Step 5: 运行测试确认通过**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl id-generator test -Dtest=SegmentControllerTest
```
Expected: BUILD SUCCESS，2 tests passed。

- [ ] **Step 6: 提交**

Run:
```bash
git add id-generator/src/main/java/com/nanyong/id/config/SegmentConfig.java id-generator/src/main/java/com/nanyong/id/web/SegmentController.java id-generator/src/test/java/com/nanyong/id/web/SegmentControllerTest.java
git commit -m "feat(id): wire segment service and expose /api/id/segment endpoint"
```

---

## Task 6: 全量构建 + 端到端冒烟 + 文档

**Files:**
- Modify: `docs/实现细节.md`、`docs/上手指南.md`、`README.md`、`CLAUDE.md`

- [ ] **Step 1: 全量测试**

Run:
```bash
cd /f/demos/microservice-ai && mvn -B test
```
Expected: 全部 BUILD SUCCESS（含 Testcontainers 的号段集成测试）。

- [ ] **Step 2: 重启 id-generator 并冒烟**

先停掉旧的 id-generator 进程，再：
```bash
cd /f/demos/microservice-ai && mvn -q -DskipTests install
# 另起终端跑 id-generator（连 MySQL@3307，启动建表）
mvn -pl id-generator spring-boot:run
```
冒烟（注意绕过代理）：
```bash
curl --noproxy '*' "http://localhost:8002/api/id/segment?bizTag=content"
# 期望: {"code":0,"message":"ok","data":1}
curl --noproxy '*' "http://localhost:8080/api/id/segment?bizTag=content"
# 经网关同样可用，data 递增
```

- [ ] **Step 3: 更新文档**

- `docs/实现细节.md`：在 id-generator 节追加「号段模式」小节（leaf_alloc 表、双 buffer、预加载阈值 idle<0.9*step、`/api/id/segment` 接口、Jdbc 取段 SQL）。
- `docs/上手指南.md`、`README.md`、`CLAUDE.md`「当前进度」：把 Phase 1b 标记为 ✅。

- [ ] **Step 4: 提交**

Run:
```bash
git add docs/ README.md CLAUDE.md
git commit -m "docs: mark phase 1b segment id mode done"
```

---

## 自查记录

- **Spec 覆盖**：号段表 `leaf_alloc` ✅(T1)、`UPDATE+SELECT` 取段 ✅(T4)、双 buffer 预加载（idle<0.9*step 异步取下段）✅(T3)、REST `/api/id/segment` ✅(T5)、Testcontainers 集成测试 ✅(T4)。
- **占位符扫描**：无 TBD/TODO，代码步骤均含完整代码。
- **类型一致性**：`SegmentRange(start,max,step)`、`SegmentAllocator.nextSegment(String):SegmentRange`、`SegmentIdService(SegmentAllocator, Executor).nextId(String):long` 在 T2/T3/T4/T5 调用一致；与 Snowflake 模式（IdConfig/IdController）解耦，各自 web 切片测试互不影响。
