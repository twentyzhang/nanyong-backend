# 南雍社 · 全局进度（process.md）

> 跨会话快速恢复上下文用。**完成功能点 / 新技术债 / 调整优先级 / 每次会话结束前**必须更新。
> 最近更新：2026-06-18

## 项目全局进度

### 当前阶段
阶段一 · 地基与认证（Phase 1，**已收尾**，端到端冒烟全绿）→ 进入 阶段二 · 内容主线（content + Outbox）。

### 整体完成度

| 模块 | 状态 | 完成度 | 备注 |
|---|---|---|---|
| 唯一 ID（id-generator） | 已完成 | 100% | Snowflake + 号段双 buffer；独立库 `nanyong_id` |
| 用户/认证（user-service） | 已完成 | 100% | 注册/登录/刷新/下线/改密码/`/me` 真实资料；独立库 `nanyong_user` |
| 网关/鉴权（gateway） | 已完成 | 100% | 路由+全局鉴权+X-Internal-Token 注入+Sentinel 路由限流+OpenAPI 聚合 |
| 文档体系 | 已完成 | 100% | 需求/架构/dev-rules/services/api-spec/数据库设计 |
| 工程规范合规 | 已完成 | 100% | 成功码 200、全局异常、参数校验、审计/逻辑删除列 |
| 内容（content） | 未开始 | 0% | 下一步，含 Outbox |
| 计数/评论/关系/Feed/排行/AI/实时 | 未开始 | 0% | 后续 |

### 当前正在做
**Phase 1 收尾全部完成**：改密码 + `/me` 真实资料、DB 库级隔离（`nanyong_user`/`nanyong_id`）、X-User-Id 防伪造加固（网关注入 + 下游 `X-Internal-Token` 校验）、网关 Sentinel 路由限流、网关 OpenAPI 聚合，并以**端到端冒烟**整链验收通过（含直连下游 401、并发 login 429）。冒烟期间另修复 5 处首次连真环境才暴露的运行时/集成缺陷（见 debug.md）。

### 下一步计划（≤3）
1. content-service 文章发布（状态机）+ Outbox 事件（首次接入 RocketMQ），走 API-first。
2.（可选）user-service 补：修改昵称/资料编辑接口。
3.（治理）网关熔断降级（Sentinel degrade）。

### 已完成里程碑
- [X] 2026-06-17 项目立项（南雍社）+ Phase 0 骨架
- [X] 2026-06-17 唯一 ID（Snowflake + 号段）
- [X] 2026-06-17 用户认证（双令牌 JWT）+ 网关全局鉴权（鉴权闭环）
- [X] 2026-06-17 文档体系 + 开发规范对齐（成功码 200/全局异常/校验）
- [X] 2026-06-18 网关 Sentinel 路由限流（login/register 5 QPS，统一 429 响应）
- [X] 2026-06-18 Phase 1 收尾：改密码 + `/me` 真实资料、DB 库级隔离、X-User-Id 加固、OpenAPI 聚合
- [X] 2026-06-18 **Phase 1 端到端冒烟全绿**（register→login→/me→改密码→旧 refresh 401→直连下游 401→并发 login 429→聚合文档 200）
- [ ] content-service 文章发布 + Outbox

### 已知技术债

| 问题描述 | 影响范围 | 优先级 | 计划处理时间 |
|---|---|---|---|
| ~~数据库未库级隔离（user/id 共用 nanyong）~~ | ~~所有 DB 服务~~ | ~~中~~ | ✅ 已完成（2026-06-18）—— 拆 `nanyong_user`/`nanyong_id` |
| ~~下游直接信任 X-User-Id（绕过网关可伪造）~~ | ~~所有下游服务~~ | ~~中~~ | ✅ 已完成（2026-06-18）—— 网关注入 + 下游 X-Internal-Token 校验 |
| ~~网关缺限流（Sentinel 路由级）~~ | ~~网关~~ | ~~低~~ | ✅ 已完成（2026-06-18）—— login/register 5 QPS |
| Docker 易被 C 盘占满搞卡死 | 本地环境 | 中 | 迁 Docker 数据到 E 盘（用户手动） |
| 网关缺熔断降级（Sentinel degrade） | 网关 | 低 | 治理阶段 |
| 内部令牌为静态共享密钥（知悉者仍可伪造） | 下游服务 | 低 | 进阶：改 HMAC 签名 X-User-Id |

### 暂缓功能

| 功能 | 暂缓原因 | 计划重启时间 |
|---|---|---|
| 手机号/第三方/扫码登录 | 依赖运营商/OAuth，账号密码已够 | 远期 |
| 个性化推荐算法 | 依赖行为数据积累 | 远期 |
| 实时推送 / IM | WebSocket + 读写扩散复杂 | 远期 |
| Outbox CDC（Debezium） | 先用轮询中继 | 进阶 |
| 多机房 / 异地多活 | 演示性质 | 远期 |
| 分库分表（ShardingSphere） | 数据量未到瓶颈 | 出现瓶颈再加 |

---

## 跨会话恢复
新会话开始，先阅读 `CLAUDE.md`、`process.md`、`debug.md`，了解项目规范、当前进度和历史问题，再继续开发。
