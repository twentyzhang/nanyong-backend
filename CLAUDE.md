# CLAUDE.md

本文件供 Claude Code 启动时快速理解项目。**动手前先读 `docs/架构设计与决策记录.md`、`docs/dev-rules.md`、`process.md`、`debug.md`。**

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

- **文档位置**：设计与计划一律放 `docs/` 下，**不要放 `docs/superpowers/`**（进度/问题记录在根目录 `process.md`/`debug.md`）。
  - 需求：`docs/requirements.md` ｜ 设计/决策：`docs/架构设计与决策记录.md` ｜ 接口规范：`docs/api-spec.md` ｜ 数据库：`docs/database-design.md` ｜ 实现细节：`docs/实现细节.md` ｜ 上手：`docs/上手指南.md` ｜ 计划：`docs/plans/` ｜ 进度：`process.md` ｜ 踩坑：`debug.md`
  - **写代码时**：实现细节同步进 `实现细节.md`；遇 bug 与解法记进 `debug.md`；实现期新决策追加进决策记录表。
- **生成代码必须遵守 `docs/dev-rules.md`**（服务边界、接口/错误码/分页规范、命名规范、新增服务标准模块）与 `docs/architecture.md`（服务边界与通信方式）。各服务现状见 `docs/services/<service>.md`。
- **统一响应**：用 `common` 的 `Result<T>`，**成功码 200**；业务异常抛 `common` 的 `BusinessException(code,msg)`，由各服务 `@RestControllerAdvice` 全局处理。
- **分布式事务**：用**事务性 Outbox 模式**，**不用 Seata**。CDC（Debezium）版作进阶。
- **发布链路纯事件驱动**：content-service 写库 + 写 outbox 同一本地事务，经 MQ 投递；下游（ai/feed/counter/ranking）消费，**必须幂等**（事件去重表）。content-service 不直接 RPC 调下游。
- **包名**：`com.nanyong.<service>`。全局 id 经 Feign 调 id-generator，禁自增主键。
- **编译标志**：父 POM 未继承 `spring-boot-starter-parent`，已在 `maven-compiler-plugin` 手动开启 `-parameters`；改动编译器配置后需 `mvn clean`（增量编译不会重编未变源文件）。
- 按 phase 推进，每个 phase 各出一份计划，且应独立可运行可测试。

## 文档维护（每次改动后及时更新）

文档是本项目的一等公民，**代码变了文档要同步**。完成一项工作后，按下面对照检查并更新：

- **新增/删除服务，或改了服务职责** → 更新 `README.md`、`docs/上手指南.md` 服务表、`docs/architecture.md`、对应 `docs/services/<service>.md`。
- **完成一个 phase，或推进任务** → **先更新权威进度 `process.md`**（全局进度/当前/下一步/里程碑/技术债），再同步 `docs/上手指南.md`、`README.md`、本文件的简要状态。
- **做出新的架构/技术决策（含推翻旧决策）** → 在 `docs/架构设计与决策记录.md` 决策表追加一行（含理由），并同步本文件「关键约定与决策」。
- **改了启动方式/端口/命令/环境依赖** → 更新 `docs/上手指南.md` 与 `README.md` 快速上手。
- **新增一份 phase 计划** → 放 `docs/plans/`，并在 `README.md`、`process.md` 登记。
- **写了新代码/接口/算法** → 在 `docs/实现细节.md` 记结构/算法/接口/配置/端口；新接口同步进 `docs/api-spec.md`；新表进 `docs/database-design.md`。
- **遇到并解决了 bug/环境坑** → 在 `debug.md` 按「问题标题/时间/服务模块/问题描述/根本原因/解决方案/预防措施」补一条。

原则：宁可文档略冗余，也不要与代码脱节。改完代码顺手改文档，作为同一次提交的一部分。

## 工作流（重要）

本项目用 superpowers 技能流程：**brainstorming → writing-plans → 执行**。

