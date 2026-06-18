# 南雍社 · 接口规范与清单（API Spec）

> 含：接口文档机制 + 契约先行约定 + 现有服务的接口清单。
> 权威机器可读契约见各服务 `/v3/api-docs`（springdoc），交互文档见 `/swagger-ui.html`。
> 最近更新：2026-06-17

---

## 一、机制与约定

### 1. 文档机制：springdoc-openapi
每个对外提供 REST 的服务接入 `springdoc-openapi-starter-webmvc-ui`，启动后暴露：

| 地址 | 内容 |
|---|---|
| `/v3/api-docs` | OpenAPI 3 JSON（机器可读契约） |
| `/swagger-ui.html` | Swagger UI（交互式文档） |

已接入：`id-generator`（:8002）、`user-service`（:8001）。例：`http://localhost:8002/swagger-ui.html`。

**聚合文档入口（gateway）**：`gateway-service` 接入 `springdoc-openapi-starter-webflux-ui`，在网关层聚合下游文档。访问 `http://localhost:8080/swagger-ui.html`，下拉菜单可切换 `user-service` / `id-generator` 两个服务的 API。

| 网关代理路径 | 转发到 | 说明 |
|---|---|---|
| `/user-service/v3/api-docs` | `user-service:/v3/api-docs` | user-service OpenAPI JSON |
| `/id-generator/v3/api-docs` | `id-generator:/v3/api-docs` | id-generator OpenAPI JSON |
| `/swagger-ui.html` | 网关本地 | 聚合 Swagger UI |

### 2. 契约先行（API-first）
1. 新服务/新接口：先在该阶段 `plans/` 写出**接口契约**（路径、方法、字段、错误码、鉴权）。
2. 对照契约 **TDD 实现**（先写测试 = 把契约钉成断言）。
3. springdoc 反向生成 OpenAPI，**发布并校验**实现与契约一致。
4. 契约变更先改契约描述，再改代码与测试。
> 已完成服务（id-generator/user/gateway）属「实现在前」，用 springdoc 反向补文档；自 content-service 起严格契约先行。

### 3. 统一约定
- 响应体统一 `Result<T>`：`{ "code": 200, "message": "ok", "data": <T> }`。**成功 code = 200**，非 200 为错误码。
- 错误码：`400` 参数错误 / `401` 未认证 / `403` 无权限 / `404` 资源不存在 / `409` 资源冲突 / `500` 服务器错误。
- 分页响应 `data`：`{ "records": [...], "total": <long>, "size": <int>, "current": <int>, "pages": <int> }`。
- 鉴权：除白名单（login/register/refresh）外，请求带 `Authorization: Bearer <accessToken>`；网关校验后注入 `X-User-Id`，下游从该头取用户身份。
- 错误响应同样用 `Result`，HTTP 状态多为 200，错误体现在 `code`（由全局异常处理器 `@RestControllerAdvice` 统一封装）。

### 4. 对接文档与前端
后端推进后汇总各服务 OpenAPI（+鉴权说明、错误码、示例）形成给前端的**对接文档**；前端另起仓库据此开发。`/v3/api-docs` 为权威数据源。

---

## 二、接口清单（现有服务）

### 0. 网关与鉴权（gateway-service :8080）
所有请求统一经网关进入。
- 路由：`/api/users/**` → user-service；`/api/id/**` → id-generator。
- 文档代理路由：`/user-service/v3/api-docs` → user-service；`/id-generator/v3/api-docs` → id-generator。
- 鉴权（全局过滤器）：白名单（login/register/refresh + swagger/api-docs 相关路径）放行；其余须带 `Authorization: Bearer <accessToken>`，校验后注入 `X-User-Id`，失败 **401**。
- **聚合 Swagger UI**：`http://localhost:8080/swagger-ui.html`（下拉切换 user-service / id-generator）。

### 1. user-service（:8001，`/api/users`）

| 方法 | 路径 | 鉴权 | 请求 | 响应 data | 错误码 |
|---|---|---|---|---|---|
| POST | `/register` | 白名单 | `{username, password}` | `{userId}` | 400 参数空 / 409 用户名占用 |
| POST | `/login` | 白名单 | `{username, password}` | `{accessToken, refreshToken}` | 400 / 401 凭证错误 |
| POST | `/refresh` | 白名单 | `{refreshToken}` | `{accessToken, refreshToken}` | 400 / 401 refresh 无效 |
| POST | `/logout` | 需 access | 头 `X-User-Id` | `null` | — |
| GET | `/me` | 需 access | 头 `X-User-Id` | `{id, username, nickname, createdAt}` | — |
| POST | `/password` | 需 access | 头 `X-User-Id`，body `{oldPassword, newPassword}` | `null` | 400 参数空 / 401 旧密码错误 |
| GET | `/ping` | 白名单 | — | `"pong"` | — |

- access 30min（网关校验）、refresh 7d（Redis `refresh:{userId}`）；刷新仅在 refresh 剩余 <1 天滑动续期，不全量轮换。密码 BCrypt。
- 请求体字段非空校验（`@NotBlank`），校验失败 → 400。

### 2. id-generator（:8002，`/api/id`）

| 方法 | 路径 | 请求 | 响应 data | 错误码 |
|---|---|---|---|---|
| GET | `/snowflake` | — | `<long>` | — |
| GET | `/snowflake/batch` | `?count=N`（N∈[1,1000]） | `[<long>...]` | 400 越界 |
| GET | `/segment` | `?bizTag=content`（content/comment） | `<long>` | 400 未知 bizTag |

> 自测注意：本机设了 HTTP_PROXY，curl 需加 `--noproxy '*'`（PowerShell 用 `curl.exe`）。

---

## 待补充
content-service 起，新接口**契约先行**写入本文件，并由 springdoc 校验。
