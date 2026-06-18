# 设计：Phase 1 收尾 + 技术债清理

> 类型：设计文档（spec）｜日期：2026-06-18｜状态：已评审待计划
> 后续：转 writing-plans 出实现计划（各工作项独立可运行可测试，TDD）。

## 目标与范围

把阶段一（地基与认证）正式收尾，并清掉用户选定的现有技术债，为进入阶段二（content + Outbox）扫清地基。

**纳入范围（7 块工作）**：

1. DB 库级隔离（user/id 拆独立 schema）
2. X-User-Id 防伪造加固
3. user-service：改密码 + `/me` 真实资料
4. 网关 Sentinel 限流
5. 网关 OpenAPI 聚合
6. 端到端冒烟（Docker 实跑）
7. 文档同步（随各块更新，非独立阶段）

**范围外**：

- Docker 数据迁数据盘（用户手动处理，环境任务）。
- X-User-Id 的 HMAC 签名方案（列为进阶，本轮用共享密钥）。
- Sentinel Nacos 动态规则数据源 / 控制台（进阶）。
- 分库分表、Outbox、content 等阶段二内容。

## 建议实施顺序（每项独立可测）

1. DB 库级隔离 → 2. X-User-Id 加固 → 3. user-service 改密码 + /me → 4. 网关 Sentinel 限流 → 5. 网关 OpenAPI 聚合 → 6. 端到端冒烟（整链验证，放最后）。

---

## ① DB 库级隔离（user/id 拆 schema）

**现状**：`user-service` 与 `id-generator` 都用 `spring.sql.init` 跑各自 `schema.sql`，共用 `nanyong` 库（`jdbc:mysql://localhost:3307/nanyong`）。

**方案**：同一 MySQL 实例内按服务拆 schema：

- 新增 `nanyong_user`（表 `users`）、`nanyong_id`（表 `leaf_alloc`）两个库。
- 各服务数据源 URL 指向自己的库：user → `nanyong_user`，id → `nanyong_id`。
- `schema.sql` 内容不变（建表语句不带库名，跟随连接库执行）。
- docker-compose 的 `MYSQL_DATABASE=nanyong` 只能建一个库 → 新增 `docker/init/01-create-databases.sql` 挂到容器 `/docker-entrypoint-initdb.d/`，建 `nanyong_user`、`nanyong_id`（旧 `nanyong` 库保留不动，避免破坏存量 / 已有卷）。

**否决**：拆独立 MySQL 实例 —— 演示项目过重，无收益。

**影响**：两服务 `application.yml`、`docker-compose.yml`、新增 init sql；更新 `docs/database-design.md`、`docs/上手指南.md`（库名）、process.md 技术债表（划掉该项）。

**验收**：两服务分别连各自库启动成功；`nanyong_user.users`、`nanyong_id.leaf_alloc` 存在且功能正常。

---

## ② X-User-Id 防伪造加固

**现状**：网关 `AuthGatewayFilter` 已剥离客户端伪造的 `X-User-Id` 并注入可信值；但下游服务端口若对外暴露，绕过网关直连即可伪造 `X-User-Id`。

**方案**：网关与下游之间引入**共享密钥头** `X-Internal-Token`。

- 配置项 `nanyong.internal.secret`（yml 用占位符，不提交真实值）。
- 网关 `AuthGatewayFilter`：对所有经网关的请求（含白名单放行）注入 `X-Internal-Token=<secret>`；该头不回传客户端。
- 下游校验：在 `common` 模块新增一个**仅 servlet 应用生效**的自动配置拦截器（`@ConditionalOnWebApplication(type = SERVLET)` + `@ConditionalOnProperty`），校验请求头 `X-Internal-Token`；缺失/不符 → 401（统一 `Result`）。reactive 网关自身不加载该拦截器，互不影响。
- 文档补充约定：生产环境下游服务端口**不对外暴露**，仅网关端口公开；共享密钥覆盖「本地调试端口外露」的缺口。

**否决**：HMAC 对 `X-User-Id` 签名 —— 更强但对学习项目偏重，列为进阶。

**影响**：`common` 新增拦截器 + 自动配置（`META-INF/spring/...AutoConfiguration.imports`）；网关 filter 注入逻辑；网关与各下游 yml 配密钥占位符；更新 `docs/architecture.md`、`docs/dev-rules.md`（新增服务标准模块需启用该校验）、process.md 技术债表。

**验收**：带正确 `X-Internal-Token`（经网关）的请求通过；直连下游（无该头）→ 401。单测覆盖拦截器放行/拒绝两路。

---

## ③ user-service：改密码 + /me 真实资料

### 改密码

- 接口：`POST /api/users/password`，body `{ "oldPassword": "...", "newPassword": "..." }`（Bean Validation：非空、长度）。
- 身份：从 `X-User-Id` 取（网关注入）。
- Service：校验旧密码（BCrypt `matches`）失败 → `BusinessException(401, ...)`；通过则 BCrypt 编码新密码并更新；**改完撤销该用户 refresh token（`refreshStore.delete`），强制重新登录**。
- Repo：新增 `updatePassword(userId, newHash)`。

### /me 真实资料

- 现状 `/me` 仅回显 `X-User-Id`。
- 改为从库按 `X-User-Id` 查真实资料，返回 `{ id, username, nickname, createdAt }`。
- 无手机号/身份证等敏感字段，无需脱敏；`passwordHash` 绝不返回。
- Repo/投影：`User` record 不含 `createdAt`，新增一个 `UserProfile` 投影查询（`id, username, nickname, created_at`），避免给 `User` 塞展示字段。