- 新功能/新服务先走 brainstorming 出设计，再 writing-plans 出计划，最后按计划 TDD 执行。
- 执行计划时用 subagent-driven-development 或 executing-plans。
- TDD：先写失败测试 → 跑红 → 最小实现 → 跑绿 → 提交。小步频繁提交。
- **需求**：涉及新功能特性/角色时，先对照/更新 `docs/requirements.md`（角色、功能模块、实体）。
- **契约先行（API-first）**：新服务/新接口先在计划里写出**接口契约**（路径/方法/字段/错误码/鉴权），再对照 TDD 实现；springdoc 反向发布并校验（见 `docs/api-spec.md`）。响应统一 `Result<T>`。
- 每个 REST 服务接入 `springdoc-openapi-starter-webmvc-ui`，暴露 `/v3/api-docs` 与 `/swagger-ui.html`。

## 仓库结构

```
process.md / debug.md   # 进度 / 问题记录（根目录）
docs/                   # 需求/设计/架构/dev-rules/services/api-spec/数据库/计划/reference
pom.xml                 # 父 POM
docker-compose.yml      # 基础设施（profiles: cache/mq 按需）
common/                 # 共享模块（Result/PageResult/BusinessException/JwtService）
gateway-service/ user-service/ id-generator/ ...   # 各微服务
```

## 当前进度（简要，详见 `process.md`）

- ✅ Phase 0 脚手架（端到端冒烟通过）
- ✅ Phase 1a Snowflake / 1b 号段 / 1c 用户认证（双令牌 JWT） / 1d 网关全局鉴权 —— 鉴权闭环已通
- ✅ 文档体系 + 开发规范对齐（成功码 200、全局异常处理、参数校验、BusinessException、users 审计/逻辑删除列）
- ✅ **Phase 1 收尾全部完成**（2026-06-18）：改密码 + `/me` 真实资料、DB 库级隔离（`nanyong_user`/`nanyong_id`）、X-User-Id 防伪造加固（网关注入 `X-Internal-Token` + 下游 `InternalTokenFilter` 校验）、网关 Sentinel 路由限流（login/register 5 QPS）、网关 OpenAPI 聚合；**端到端冒烟全绿**（`scripts/smoke-phase1.*`）
- 🔜 下一步：content-service（文章发布 + Outbox，首次用 MQ）
- 基础设施：MySQL 宿主端口 **3307**（库 `nanyong_user`/`nanyong_id`）、RocketMQ proxy 8089；redis/rocketmq 在 compose **profiles**(`cache`/`mq`) 默认不起
- 本机有 HTTP_PROXY，自测 curl 加 `--noproxy '*'`；DAO 测试用 H2 内存库（见 debug.md）
- 后端单仓；前端将另起，后续按对接文档开发

## 常用命令

```bash
mvn -q -pl <module> -am test     # 编译+测试某模块（连带依赖）
docker compose up -d             # 起基础设施（默认 nacos+mysql）
docker compose --profile cache up -d   # 按需起 redis；--profile mq 起 rocketmq
mvn -pl <service> spring-boot:run
```

## 环境

Windows + PowerShell（主）/ Bash 均可。需 JDK 17、Maven 3.8+、Docker Desktop。


# 开发规范约束

## 核心原则

1. 文档先行：任何新功能开始编码前，必须先确认对应的需求文档、
   接口设计文档存在且已更新，不允许无文档编码
2. 小步提交：每次只实现一个功能点，实现完告知结果，
   等待确认后再继续，不允许一次性实现多个无关功能
3. 测试跟随：每个 Service 方法实现完毕后，同步补充对应的单元测试，
   不允许将测试堆积到最后统一补写
4. 文档同步：代码变更涉及接口、数据库、配置项时，
   必须同步更新对应的文档文件

## 开始新任务前必须确认

- 相关需求文档是否存在（docs/requirements.md）
- 接口设计文档是否存在（docs/api-spec.md）
- 数据库设计文档是否存在（docs/database-design.md）
- CLAUDE.md / process.md 中的开发进度是否已更新到当前状态
  如果以上文档缺失或者版本落后，则先生成或更新文档进度，然后由用户进行检查，确认没问题之后再写代码

