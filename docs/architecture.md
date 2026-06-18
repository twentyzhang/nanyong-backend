# 南雍社 · 全局架构文档

> 基于现有三个服务（gateway-service / id-generator / user-service）的代码反向生成。
> 详细设计/决策见 `架构设计与决策记录.md`；本文聚焦「当前实际形态」。
> 最近更新：2026-06-18

---

## 1. 服务全景（职责与边界）

```
                 ┌───────────────────────────┐
   客户端 ──────▶│  gateway-service  :8080   │  统一入口 + 鉴权
                 │  路由 + AuthGatewayFilter  │  (校验 access，注入 X-User-Id)
                 └─────┬───────────────┬──────┘
                       │ lb://         │ lb://
              /api/users/**    /api/id/**
                       ▼               ▼
        ┌──────────────────────┐  ┌──────────────────────┐
        │ user-service  :8001  │  │ id-generator  :8002  │
        │ 注册/登录/刷新/下线  │  │ Snowflake / 号段     │
        └───┬───────────┬──────┘  └──────────┬───────────┘
            │Feign 取id │                    │
            └───────────┼────────────────────┘
                        ▼
              ┌──────────────────────────────────┐
   依赖基础设施 │ Nacos:8848  MySQL:3307  Redis:6379 │
              └──────────────────────────────────┘
```

| 服务 | 边界（负责什么） | 不负责什么 |
|---|---|---|
| **gateway-service** | 路由、统一鉴权、注入身份头、Sentinel 路由限流 | 不含业务逻辑 |
| **id-generator** | 全局唯一 ID（Snowflake + 号段） | 不关心业务语义，仅发号 |
| **user-service** | 用户与认证（注册/登录/令牌/下线） | 不直接生成用户 ID（委托 id-generator） |

> common 模块（非服务）：跨服务共享 `Result`、`JwtService`。

## 2. 服务间通信方式

| 链路 | 方式 | 说明 |
|---|---|---|
| 客户端 → 网关 → 下游 | **HTTP**（Spring Cloud Gateway 反向代理 + LoadBalancer） | `lb://<service>` 经 Nacos 解析实例 |
| user-service → id-generator | **HTTP / OpenFeign**（`lb://id-generator`） | 注册时取用户 id |
| 服务 ↔ Nacos | gRPC/HTTP（Nacos 客户端） | 注册发现 |

- **目前只有同步 HTTP（含 Feign）**，尚未引入 RPC（如 Dubbo/gRPC 业务调用）或 **MQ**。
- MQ（RocketMQ）将自 content-service 的 **Outbox 事件**起首次使用（异步、最终一致）。

## 3. 当前已确定的技术栈

| 类别 | 选型 |
|---|---|
| 语言/构建 | Java 17、Maven 多模块（父 POM BOM import，开 `-parameters`） |
| 框架 | Spring Boot **3.2.4**、Spring Cloud **2023.0.1**、Spring Cloud Alibaba **2023.0.1.0** |
| 注册/配置中心 | **Nacos** 2.3.2 |
| 网关 | **Spring Cloud Gateway**（WebFlux） |
| 服务调用 | OpenFeign + Spring Cloud LoadBalancer |
| 认证 | jjwt 0.12.5（HMAC-SHA256）、spring-security-crypto（BCrypt） |
| 存储 | MySQL 8（@3307）、Redis 7.2（@6379，profile `cache`） |
| 消息队列 | RocketMQ 5.2（profile `mq`，**尚未接入业务**） |
| API 文档 | springdoc-openapi 2.5.0（`/swagger-ui.html`、`/v3/api-docs`） |
| 测试 | JUnit5、Mockito、H2（DAO 测试） |
| 部署 | Docker Compose（→ K8s 远期） |

## 4. 各服务的数据库归属与隔离现状

| 服务 | 数据存储 |
|---|---|
| user-service | MySQL `nanyong.users` + Redis（`refresh:{userId}`） |
| id-generator | MySQL `nanyong.leaf_alloc` |
| gateway-service | 无 |

**隔离现状（重要）**：user-service 与 id-generator **共用同一个 MySQL 实例和同一个 database `nanyong`**，仅做到**表级分离**，**未做到库级/schema 级隔离**。
- 微服务理想是「每服务独立库」（database per service），避免跨服务直连他人表、便于独立演进与拆分。
- 当前为学习便利共用 `nanyong` 库；**建议规则**：后续每服务独立 schema（如 `nanyong_user`、`nanyong_id`、`nanyong_content`…），见 `dev-rules.md`。

