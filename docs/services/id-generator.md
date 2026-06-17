# 服务文档 · id-generator

> 反向生成自现有代码。端口 **8002**。
> 最近更新：2026-06-17

## 1. ID 生成策略

### 1.1 Snowflake（已完成）

- 位分配 `1 + 41 + 5 + 5 + 12`：符号位 + 相对毫秒时间戳 + 机房(5) + 实例(5) + 同毫秒序列(12)。
- 相对 epoch：`id.snowflake.epoch-millis`（默认 2024-01-01）。
- 趋势递增、64 位 long、对 B+ 树主键友好、防泄露业务量。
- 时钟回拨：回拨 ≤5ms 阻塞等待追平，>5ms 抛异常拒绝。
- 同毫秒序列用尽（4096）→ 等到下一毫秒。
- 时间源可注入（`LongSupplier`），便于确定性单测；生产用 `System::currentTimeMillis`。
- worker/机房 ID 由配置注入（`id.snowflake.datacenter-id` / `worker-id`）。
- 核心类 `SnowflakeIdGenerator`，装配 `IdConfig`。

### 1.2 号段（Leaf-segment，已完成）

- 存储：MySQL `leaf_alloc(biz_tag, max_id, step)`；`schema.sql` 启动建表，种子 `content`/`comment`（step=1000）。
- 取段：`JdbcSegmentAllocator`（`@Transactional`）`UPDATE max_id=max_id+step` 再 `SELECT` 读回区间。
- 缓冲：`SegmentIdService` 双 buffer——热路径 `AtomicLong` 无锁发号；消耗到约 10%（`idle < 0.9*step`）异步预加载下一段；当前段用尽时切换（锁内 re-check 防并发重复切）。
- 装配 `SegmentConfig`（单线程 daemon 预加载池）。

## 2. 对外提供的接口

| 方法 | 路径 | 说明 | 错误 |
|---|---|---|---|
| GET | `/api/id/snowflake` | 取单个 Snowflake id | — |
| GET | `/api/id/snowflake/batch?count=N` | 批量（N∈[1,1000]） | 400 越界 |
| GET | `/api/id/segment?bizTag=content` | 取号段 id（bizTag：content/comment） | 400 未知 bizTag |

响应统一 `Result<T>`。Controller：`IdController`（snowflake）、`SegmentController`（segment）。

## 3. 当前实现状态

| 能力 | 状态 |
|---|---|
| Snowflake 单个/批量 | ✅ 已完成 |
| 号段模式 + 双 buffer 预加载 | ✅ 已完成 |
| REST 接口 + 单测（18 个） | ✅ 已完成 |
| 经网关访问（`/api/id/**` 路由） | ✅ 已配 |
| worker ID 动态分配（etcd/ZK 顺序节点） | ❌ 未实现（当前配置注入） |
| 号段 Testcontainers 真 MySQL 方言测试 | ❌ 未实现（当前用 H2，见踩坑 B9） |
| 端到端冒烟（连真 MySQL@3307） | ⏳ 待 Docker 稳定 |

## 4. 依赖

- Nacos（注册发现）、MySQL（号段表 @3307）、common（`Result`）、springdoc（API 文档）。
