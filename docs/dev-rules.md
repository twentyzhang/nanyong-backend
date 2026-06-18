# 南雍社 · 开发约束规范（Dev Rules）

> 从现有代码与 `requirements.md` 提取，约束后续（含 AI 生成）代码。**新代码必须遵守本规范。**
> 最近更新：2026-06-17

---

## 1. 服务边界规则

| 功能域 | 归属服务 | 说明 |
|---|---|---|
| 用户/认证 | user-service（+ gateway 鉴权） | 认证发令牌；网关校验 |
| 全局 ID | id-generator | 任何需要全局 id 的服务**经 Feign 调它**，禁止各自实现/用自增主键 |
| 内容（文章） | content-service | 发布、Outbox 事件源 |
| 评论 | comment-service | — |
| 计数 | counter-service | 点赞/收藏/浏览 |
| 关注关系 | relation-service | — |
| Feed | feed-service | — |
| 排行榜 | ranking-service | — |
| AI | ai-service | 摘要/打标签 worker + RAG |
| 路由/鉴权/限流 | gateway-service | — |

**跨服务调用方式**：
- 同步：**OpenFeign**（`@FeignClient(name="<service>")`，经 `lb://` + Nacos）。返回值用 `Result<T>`。
- 异步/解耦：**Outbox + RocketMQ**（写库与写 outbox 同一本地事务；下游幂等消费）。发布类「一对多通知」走此方式，**不**用同步 RPC 串联下游。
- **禁止**跨服务直连他人数据库表；只能经其对外接口。

**数据库隔离规则**：每服务独立 schema（如 `nanyong_user`/`nanyong_id`/`nanyong_content`）。
> 现状：user/id 暂共用 `nanyong` 库（见 architecture.md 第4节）；新服务起一律独立 schema，存量后续迁移。

## 2. 接口规范

### 2.1 统一响应格式
所有接口返回 `com.nanyong.common.api.Result<T>`：
```json
{ "code": 200, "message": "ok", "data": <T> }
```
- **`code=200` 成功**；非 200 为业务错误码。`Result.ok(data)`（code=200）/ `Result.fail(code, message)`。
- 业务异常统一抛 `com.nanyong.common.exception.BusinessException(code, msg)`，由各服务 `@RestControllerAdvice` 全局处理器封成 `Result`（HTTP 多为 200，错误体现在 `code`）。

### 2.2 错误码定义
| code | 含义 |
|---|---|
| 200 | 成功 |
| 400 | 参数非法（含校验失败） |
| 401 | 未认证 / 凭证错误 |
| 403 | 无权限（预留） |
| 404 | 资源不存在（预留） |
| 409 | 资源冲突（如用户名占用） |
| 500 | 服务内部错误（预留） |

### 2.3 分页格式（约定，新接口遵循）
- 请求参数：`current`（当前页，从 1 起）、`size`（默认 20，上限 100）。
- 响应 `data` 用 `com.nanyong.common.api.PageResult<T>`：`{ "records": [...], "total": <long>, "size": <int>, "current": <int>, "pages": <int> }`。
> 列表类接口一律**后端分页**，禁止全量返回。

### 2.5 数据库规范
见 `database-design.md`：业务表必含 `id/created_at/updated_at/deleted`（逻辑删除，禁物理删除）；主键用全局 ID（禁自增）；每服务独立 schema。

### 2.4 鉴权约定
- 除白名单外，请求经网关校验 access token；下游从 `X-User-Id` 头取当前用户，**不自行解析 token**。
- 公开接口需在网关白名单声明。
- **X-Internal-Token 共享密钥约定**：网关对所有转发请求注入 `X-Internal-Token`（值来自 `nanyong.internal.secret`）。**对 `X-User-Id` 做授权判断的 servlet 服务**须在 `application.yml` 配置同一密钥，以启用 `common` 模块的 `InternalTokenFilter` 拦截非网关直连请求；**纯内部 Feign 工具服务**（如 id-generator）不配该密钥（不做用户授权，Feign 调用不应被 401）；生产下游端口不对外暴露。

## 3. 命名规范（提取自现有代码）