## 编码规范

### 通用

- 类、方法、变量命名必须语义清晰，禁止使用 a/b/tmp/data 等无意义命名
- 方法长度超过 50 行时必须拆分
- 禁止硬编码：数字常量、字符串常量、配置项必须提取为常量或配置文件
- 所有对外接口必须有参数校验，使用 Validation 注解
- 所有 Service 方法必须有异常处理，业务异常统一抛出自定义 BusinessException

### 分层规范

- Controller 层只做参数校验和结果返回，不写业务逻辑
- Service 层只写业务逻辑，不写 SQL
- Mapper/Repository 层只做数据访问，不写业务判断
- 禁止跨层调用（Controller 不能直接调 Mapper）

### 接口规范

- 统一响应格式：{ code, message, data }
- 成功 code 统一为 200
- 错误码规范：400 参数错误 / 401 未登录 / 403 无权限 /
  404 资源不存在 / 500 服务器错误
- 分页响应统一格式：{ records, total, size, current, pages }
- RESTful 风格：资源用名词复数，操作用 HTTP 方法区分

### 数据库规范

- 所有表必须包含：id、created_at、updated_at、deleted（逻辑删除）
- 禁止物理删除，统一使用逻辑删除
- 索引规范：外键字段必须建索引，频繁查询的筛选字段建索引
- 禁止在代码中拼接 SQL 字符串，防止 SQL 注入

### 安全规范

- 密码必须使用 BCrypt 加密存储，禁止明文或 MD5
- 敏感字段（手机号、身份证等）返回时必须脱敏
- 鉴权校验统一在 Service 层用工具类处理，不散落在各处
- 配置文件中的密钥、密码等敏感信息使用占位符，
  不允许提交真实值到代码

## 测试规范

- 单元测试必须覆盖：正常流程、边界条件、异常流程
- 使用 Mock 隔离外部依赖，不允许单元测试访问真实数据库或网络
- 测试方法命名格式：should_预期结果_when_触发条件
  例：should_throwException_when_phoneAlreadyExists
- 发现测试不通过时，只修复业务代码，不允许修改测试用例来让测试通过

## 进度维护

每完成一个功能点后，必须更新 process.md 与 CLAUDE.md 中的开发进度：

- 将完成的方法从「未实现」改为「已完成」
- 记录遇到的技术决策（为什么这样实现）
- 更新「下一步」计划

## 遇到不确定的情况时

- 需求不明确：停下来提问，不允许自行假设需求然后实现
- 技术方案有多种选择：列出选项和各自的优缺点，等待确认后再实现
- 发现现有代码有问题：先指出问题和影响范围，确认修复方案后再改
- 任务范围模糊：拆解成具体的子任务列表，逐条确认后再开始

## 配套文档规范

进度文档 `process.md`、问题记录 `debug.md` 均在根目录，已建立。

### debug.md — 问题记录文档

作用：记录开发过程中遇到的问题和解决方案，避免重复踩坑。
触发时机：排查超过 3 次才解决 / 依赖冲突、版本兼容 / 配置错误 / 框架非直觉行为 / 并发事务缓存类 bug。
记录格式：每条含「问题标题（10字内）/ 时间 / 服务·模块 / 问题描述 / 根本原因 / 解决方案 / 预防措施」。
开始新任务前：若涉及技术点在 debug.md 有记录，先读相关条目再实现。

### process.md — 全局进度文档

作用：记录整体进度、当前状态和后续规划，跨会话快速恢复上下文。
固定章节：当前阶段 / 整体完成度（表）/ 当前正在做 / 下一步计划（≤3）/ 已完成里程碑 / 已知技术债（表）/ 暂缓功能（表）。
更新时机：完成一个方法或接口 / 发现新技术债 / 调整优先级 / 每次会话结束前。

### 跨会话恢复

每次新会话开始时，第一句话固定为：
请阅读 CLAUDE.md、process.md、debug.md，
了解项目规范、当前进度和历史问题，然后继续开发
