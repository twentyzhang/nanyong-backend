# 南雍社 · 数据库设计

> 各服务数据库归属、表结构、通用规约。随开发更新。
> 最近更新：2026-06-17

---

## 1. 数据库归属与隔离

| 服务 | 存储 | 库/Schema |
|---|---|---|
| user-service | MySQL（`users`）+ Redis（`refresh:{userId}`） | `nanyong_user` |
| id-generator | MySQL（`leaf_alloc`） | `nanyong_id` |
| gateway-service | 无 | — |

**隔离现状**：user/id 各自独立 schema（`nanyong_user`/`nanyong_id`，共实例）。
**规则**：**新服务起一律独立 schema**（如 `nanyong_user` / `nanyong_id` / `nanyong_content`），存量后续迁移。详见 `architecture.md` 第 4 节。

---

## 2. 通用表规约（业务表必须遵守）

- 业务表必须包含：`id`（主键，全局 ID）、`created_at`、`updated_at`、`deleted`（逻辑删除：0 正常 / 1 已删）。
- **禁止物理删除**，统一逻辑删除（查询带 `deleted = 0`）。
- 主键 `id` 用全局 ID 生成器（Snowflake/号段），**禁止自增主键**（防泄露业务量、便于分库分表）。
- 外键字段、频繁筛选字段建索引；唯一约束用 `uk_` 前缀。
- 禁止代码拼接 SQL 字符串（用参数占位，防注入）。
> 例外：基础设施表（如 `leaf_alloc`）按其算法约定，可不套用全部业务规约。

---

## 3. 表结构

### 3.1 `users`（user-service）

| 列 | 类型 | 约束 | 说明 |
|---|---|---|---|
| `id` | BIGINT | PK | 全局唯一用户 id（id-generator Snowflake） |
| `username` | VARCHAR(64) | UNIQUE `uk_username` | 登录名 |
| `password_hash` | VARCHAR(100) | NOT NULL | BCrypt 散列 |
| `nickname` | VARCHAR(64) | NULL | 昵称（注册默认「用户{id}」） |
| `created_at` | TIMESTAMP | NOT NULL | 创建时间 |
| `updated_at` | TIMESTAMP | NOT NULL ON UPDATE | 更新时间 |
| `deleted` | TINYINT | NOT NULL DEFAULT 0 | 逻辑删除 |

建表脚本：`user-service/src/main/resources/schema.sql`。

### 3.2 `leaf_alloc`（id-generator，基础设施表）

| 列 | 类型 | 说明 |
|---|---|---|
| `biz_tag` | VARCHAR(64) | PK，业务标识（content/comment…） |
| `max_id` | BIGINT | 当前已分配的最大 id |
| `step` | INT | 号段步长 |
| `description` | VARCHAR(256) | 说明 |
| `update_time` | TIMESTAMP | 更新时间 |

建表脚本：`id-generator/src/main/resources/schema.sql`。

---

## 4. Redis 键

| 键 | 类型 | 用途 | TTL |
|---|---|---|---|
| `refresh:{userId}` | String | 用户当前 refresh token（单设备会话） | 7 天（滑动续期） |

---

## 5. 待补（随服务推进）

- content-service：`article`、`outbox`（与业务同库同事务）。
- comment-service：`comment`（`parent_id` 楼层）。
- counter-service：`counter`（Redis 为主）。
- relation/feed/ranking/im 等表 + 向量库（RAG）。
- 上述新表均独立 schema、遵守第 2 节通用规约。
