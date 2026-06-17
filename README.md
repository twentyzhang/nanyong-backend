# 南雍社（nanyong）

> 名取「南雍」——南京大学雅称（明代南雍/国子监），延续此前「南雍易记」品牌；「社」即社区。

一个**技术内容社区**（类掘金/知乎）的微服务系统，作为**长期**学习项目，目标三合一：

1. 巩固《亿级流量系统架构设计与实战》的架构套路（笔记见 [`docs/reference/`](docs/reference/)）；
2. 练微服务工程能力（注册发现、网关、服务治理、链路追踪、容器化/K8s）；
3. 做一个能写进简历的项目（Feed 推拉结合、Outbox 最终一致性、RAG 问答等亮点）。

AI 作为加分主线（智能摘要/打标签 + RAG 问答），而非唯一卖点。

## 技术栈

Java 17 · Spring Boot 3.2 · Spring Cloud 2023 · **Spring Cloud Alibaba**（Nacos / Sentinel / Gateway）· RocketMQ · Redis · MySQL + ShardingSphere · Spring AI（Claude）· Docker Compose → K8s。

## 服务一览

| 服务 | 章节 | 职责 |
|---|---|---|
| gateway-service | 1/3 | 鉴权、限流入口、路由 |
| user-service | 5 | JWT/OAuth2 登录、登录态 |
| id-generator | 4 | Snowflake + Leaf 号段 |
| content-service | 7 | 发布状态机、存储分离、Outbox 事件 |
| comment-service | 12 | 二级评论、盖楼、热度排序 |
| counter-service | 8 | Redis 计数、冷热分离 |
| relation-service | 10 | 关注/粉丝、双表、缓存 |
| feed-service | 11 | 推拉结合、收件箱、归并 |
| ranking-service | 9 | ZSET 热榜 |
| push-service | 6 | WebSocket 长连接 |
| im-service | 13 | 读写扩散、Seq 有序性 |
| ai-service | — | 摘要/打标签 worker + RAG 问答 |

## 当前进度

> 目前仓库**仅有文档，尚无代码**。下一步执行 Phase 0 脚手架。

- ✅ 设计定稿 → [`docs/架构设计与决策记录.md`](docs/架构设计与决策记录.md)
- ✅ Phase 0 脚手架：端到端冒烟通过（网关→user/id，Nacos 发现+路由）→ [`docs/plans/2026-06-17-phase0-脚手架.md`](docs/plans/2026-06-17-phase0-脚手架.md)
- ✅ Phase 1a id-generator（Snowflake）：完成，单测全绿，经网关可用 → [`docs/plans/2026-06-17-phase1a-id-generator-snowflake.md`](docs/plans/2026-06-17-phase1a-id-generator-snowflake.md)
- ✅ Phase 1b id-generator（号段/Leaf-segment）：双 buffer 预加载 + `/api/id/segment`，18 单测全绿
- ✅ Phase 1c user-service 认证：双令牌 JWT（access+refresh）、BCrypt、refresh 存 Redis、滑动续期、Feign 取 Snowflake 用户 ID，20 单测全绿
- ✅ Phase 1d 网关全局鉴权过滤器：白名单放行、校验 access token、注入 `X-User-Id`、401 拦截，5 单测全绿
- ⏳ content+Outbox / Phase 2–7 待规划

完整路线图见设计文档第八节。

## 快速上手

详见 [`docs/上手指南.md`](docs/上手指南.md)。Phase 0 完成后：

```bash
docker compose up -d                      # 起 Nacos/MySQL/Redis/RocketMQ
mvn -pl user-service spring-boot:run      # 端口 8001
mvn -pl gateway-service spring-boot:run   # 端口 8080
curl http://localhost:8080/api/users/ping # {"code":0,"message":"ok","data":"pong"}
```

## 文档导航

| 文档 | 用途 |
|---|---|
| [`process.md`](process.md) | 看「开发进度」（全局进度/当前/下一步/技术债，权威，根目录） |
| [`debug.md`](debug.md) | 看「踩过的 bug 与解决方案」（根目录） |
| [`docs/requirements.md`](docs/requirements.md) | 看「为谁做、做什么」（角色/功能模块/实体） |
| [`docs/architecture.md`](docs/architecture.md) | 看「全局架构现状」（服务全景/通信/技术栈/数据库归属） |
| [`docs/dev-rules.md`](docs/dev-rules.md) | 看「开发约束规范」（服务边界/接口/命名/新服务规范） |
| [`docs/api-spec.md`](docs/api-spec.md) | 看「接口规范与清单」（机制/契约先行/端点） |
| [`docs/database-design.md`](docs/database-design.md) | 看「数据库设计」（归属/表结构/规约） |
| [`docs/services/`](docs/services/) | 看「各服务现状」（功能/接口/未实现） |
| [`docs/架构设计与决策记录.md`](docs/架构设计与决策记录.md) | 看「为什么这么设计」（含实现期决策） |
| [`docs/实现细节.md`](docs/实现细节.md) | 看「已落地代码的具体实现」 |
| [`docs/上手指南.md`](docs/上手指南.md) | 看「现状 + 怎么跑」 |
| [`docs/plans/`](docs/plans/) | 看「每个 phase 具体怎么做」 |
| [`docs/reference/`](docs/reference/) | 《亿级流量》分章学习笔记 |
