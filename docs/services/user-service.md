# 服务文档 · user-service

> 反向生成自现有代码。端口 **8001**。
> 最近更新：2026-06-17

## 1. 已实现的接口列表

统一响应 `Result<T>`（`code=200` 成功）。Controller：`AuthController`、`PingController`。

| 方法 | 路径 | 参数 | 响应 data | 错误码 |
|---|---|---|---|---|
| POST | `/api/users/register` | body `{username, password}` | `{userId}` | 409 用户名占用 |
| POST | `/api/users/login` | body `{username, password}` | `{accessToken, refreshToken}` | 401 凭证错误 |
| POST | `/api/users/refresh` | body `{refreshToken}` | `{accessToken, refreshToken}` | 401 refresh 无效/过期/已下线 |
| POST | `/api/users/logout` | header `X-User-Id` | `null` | — |
| GET | `/api/users/me` | header `X-User-Id` | `{id, username, nickname, createdAt}` | — |
| POST | `/api/users/password` | header `X-User-Id`，body `{oldPassword, newPassword}`（均 `@NotBlank`） | `null` | 400 参数空 / 401 旧密码错误 |
| GET | `/api/users/ping` | — | `"pong"` | — |

令牌：access 30min（无状态，网关校验）、refresh 7d（存 Redis `refresh:{userId}`）；刷新时仅在 refresh 剩余 <1 天滑动续期，不全量轮换。密码 BCrypt 散列。

## 2. 数据库表结构

`users`（MySQL@3307 库 `nanyong_user`，`schema.sql` 建表）：

| 列 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT PK | 全局唯一用户 id（来自 id-generator Snowflake） |
| `username` | VARCHAR(64) UNIQUE | 登录名 |
| `password_hash` | VARCHAR(100) | BCrypt 散列 |
| `nickname` | VARCHAR(64) | 昵称（注册默认「用户{id}」） |
| `created_at` | TIMESTAMP | 创建时间 |

> 注：`User` 领域 record 当前只映射 `id/username/passwordHash/nickname`，未含 `created_at`。

## 3. 组件与分层

- `web`：`AuthController`（认证端点）、`PingController`、`dto/AuthDtos`。
- `service`：`AuthService`（注册/登录/刷新/下线编排，普通类经 `AuthConfig` 装配）、`TokenPair`、`AuthException`（带 code）。
- `repo`：`UserRepository`（接口）+ `JdbcUserRepository`（JdbcTemplate）。
- `token`：`RefreshTokenStore`（接口）+ `RedisRefreshTokenStore`（Redis 实现）。
- `id`：`UserIdProvider`（接口）+ `IdGeneratorClient`（Feign）+ `FeignUserIdProvider`。
- `config`：`AuthConfig`（`JwtService`/`PasswordEncoder`/`AuthService` Bean）。

## 4. 未实现的方法 / 功能

> 代码中无桩方法；以下为「需求有、尚未实现」的功能：

| 功能 | 状态 |
|---|---|
| 修改密码 | ✅ 已实现（`POST /api/users/password`） |
| 修改个人信息（昵称等） | ❌ 未实现（`/me` 已返回真实资料；昵称修改接口未实现） |
| 手机号/邮箱/第三方/扫码登录 | ❌ 未实现（需求列为远期） |
| 多设备会话 / refresh 全量轮换 | ❌ 未实现（当前单设备） |
| 端到端冒烟（连真 MySQL + Redis） | ⏳ 待 Docker 稳定 |

## 5. 依赖的外部服务

| 依赖 | 用途 | 方式 |
|---|---|---|
| id-generator | 注册时取全局用户 id | OpenFeign（`lb://id-generator` `/api/id/snowflake`） |
| MySQL @3307 | `users` 表持久化 | Spring JDBC |
| Redis @6379 | refresh token 存储（`refresh:{userId}`） | spring-data-redis（`StringRedisTemplate`） |
| Nacos @8848 | 注册发现 | nacos-discovery |
| gateway | 上游校验 access、注入 `X-User-Id` | 经网关入站 |
| common | `JwtService`、`Result` | 模块依赖 |