- **groupId** `com.nanyong`；**包根** `com.nanyong.<service>`（如 `com.nanyong.user`）。
- **子包按职责**：`web`（控制器）、`web/dto`（DTO，用 record）、`service`（编排）、`repo`（仓库接口+实现）、`domain`（领域对象，用 record）、`config`（装配）、以及功能内聚子包（如 `token`/`id`/`segment`/`snowflake`/`filter`）。
- **类命名**：
  - 控制器 `XxxController`，`@RequestMapping("/api/<复数资源>")`（如 `/api/users`、`/api/id`）。
  - 服务 `XxxService`；仓库接口 `XxxRepository` + 实现 `JdbcXxxRepository`；缓存/外存接口 `XxxStore` + `RedisXxxStore`。
  - 配置 `XxxConfig`；配置属性 `XxxProperties`（`@ConfigurationProperties`）。
  - 异常 `XxxException`（带 `int code`）。
  - Feign 客户端 `XxxClient`（`@FeignClient`）。
- **接口先行**：对外部依赖（DB/缓存/远程/ID）定义接口 + 实现，便于用内存假实现/H2 做 TDD（现有 `UserRepository`/`RefreshTokenStore`/`SegmentAllocator`/`UserIdProvider` 即范式）。
- **REST 路径**：`/api/<资源>`；以名词复数为主；动作用子路径（如 `/api/users/login`）。

## 4. 未完成方法的实现优先级（按需求阶段）

> 总优先级：先补齐 Phase 1 收尾，再进 content（F3，M）。

| 优先级 | 服务 | 待实现 |
|---|---|---|
| P0（收尾） | 全部 | Docker 稳定后端到端冒烟（register→login→网关鉴权访问 /me） |
| P1（M，下一步） | content-service | 文章发布（状态机）+ Outbox 事件（首次用 MQ） |
| P2（M/S） | counter-service | 点赞/收藏/浏览计数（Redis） |
| P2（S） | comment-service | 评论/回复/热度 |
| P3（S） | relation/feed/ranking | 关注 → Feed 推拉 → 热榜 |
| P4（补强） | user-service | 修改密码、`/me` 返回资料、`User` 补 `created_at` |
| P4（补强） | gateway | Sentinel 限流、OpenAPI 聚合 |
| P5（S，加分） | ai-service | 摘要/打标签 worker、RAG 问答 |
| P6（C/W） | push/im、三方登录、多机房 | 远期 |

## 5. 新增服务创建规范

参照现有服务，新服务**标准模块**：

1. **pom.xml**：`<parent>` 指父 POM；依赖 `common` + `spring-boot-starter-web` + `nacos-discovery` + `springdoc-openapi-starter-webmvc-ui`；按需 `jdbc`+`mysql`（runtime）+`data-redis`+`openfeign`；测试 `spring-boot-starter-test`（+`h2` 测试）。`spring-boot-maven-plugin`。父 POM `<modules>` 注册。
2. **启动类** `XxxApplication`（`@SpringBootApplication`，需远程调用加 `@EnableFeignClients`）。
3. **application.yml**：`server.port`（顺延 8003+）、`spring.application.name`、`nacos.discovery.server-addr`、（如用库）`datasource`（MySQL@3307，独立 schema）+ `spring.sql.init`。
4. **包结构**：`web` / `service` / `repo` / `domain` / `config`（+ 功能子包）。
5. **统一响应**：用 `common` 的 `Result`；分页用约定的 `PageResult`。
6. **异常处理**：业务抛 `XxxException(code,msg)`；**新服务起用 `@RestControllerAdvice` 全局异常处理器**统一转 `Result.fail`（替代现状每个 controller 手动 try/catch，作为演进方向）。
7. **健康/文档**：提供 `GET /api/<svc>/ping`（或接 actuator health）；springdoc 暴露 `/swagger-ui.html`、`/v3/api-docs`。
8. **建表**：用库则提供 `schema.sql`（`spring.sql.init.mode=always`，幂等 `CREATE TABLE IF NOT EXISTS`）。
9. **id**：需要全局 id 经 Feign 调 id-generator，禁止自增主键。
10. **网关接入**：在 gateway `routes` 加路由；公开接口加白名单。
11. **测试**：控制器 `@WebMvcTest`（mock service）、仓库 `@JdbcTest`+H2、纯逻辑普通单测；TDD 红→绿→提交。
12. **契约先行**：先在该阶段 `plans/` 写接口契约，再实现（见 `api-spec.md`）。
