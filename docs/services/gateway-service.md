# 服务文档 · gateway-service

> 反向生成自现有代码。端口 **8080**。
> 最近更新：2026-06-17

## 1. 已实现的功能点

| 功能 | 实现 |
|---|---|
| 统一入口与路由 | Spring Cloud Gateway，按路径路由到下游服务（经 Nacos + LoadBalancer） |
| 全局鉴权 | `AuthGatewayFilter`（`GlobalFilter`，最高优先级，路由前执行） |
| 身份注入 | 校验 access token 后解出 userId，注入下游请求头 `X-User-Id` |
| 防伪造 | 剥离客户端自带的 `X-User-Id`，以 token 解出的值为准 |

## 2. 路由规则与白名单配置

路由（`application.yml`，显式声明，`discovery.locator.enabled: false`）：

| 路由 id | 匹配路径 | 目标 |
|---|---|---|
| user-service | `/api/users/**` | `lb://user-service` |
| id-generator | `/api/id/**` | `lb://id-generator` |

白名单（`security.whitelist`，无需 token 放行）：
```
/api/users/login
/api/users/register
/api/users/refresh
```

JWT 配置（`jwt.*`）：`secret`（须与 user-service 一致）、`access-ttl-seconds`、`refresh-ttl-seconds`。

## 3. 鉴权逻辑说明

`AuthGatewayFilter.filter()` 流程：
1. 取请求路径；命中白名单 → 放行（同时剥离伪造的 `X-User-Id`）。
2. 取 `Authorization: Bearer <token>`：
   - 缺失 → **401**（`missing token`）。
   - `JwtService.parse` 验签失败/过期 → **401**（`invalid token`）。
   - 非 access 类型（如把 refresh 当 access）→ **401**（`not an access token`）。
3. 通过 → 解出 userId，`exchange.mutate()` 覆盖/注入 `X-User-Id`，转发下游。
4. 401 响应体：`{"code":401,"message":"<原因>","data":null}`（JSON）。

复用 common 的 `JwtService` 做无状态验签；装配见 `GatewayAuthConfig`。

## 4. 对外暴露的端口与路径

- 端口：**8080**（所有客户端请求统一入口）。
- 暴露路径：转发 `/api/users/**`、`/api/id/**`（下游具体接口见 `api-spec.md`）。
- 自身无业务端点。

## 5. 依赖

- Nacos（注册发现）、Spring Cloud LoadBalancer、common（`JwtService`）。

## 6. 未实现 / 待补

- Sentinel 限流/熔断接入（网关层限流）。
- 下游 OpenAPI 聚合（统一 Swagger 入口）。
- 路由随新服务（content/comment/...）增加。
