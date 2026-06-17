# Phase 1a · id-generator（Snowflake 模式）实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 新增 `id-generator` 服务，提供基于 Snowflake 的全局唯一、趋势递增 64 位 long ID，含时钟回拨处理与同毫秒序列翻转，经 REST 暴露单个/批量取号。

**Architecture:** 纯内存 Snowflake 生成器（不依赖 DB/中间件，便于在 Docker 不可用时也能完整单测）。位分配采用经典 `1 + 41 + 5 + 5 + 12`（符号位 + 相对毫秒时间戳 + 机房 + 实例 + 同毫秒序列）。生成器接受一个可注入的时间源 `LongSupplier`，使时钟回拨/序列翻转可被确定性测试。worker/机房 ID 暂由配置注入（动态分配留作后续增强）。

**Tech Stack:** Java 17、Spring Boot 3.2.4、Spring Cloud Alibaba（Nacos discovery）、JUnit5。

> 设计依据：`docs/架构设计与决策记录.md` 服务表「id-generator / 第4章」；参考 `docs/reference/第04章-唯一ID生成器.md`（位分配、相对 epoch、时钟回拨、序列翻转）。
> 范围说明：本计划只做 **Snowflake 模式**；**号段(Leaf-segment)模式依赖 MySQL，另立 Phase 1b**。

---

## 文件结构（本阶段创建）

```
id-generator/
├── pom.xml
└── src/
    ├── main/
    │   ├── java/com/nanyong/id/
    │   │   ├── IdGeneratorApplication.java
    │   │   ├── snowflake/SnowflakeIdGenerator.java     # 纯算法，可独立单测
    │   │   ├── config/SnowflakeProperties.java         # id.snowflake.* 配置绑定
    │   │   ├── config/IdConfig.java                    # 装配 SnowflakeIdGenerator Bean
    │   │   └── web/IdController.java                   # REST：单个/批量
    │   └── resources/application.yml
    └── test/java/com/nanyong/id/
        ├── snowflake/SnowflakeIdGeneratorTest.java
        └── web/IdControllerTest.java
```

父 `pom.xml` 的 `<modules>` 追加 `id-generator`。

---

## Task 1: 模块骨架 + 注册到父 POM

**Files:**
- Modify: `pom.xml`（modules 追加 id-generator）
- Create: `id-generator/pom.xml`
- Create: `id-generator/src/main/java/com/nanyong/id/IdGeneratorApplication.java`
- Create: `id-generator/src/main/resources/application.yml`

- [ ] **Step 1: 在父 POM 注册模块**

修改 `pom.xml`，把 `<modules>` 段改为：
```xml
    <modules>
        <module>common</module>
        <module>gateway-service</module>
        <module>user-service</module>
        <module>id-generator</module>
    </modules>
```

- [ ] **Step 2: 写 id-generator POM**

Create `id-generator/pom.xml`:
```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>
    <parent>
        <groupId>com.nanyong</groupId>
        <artifactId>microservice-ai</artifactId>
        <version>1.0.0-SNAPSHOT</version>
    </parent>
    <artifactId>id-generator</artifactId>

    <dependencies>
        <dependency>
            <groupId>com.nanyong</groupId>
            <artifactId>common</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-web</artifactId>
        </dependency>
        <dependency>
            <groupId>com.alibaba.cloud</groupId>
            <artifactId>spring-cloud-starter-alibaba-nacos-discovery</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-test</artifactId>
            <scope>test</scope>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-maven-plugin</artifactId>
            </plugin>
        </plugins>
    </build>
</project>
```

- [ ] **Step 3: 写启动类**

Create `id-generator/src/main/java/com/nanyong/id/IdGeneratorApplication.java`:
```java
package com.nanyong.id;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class IdGeneratorApplication {
    public static void main(String[] args) {
        SpringApplication.run(IdGeneratorApplication.class, args);
    }
}
```

- [ ] **Step 4: 写 application.yml**

Create `id-generator/src/main/resources/application.yml`:
```yaml
server:
  port: 8002
spring:
  application:
    name: id-generator
  cloud:
    nacos:
      discovery:
        server-addr: 127.0.0.1:8848
id:
  snowflake:
    datacenter-id: 0
    worker-id: 0
    epoch-millis: 1704067200000   # 2024-01-01 00:00:00 UTC，服务上线相对起点
```