## 5. 网关与下游的内部令牌约定（X-Internal-Token）

网关 `AuthGatewayFilter` 对**所有经网关转发的请求**（含白名单）统一注入 `X-Internal-Token` 头，值来自配置 `nanyong.internal.secret`（环境变量 `INTERNAL_SECRET`，缺省 `dev-internal-secret-change-me`）。

| 场景 | 说明 |
|---|---|
| 白名单请求（登录/注册/刷新） | 剥离客户端伪造的 `X-User-Id`，注入内部令牌 |
| 鉴权请求（access token 合法） | 注入可信 `X-User-Id`，注入内部令牌 |
| 非法请求（无/坏 token） | 直接 401，不转发 |

**下游接入规则**：
- **对 `X-User-Id` 做授权判断的 servlet 服务**（如 user-service、content-service 等）须配置 `nanyong.internal.secret`，以启用 `common` 模块的 `InternalTokenFilter` 校验；未配置则不启用（开发/工具类场景）。
- **纯内部 Feign 工具服务**（如 id-generator，经 Feign 直连、不做用户授权）**不配**该密钥，避免 Feign 内部调用被 401。
- **生产环境下游端口不对外暴露**（仅网关端口对外），作为纵深防御的第一层。

> `INTERNAL_SECRET` 生产须替换为高熵随机值，并通过 K8s Secret 或 Nacos 加密配置注入，不得提交真实值到代码。

## 6. 网关限流策略（Sentinel）

网关通过 `sentinel-spring-cloud-gateway-adapter`（Sentinel 1.8.6）实现路由级限流。

### API 分组与规则

| API 组名 | 包含路径 | QPS 阈值 | 超限响应 |
|---|---|---|---|
| `user-auth-write` | `/api/users/login`、`/api/users/register` | 5 QPS | HTTP 429，`{"code":429,"message":"too many requests","data":null}` |

- **`SentinelGatewayConfig`**（`@PostConstruct`）：在应用启动时注册 API 分组、GatewayFlowRule（RESOURCE_MODE_CUSTOM_API_NAME），并设置统一 BlockHandler。
- **`RateLimitBlockHandler`**（实现 `BlockRequestHandler`）：限流触发时返回统一 `Result(429)` JSON。
- 实际所用包名（与 Sentinel 1.8.6 jar 中真实位置一致）：
  - `BlockRequestHandler` / `GatewayCallbackManager` → `com.alibaba.csp.sentinel.adapter.gateway.sc.callback`
  - `ApiDefinition` / `ApiPathPredicateItem` / `GatewayApiDefinitionManager` → `com.alibaba.csp.sentinel.adapter.gateway.common.api`
  - `GatewayFlowRule` / `GatewayRuleManager` / `SentinelGatewayConstants` → `com.alibaba.csp.sentinel.adapter.gateway.common.rule` / `common`

## 7. 与需求文档的不一致 / 待对齐项

> 对照 `docs/requirements.md`（`docs/reference/requirements.md` 是另一示例项目「南鲸商城」，非本项目需求）：

| # | 不一致/缺口 | 说明 |
|---|---|---|
| A | **数据库未库级隔离** | 需求 NFR/微服务实践期望独立库，现 user/id 共用 `nanyong`（见第 4 节） |
| B | **下游直接信任 `X-User-Id`** | 设计为「网关统一校验」，但 user-service 的 `:8001` 若被绕过网关直连，`X-User-Id` 可伪造；已通过 X-Internal-Token 共享密钥机制（网关注入，下游 InternalTokenFilter 校验）缓解；另需保证服务端口不对外暴露 |
| C | `/api/users/me` 信息过少 | 仅返回 `userId`，未含昵称/资料；需求隐含个人信息，待 content/用户资料完善时补 |
| D | `User` 领域对象缺 `created_at` | 表有该列，record 未映射（功能无碍，信息不全） |
| E | 大量需求模块未实现 | content/comment/counter/relation/feed/ranking/push/im/ai 均未开工（属进度，非冲突） |
| F | 服务治理部分落地 | Sentinel 路由限流已接入（login/register 聚合为 `user-auth-write`，限 5 QPS）；熔断降级待实现 |

---

## 8. 当前已实现 vs 需求范围

- ✅ 已实现：F1 认证、F2 唯一 ID、F10.1 注册发现、F10.2 网关路由+鉴权、F10.3 Sentinel 路由限流（login/register 5 QPS）。
- 🚧 下一步：F3 内容（content-service + Outbox，首次用 MQ）。
- ⏳ 其余见 `requirements.md` 第 6 节与路线图。