**TDD**：Service 层覆盖正常 / 边界 / 异常（旧密码错、用户不存在、新密码不合规）；Controller 层校验与返回。

**影响**：`AuthController`、`AuthService`、`UserRepository`/`JdbcUserRepository`、DTO（`ChangePasswordRequest`、`UserProfileResponse`）、新增 `UserProfile`；更新 `docs/api-spec.md`、`docs/services/user-service.md`、process.md（user-service 完成度）。

**验收**：改密码后旧 refresh token 失效；`/me` 返回真实 nickname/createdAt。

---

## ④ 网关 Sentinel 限流

> 注：原 process.md 标注「低/治理阶段」，本轮经用户确认提前实施。

**方案**：

- 引入 `spring-cloud-starter-alibaba-sentinel` + 网关适配（gateway adapter）。
- **代码定义路由流控规则**（`GatewayFlowRule`）：对敏感写接口（如 `login`、`register`）设较低 QPS 阈值，其余给宽松默认。
- 自定义 block 处理：触发限流返回统一 `Result`（HTTP 429 / code 429，JSON 体），而非 Sentinel 默认页。
- 规则在配置类 `@PostConstruct` 装载；**不引 Sentinel 控制台**。

**否决**：Nacos 动态规则数据源、接 Dashboard —— 列为进阶。

**影响**：网关 `pom.xml`、新增 Sentinel 规则与 block 响应配置类、`application.yml`；更新 `docs/architecture.md`、process.md 技术债表（划掉「网关缺限流」）。

**验收**：对受限路由高频请求触发 429 + 统一 `Result` 体；正常频率不受影响。

---

## ⑤ 网关 OpenAPI 聚合

**现状**：各 REST 服务已接 `springdoc-openapi-starter-webmvc-ui`，各自暴露 `/v3/api-docs`、`/swagger-ui.html`。网关侧无聚合入口。

**方案**：

- 网关（WebFlux）引入 `springdoc-openapi-starter-webflux-ui`。
- 通过 `springdoc.swagger-ui.urls` 静态登记各下游分组（user-service、id-generator），url 指向经网关路由的各服务 `/v3/api-docs`。
- 确保网关路由放行各服务 `*/v3/api-docs`（鉴权白名单需含 api-docs 与 swagger 资源路径）。
- 访问网关 `/swagger-ui.html` 可在下拉里切换查看各服务文档。

**否决**：动态服务发现自动聚合（基于 Nacos 实例列表）—— 后续服务变多再做，本轮静态登记够用。

**影响**：网关 `pom.xml`、`application.yml`（springdoc 配置 + 鉴权白名单）；更新 `docs/api-spec.md`、`docs/上手指南.md`（聚合文档入口）、process.md（gateway 完成度）。

**验收**：网关 `/swagger-ui.html` 能列出并打开 user-service / id-generator 的接口文档。

---

## ⑥ 端到端冒烟（Docker 实跑）

**前置**：Docker 可用。起 `nacos + mysql`（`docker compose up -d`）+ `--profile cache` 起 redis；本机 HTTP_PROXY 存在，脚本一律带 `--noproxy '*'`（PowerShell 用 `curl.exe --noproxy "*"`）。

**链路**：启动 id-generator → user-service → gateway，跑：

1. `register` → 拿 userId
2. `login` → 拿 access/refresh token
3. 带 `Bearer access` 经网关访问 `/api/users/me` → 返回真实资料（验证 ② 注入 X-Internal-Token + 网关注入 X-User-Id 闭环）
4. `改密码` → 成功
5. 用旧 refresh token `refresh` → 应失败（验证撤销）
6. 直连下游（绕过网关、无 X-Internal-Token）→ 401（验证 ② 加固）
7. 对 `login` 高频打 → 触发 429（验证 ④ 限流）

**产出**：一份可复现冒烟脚本（PowerShell + bash 各一，或带说明的单脚本），结果记进 `process.md`，里程碑「Phase 1 端到端冒烟」勾掉。

**否决**：纯 SpringBootTest + Testcontainers —— 之前踩过 Docker 卡死坑（见 debug.md），用真实 compose + 脚本更贴近验收且不踩雷。

---

## 文档维护清单（随实现同步）

- `docs/database-design.md`：库名拆分后的归属。
- `docs/architecture.md` / `docs/dev-rules.md`：X-Internal-Token 约定、新增服务标准模块需启用内部校验、限流、文档聚合。
- `docs/api-spec.md`：改密码、`/me` 真实资料响应、聚合文档入口。
- `docs/services/user-service.md`：新接口。
- `docs/上手指南.md` / `README.md`：库名、启动、聚合文档入口、密钥占位符。
- `process.md`：完成度表、技术债表（划掉 X-User-Id / DB 隔离 / 网关限流三项）、里程碑、下一步。
- `debug.md`：实施中遇到的坑（如有）。

## 风险与注意

- **共享密钥静态值仍可被知悉者伪造**：但不对客户端暴露，本学习项目可接受；HMAC 为进阶。
- **改编译/依赖后需 `mvn clean`**（父 POM 不继承 starter-parent，增量编译坑，见 debug.md）。
- **单模块 `spring-boot:run` 前先 `mvn -DskipTests install`** 装内部依赖（common），见 debug.md。
- **Sentinel 与 Spring Cloud Alibaba 版本须配套**（2023.0.1.0），勿擅自换版本。