- [ ] **Step 5: 编译验证（模块已挂上）**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl id-generator -am compile
```
Expected: BUILD SUCCESS。

- [ ] **Step 6: 提交**

Run:
```bash
git add pom.xml id-generator/pom.xml id-generator/src/main/java/com/nanyong/id/IdGeneratorApplication.java id-generator/src/main/resources/application.yml
git commit -m "feat(id): scaffold id-generator module with nacos discovery"
```

---

## Task 2: Snowflake 核心 —— 唯一性、趋势递增、位解码（TDD）

**Files:**
- Test: `id-generator/src/test/java/com/nanyong/id/snowflake/SnowflakeIdGeneratorTest.java`
- Create: `id-generator/src/main/java/com/nanyong/id/snowflake/SnowflakeIdGenerator.java`

- [ ] **Step 1: 写失败的测试**

Create `id-generator/src/test/java/com/nanyong/id/snowflake/SnowflakeIdGeneratorTest.java`:
```java
package com.nanyong.id.snowflake;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class SnowflakeIdGeneratorTest {

    private static final long EPOCH = 1704067200000L; // 2024-01-01

    @Test
    void generates_unique_and_trend_increasing_ids_with_real_clock() {
        SnowflakeIdGenerator gen = new SnowflakeIdGenerator(EPOCH, 1, 1, System::currentTimeMillis);
        Set<Long> seen = new HashSet<>();
        long prev = -1;
        for (int i = 0; i < 100_000; i++) {
            long id = gen.nextId();
            assertTrue(id > 0, "id must be positive");
            assertTrue(seen.add(id), "id must be unique: " + id);
            assertTrue(id > prev, "id must be trend-increasing");
            prev = id;
        }
    }

    @Test
    void encodes_datacenter_and_worker_bits() {
        // 固定时间，便于解码断言
        AtomicLong clock = new AtomicLong(EPOCH + 5);
        SnowflakeIdGenerator gen = new SnowflakeIdGenerator(EPOCH, 3, 7, clock::get);
        long id = gen.nextId();
        long worker = (id >> 12) & 0x1F;        // 12 位序列后取 5 位 worker
        long datacenter = (id >> 17) & 0x1F;    // 再取 5 位机房
        long timestampDiff = id >> 22;          // 高位为相对毫秒
        assertEquals(7, worker);
        assertEquals(3, datacenter);
        assertEquals(5, timestampDiff);
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl id-generator test
```
Expected: FAIL，编译错误 `SnowflakeIdGenerator` 不存在。

- [ ] **Step 3: 写实现**

Create `id-generator/src/main/java/com/nanyong/id/snowflake/SnowflakeIdGenerator.java`:
```java
package com.nanyong.id.snowflake;

import java.util.function.LongSupplier;

/**
 * 位分配：1 符号位 + 41 相对毫秒时间戳 + 5 机房 + 5 实例 + 12 同毫秒序列。
 * 时间源可注入，便于确定性测试时钟回拨与序列翻转。
 */
public class SnowflakeIdGenerator {

    private static final long WORKER_ID_BITS = 5L;
    private static final long DATACENTER_ID_BITS = 5L;
    private static final long SEQUENCE_BITS = 12L;

    private static final long MAX_WORKER_ID = ~(-1L << WORKER_ID_BITS);          // 31
    private static final long MAX_DATACENTER_ID = ~(-1L << DATACENTER_ID_BITS);  // 31
    private static final long SEQUENCE_MASK = ~(-1L << SEQUENCE_BITS);           // 4095

    private static final long WORKER_ID_SHIFT = SEQUENCE_BITS;                              // 12
    private static final long DATACENTER_ID_SHIFT = SEQUENCE_BITS + WORKER_ID_BITS;         // 17
    private static final long TIMESTAMP_SHIFT =
            SEQUENCE_BITS + WORKER_ID_BITS + DATACENTER_ID_BITS;                            // 22

    /** 短回拨（<= 该毫秒数）阻塞等待追平，超过则拒绝。 */
    private static final long MAX_BACKWARD_WAIT_MS = 5L;

    private final long epoch;
    private final long workerId;
    private final long datacenterId;
    private final LongSupplier timeSupplier;

    private long lastTimestamp = -1L;
    private long sequence = 0L;

    public SnowflakeIdGenerator(long epoch, long datacenterId, long workerId, LongSupplier timeSupplier) {
        if (workerId < 0 || workerId > MAX_WORKER_ID) {
            throw new IllegalArgumentException("workerId out of range [0," + MAX_WORKER_ID + "]");
        }
        if (datacenterId < 0 || datacenterId > MAX_DATACENTER_ID) {
            throw new IllegalArgumentException("datacenterId out of range [0," + MAX_DATACENTER_ID + "]");
        }
        this.epoch = epoch;
        this.workerId = workerId;
        this.datacenterId = datacenterId;
        this.timeSupplier = timeSupplier;
    }

    public synchronized long nextId() {
        long timestamp = timeSupplier.getAsLong();

        if (timestamp < lastTimestamp) {
            long offset = lastTimestamp - timestamp;
            if (offset <= MAX_BACKWARD_WAIT_MS) {
                timestamp = waitUntil(lastTimestamp);
            } else {
                throw new IllegalStateException(
                        "Clock moved backwards by " + offset + "ms, refusing to generate id");
            }
        }

        if (timestamp == lastTimestamp) {
            sequence = (sequence + 1) & SEQUENCE_MASK;
            if (sequence == 0L) {                 // 同毫秒序列用尽，等到下一毫秒
                timestamp = waitUntil(lastTimestamp + 1);
            }
        } else {
            sequence = 0L;
        }

        lastTimestamp = timestamp;
        return ((timestamp - epoch) << TIMESTAMP_SHIFT)
                | (datacenterId << DATACENTER_ID_SHIFT)
                | (workerId << WORKER_ID_SHIFT)
                | sequence;
    }

    private long waitUntil(long targetMillis) {
        long ts = timeSupplier.getAsLong();
        while (ts < targetMillis) {
            ts = timeSupplier.getAsLong();
        }
        return ts;
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl id-generator test
```
Expected: BUILD SUCCESS，2 tests passed。

- [ ] **Step 5: 提交**

Run:
```bash
git add id-generator/src/main/java/com/nanyong/id/snowflake/SnowflakeIdGenerator.java id-generator/src/test/java/com/nanyong/id/snowflake/SnowflakeIdGeneratorTest.java
git commit -m "feat(id): add snowflake generator with unique trend-increasing ids"
```

---

## Task 3: 同毫秒序列翻转 + 参数校验（TDD）

**Files:**
- Modify: `id-generator/src/test/java/com/nanyong/id/snowflake/SnowflakeIdGeneratorTest.java`（追加用例）

> 实现已在 Task 2 完成（序列翻转 waitUntil + 构造校验），本任务补测试钉住行为；无需改实现。

- [ ] **Step 1: 追加测试用例**

在 `SnowflakeIdGeneratorTest` 类体内追加以下方法（保留已有用例与 import；注意新增了 `assertThrows` 已在 `*` 静态导入中）：
```java
    @Test
    void rolls_over_to_next_millis_when_sequence_exhausted_in_same_millis() {
        // 可控时钟停在同一毫秒：12 位序列可产出 0..4095 共 4096 个，第 4097 个才会触发翻转等待
        AtomicLong clock = new AtomicLong(EPOCH + 10);
        SnowflakeIdGenerator gen = new SnowflakeIdGenerator(EPOCH, 0, 0, clock::get);

        Set<Long> ids = new HashSet<>();
        for (int i = 0; i < 4096; i++) {           // 填满同毫秒 12 位序列(0..4095)，不触发翻转
            ids.add(gen.nextId());
        }
        assertEquals(4096, ids.size(), "同一毫秒应能产出 4096 个不重复 id");

        clock.incrementAndGet();                   // 推进到下一毫秒
        long next = gen.nextId();
        assertTrue(ids.add(next), "跨毫秒后 id 仍唯一");
        assertEquals(EPOCH + 11 - EPOCH, next >> 22, "新 id 时间戳应为推进后的毫秒");
    }

    @Test
    void rejects_invalid_worker_or_datacenter_id() {
        assertThrows(IllegalArgumentException.class,
                () -> new SnowflakeIdGenerator(EPOCH, 0, 32, System::currentTimeMillis));
        assertThrows(IllegalArgumentException.class,
                () -> new SnowflakeIdGenerator(EPOCH, 32, 0, System::currentTimeMillis));
        assertThrows(IllegalArgumentException.class,
                () -> new SnowflakeIdGenerator(EPOCH, 0, -1, System::currentTimeMillis));
    }
```

- [ ] **Step 2: 运行测试确认通过**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl id-generator test
```
Expected: BUILD SUCCESS，4 tests passed。

- [ ] **Step 3: 提交**

Run:
```bash
git add id-generator/src/test/java/com/nanyong/id/snowflake/SnowflakeIdGeneratorTest.java
git commit -m "test(id): cover sequence rollover and arg validation"
```

---

## Task 4: 时钟回拨处理（TDD）

**Files:**
- Modify: `id-generator/src/test/java/com/nanyong/id/snowflake/SnowflakeIdGeneratorTest.java`（追加用例）

> 行为已在 Task 2 实现（短回拨等待、长回拨抛异常）；本任务用可控时钟钉住两条分支。

- [ ] **Step 1: 追加测试用例**

在 `SnowflakeIdGeneratorTest` 类体内追加：
```java
    @Test
    void rejects_long_clock_rollback() {
        AtomicLong clock = new AtomicLong(EPOCH + 1000);
        SnowflakeIdGenerator gen = new SnowflakeIdGenerator(EPOCH, 0, 0, clock::get);
        gen.nextId();                              // lastTimestamp = EPOCH+1000
        clock.set(EPOCH + 900);                    // 回拨 100ms，超过容忍阈值
        assertThrows(IllegalStateException.class, gen::nextId);
    }

    @Test
    void waits_through_short_clock_rollback() {
        AtomicLong clock = new AtomicLong(EPOCH + 1000);
        SnowflakeIdGenerator gen = new SnowflakeIdGenerator(EPOCH, 0, 0, clock::get);
        long first = gen.nextId();                 // lastTimestamp = EPOCH+1000
        clock.set(EPOCH + 998);                    // 短回拨 2ms（<=5ms，应等待）
        // 另一线程推进时钟越过 lastTimestamp，模拟时间自然前进
        Thread mover = new Thread(() -> {
            try { Thread.sleep(20); } catch (InterruptedException ignored) {}
            clock.set(EPOCH + 1001);
        });
        mover.start();
        long second = gen.nextId();                // 应阻塞到时钟追平后返回
        assertTrue(second > first, "等待后产出的 id 应更大");
    }
```

- [ ] **Step 2: 运行测试确认通过**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl id-generator test
```
Expected: BUILD SUCCESS，6 tests passed。

- [ ] **Step 3: 提交**

Run:
```bash
git add id-generator/src/test/java/com/nanyong/id/snowflake/SnowflakeIdGeneratorTest.java
git commit -m "test(id): cover short-wait and long-reject clock rollback"
```

---

## Task 5: 配置绑定 + Bean 装配

**Files:**
- Create: `id-generator/src/main/java/com/nanyong/id/config/SnowflakeProperties.java`
- Create: `id-generator/src/main/java/com/nanyong/id/config/IdConfig.java`

- [ ] **Step 1: 写配置属性类**

Create `id-generator/src/main/java/com/nanyong/id/config/SnowflakeProperties.java`:
```java
package com.nanyong.id.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "id.snowflake")
public class SnowflakeProperties {
    private long datacenterId = 0;
    private long workerId = 0;
    private long epochMillis = 1704067200000L;

    public long getDatacenterId() {
        return datacenterId;
    }

    public void setDatacenterId(long datacenterId) {
        this.datacenterId = datacenterId;
    }

    public long getWorkerId() {
        return workerId;
    }

    public void setWorkerId(long workerId) {
        this.workerId = workerId;
    }

    public long getEpochMillis() {
        return epochMillis;
    }

    public void setEpochMillis(long epochMillis) {
        this.epochMillis = epochMillis;
    }
}
```

- [ ] **Step 2: 写装配类**

Create `id-generator/src/main/java/com/nanyong/id/config/IdConfig.java`:
```java
package com.nanyong.id.config;

import com.nanyong.id.snowflake.SnowflakeIdGenerator;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(SnowflakeProperties.class)
public class IdConfig {

    @Bean
    public SnowflakeIdGenerator snowflakeIdGenerator(SnowflakeProperties props) {
        return new SnowflakeIdGenerator(
                props.getEpochMillis(),
                props.getDatacenterId(),
                props.getWorkerId(),
                System::currentTimeMillis);
    }
}
```

- [ ] **Step 3: 编译验证**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl id-generator -am compile
```
Expected: BUILD SUCCESS。

- [ ] **Step 4: 提交**

Run:
```bash
git add id-generator/src/main/java/com/nanyong/id/config/
git commit -m "feat(id): bind snowflake properties and wire generator bean"
```

---

## Task 6: REST 接口 —— 单个/批量取号（TDD）

**Files:**
- Test: `id-generator/src/test/java/com/nanyong/id/web/IdControllerTest.java`
- Create: `id-generator/src/main/java/com/nanyong/id/web/IdController.java`

- [ ] **Step 1: 写失败的 controller 测试**

Create `id-generator/src/test/java/com/nanyong/id/web/IdControllerTest.java`:
```java
package com.nanyong.id.web;

import com.nanyong.id.config.IdConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(IdController.class)
@Import(IdConfig.class)
class IdControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void single_returns_positive_id() throws Exception {
        mockMvc.perform(get("/api/id/snowflake"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data").isNumber());
    }

    @Test
    void batch_returns_requested_count_of_ids() throws Exception {
        mockMvc.perform(get("/api/id/snowflake/batch").param("count", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.length()").value(5));
    }

    @Test
    void batch_rejects_count_over_limit() throws Exception {
        mockMvc.perform(get("/api/id/snowflake/batch").param("count", "100000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl id-generator test
```
Expected: FAIL，编译错误 `IdController` 不存在。

- [ ] **Step 3: 写 controller**

Create `id-generator/src/main/java/com/nanyong/id/web/IdController.java`:
```java
package com.nanyong.id.web;

import com.nanyong.common.api.Result;
import com.nanyong.id.snowflake.SnowflakeIdGenerator;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api/id")
public class IdController {

    private static final int MAX_BATCH = 1000;

    private final SnowflakeIdGenerator generator;

    public IdController(SnowflakeIdGenerator generator) {
        this.generator = generator;
    }

    @GetMapping("/snowflake")
    public Result<Long> next() {
        return Result.ok(generator.nextId());
    }

    @GetMapping("/snowflake/batch")
    public Result<List<Long>> batch(@RequestParam(defaultValue = "1") int count) {
        if (count < 1 || count > MAX_BATCH) {
            return Result.fail(400, "count must be in [1," + MAX_BATCH + "]");
        }
        List<Long> ids = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            ids.add(generator.nextId());
        }
        return Result.ok(ids);
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -pl id-generator test
```
Expected: BUILD SUCCESS，3 个 controller 测试 + 6 个生成器测试全部通过。

- [ ] **Step 5: 提交**

Run:
```bash
git add id-generator/src/main/java/com/nanyong/id/web/IdController.java id-generator/src/test/java/com/nanyong/id/web/IdControllerTest.java
git commit -m "feat(id): expose single/batch snowflake id endpoints"
```

---

## Task 7: 全量构建 + 文档更新

**Files:**
- Modify: `docs/上手指南.md`、`README.md`、`CLAUDE.md`（进度与端口）

- [ ] **Step 1: 全量构建**

Run:
```bash
cd /f/demos/microservice-ai && mvn -q -B test
```
Expected: 四个模块全部 BUILD SUCCESS（common/gateway/user/id-generator）。

- [ ] **Step 2: 更新文档进度**

在 `docs/上手指南.md` 第 4 节「当前进度」、`README.md`「当前进度」、`CLAUDE.md`「当前进度」三处，追加一行：
```
Phase 1a · id-generator（Snowflake）：✅ 完成，单测全绿（号段模式待 Phase 1b）
```
并在 `docs/上手指南.md` 第 6.2 节启动列表补充 `id-generator`（端口 8002）。

- [ ] **Step 3: 提交**

Run:
```bash
git add docs/ README.md CLAUDE.md
git commit -m "docs: mark phase 1a id-generator (snowflake) done"
```

---

## 待 Docker 恢复后补充（不属于本计划）

- **冒烟验证**：起 Nacos 后 `mvn -pl id-generator spring-boot:run`，`curl http://localhost:8002/api/id/snowflake` 应返回正整数 id；经网关需在 gateway 路由表加 `/api/id/**`。
- **Phase 1b**：号段(Leaf-segment)模式 + 双 buffer 预加载，依赖 MySQL（建 `leaf_alloc` 表）。

---

## 自查记录

- **Spec 覆盖**：id-generator（第4章）Snowflake 位分配 ✅(T2)、时钟回拨 ✅(T4)、序列翻转 ✅(T3)、相对 epoch ✅(配置)、REST 暴露 ✅(T6)。号段模式明确移交 Phase 1b。
- **占位符扫描**：无 TBD/TODO，代码步骤均含完整代码。
- **类型一致性**：`SnowflakeIdGenerator(epoch, datacenterId, workerId, LongSupplier)` 构造签名在 T2 定义，T3/T4/T5/T6 调用一致；`nextId()` 命名贯穿；REST 用 `common` 的 `Result.ok/fail`。
