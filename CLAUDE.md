# CLAUDE.md

本文件供 Claude Code 启动时快速理解项目。**动手前先读 `docs/架构设计与决策记录.md`。**

## 项目是什么

**南雍社**（仓库名 `nanyong`，包名 `com.nanyong`）：技术内容社区（类掘金/知乎）的微服务系统，**长期学习项目**。名取南京大学雅称「南雍」+「社」。三大目标：巩固《亿级流量系统架构设计与实战》套路、练微服务工程能力、做简历项目。AI 是加分主线（智能摘要+打标签、RAG 问答），非唯一卖点。

## 技术栈（不要擅自更换）

- Java 17 + Maven 多模块父子工程
- Spring Boot 3.2.4 / Spring Cloud 2023.0.1 / **Spring Cloud Alibaba 2023.0.1.0**（三者版本必须配套）
- Nacos（注册+配置）、Spring Cloud Gateway、Sentinel、OpenFeign
- RocketMQ、Redis、MySQL + ShardingSphere、向量库（pgvector/Milvus）
- Spring AI + Claude（用最新可用型号；涉及模型/定价时查 `claude-api` 技能，勿凭记忆）
- Docker Compose 起步 → K8s 收尾

## 关键约定与决策（务必遵守）

- **文档位置**：设计与计划一律放 `docs/` 下，**不要放 `docs/superpowers/`**（用户明确要求便于查看）。
  - 需求：`docs/需求规格说明.md` ｜ 设计/决策：`docs/架构设计与决策记录.md` ｜ 接口约定：`docs/接口文档说明.md` ｜ 实现细节：`docs/实现细节.md` ｜ 踩坑：`docs/踩坑记录.md` ｜ 上手：`docs/上手指南.md` ｜ 计划：`docs/plans/`
  - **写代码时**：实现细节同步进 `实现细节.md`；遇 bug 与解法记进 `踩坑记录.md`；实现期新决策追加进决策记录表。
- **分布式事务**：用**事务性 Outbox 模式**，**不用 Seata**。CDC（Debezium）版作进阶。
- **发布链路纯事件驱动**：content-service 写库 + 写 outbox 同一本地事务，经 MQ 投递；下游（ai/feed/counter/ranking）消费，**必须幂等**（事件去重表）。content-service 不直接 RPC 调下游。
- **包名**：`com.nanyong.<service>`；统一响应用 `common` 模块的 `Result`。
- **生成代码必须遵守 `docs/dev-rules.md`**（服务边界、接口/错误码/分页规范、命名规范、新增服务标准模块）与 `docs/architecture.md`（服务边界与通信方式）。各服务现状见 `docs/services/<service>.md`。
- **编译标志**：父 POM 未继承 `spring-boot-starter-parent`，已在 `maven-compiler-plugin` 手动开启 `-parameters`；改动编译器配置后需 `mvn clean`（增量编译不会重编未变源文件）。
- 按 phase 推进，每个 phase 各出一份计划，且应独立可运行可测试。

## 文档维护（每次改动后及时更新）

文档是本项目的一等公民，**代码变了文档要同步**。完成一项工作后，按下面对照检查并更新：

- **新增/删除服务，或改了服务职责** → 更新 `README.md` 与 `docs/上手指南.md` 的服务表、`docs/架构设计与决策记录.md` 第三节。
- **完成一个 phase，或推进任务** → **先更新权威进度 `docs/进度.md`**（全局任务/当前/下一步/里程碑），再同步 `docs/上手指南.md`、`README.md`、本文件的简要状态。
- **做出新的架构/技术决策（含推翻旧决策）** → 在 `docs/架构设计与决策记录.md` 第二节决策表追加一行（含理由），并同步本文件「关键约定与决策」。
- **改了启动方式/端口/命令/环境依赖** → 更新 `docs/上手指南.md` 第 5–6 节与 `README.md` 快速上手。
- **新增一份 phase 计划** → 放 `docs/plans/`，并在 `README.md`、`docs/上手指南.md` 进度表登记。
- **写了新代码/接口/算法** → 在 `docs/实现细节.md` 记结构、关键算法、接口、配置、端口。
- **遇到并解决了 bug/环境坑** → 在 `docs/踩坑记录.md` 按「现象→根因→解决→预防」补一条。

原则：宁可文档略冗余，也不要与代码脱节。改完代码顺手改文档，作为同一次提交的一部分。

## 工作流（重要）

本项目用 superpowers 技能流程：**brainstorming → writing-plans → 执行**。
- 新功能/新服务先走 brainstorming 出设计，再 writing-plans 出计划，最后按计划 TDD 执行。
- 执行计划时用 subagent-driven-development 或 executing-plans。
- TDD：先写失败测试 → 跑红 → 最小实现 → 跑绿 → 提交。小步频繁提交。
- **需求**：涉及新功能特性/涉众时，先对照/更新 `docs/需求规格说明.md`（涉众、功能特性、模块映射、NFR）。
- **契约先行（API-first）**：新服务/新接口先在计划里写出**接口契约**（路径/方法/字段/错误码/鉴权），再对照 TDD 实现；springdoc 反向发布并校验（见 `docs/接口文档说明.md`）。响应统一 `Result<T>`。
- 每个 REST 服务接入 `springdoc-openapi-starter-webmvc-ui`，暴露 `/v3/api-docs` 与 `/swagger-ui.html`。

## 仓库结构

```
docs/                 # 文档（设计/上手/计划/reference 笔记）
pom.xml               # 父 POM（Phase 0 后出现）
docker-compose.yml    # 基础设施
common/               # 共享模块（Result 等）
gateway-service/ user-service/ ...   # 各微服务，随 phase 新增
```

## 当前进度

- ✅ 设计定稿
- ✅ Phase 0 脚手架：端到端冒烟通过（网关→user/id，Nacos 发现+路由）
- ✅ Phase 1a id-generator（Snowflake，8002）：12 单测全绿，经网关可用
- ✅ Phase 1b id-generator 号段(Leaf-segment)：双buffer预加载 + `/api/id/segment`，18 单测全绿
- ✅ Phase 1c user-service 认证：双令牌 JWT(common JwtService) + BCrypt + refresh@Redis + 滑动续期 + Feign 取 Snowflake 用户ID，20 单测全绿
- ✅ Phase 1d 网关全局鉴权过滤器(AuthGatewayFilter)：白名单 + 校验 access + 注入 X-User-Id + 防伪造 + 401，5 单测全绿。鉴权闭环已通。
- ⏳ content+Outbox、Phase 2–7（注：可考虑先插 springdoc-openapi 自动接口文档）
- 基础设施：MySQL 宿主端口 **3307**（非3306）、RocketMQ proxy 8089；redis/rocketmq 在 compose **profiles**(`cache`/`mq`)，默认不起，按需 `docker compose --profile <name> up -d`
- 本机有 HTTP_PROXY，自测 curl 加 `--noproxy '*'`；DAO 测试用 H2 内存库（Testcontainers 因 Docker 不稳暂缓，见踩坑 B9）
- 后端单仓；前端将另起，后续按对接文档开发

## 常用命令

```bash
mvn -q -pl <module> -am test     # 编译+测试某模块（连带依赖）
docker compose up -d             # 起基础设施
docker compose ps / logs -f <svc>
mvn -pl <service> spring-boot:run
```

## 环境

Windows + PowerShell（主）/ Bash 均可。需 JDK 17、Maven 3.8+、Docker Desktop。
