
> 一句话：关注流的核心是推（写扩散）vs 拉（读扩散）的成本对偶；推拉结合（大V拉、普通用户推 + 活跃度区分）是工业级方案，分页用 (publish_time, content_id) 双键排序统一解决。

## 1. 核心观点及论述

Timeline Feed = 关注的人按发布时间倒序排列的内容流（朋友圈、微博首页）。核心命题是**推（写扩散）vs 拉（读扩散）vs 推拉结合**：

```mermaid
%%{init: {"theme":"default"}}%%
flowchart TB
    subgraph 拉模式["拉模式(读扩散)"]
        L1["每发布者有'发件箱'(=内容发布服务)"]
        L2["读时遍历N个关注者发件箱合并"]
        L3["✓无存储压力 ✗读放大N倍"]
    end
    subgraph 推模式["推模式(写扩散)"]
        P1["每用户有'收件箱'"]
        P2["发布时推给所有粉丝"]
        P3["✓读快 ✗存储压力大+写放大N倍"]
    end
    拉模式 --> COMB["推拉结合: 非大V推, 大V拉<br/>+ 大V只推活跃粉丝"]
    推模式 --> COMB
```

## 2. 相关场景

- **朋友圈/微博首页关注流**：下拉（取最新 N 条）、上滑（取更早 N 条）。
- **上滑有最大天数限制**：朋友圈实测最多刷到 12~30 天前（限制每用户可拉取内容总数，刷出超阈值就禁止上滑）。
- **大 V 写扩散灾难**：100 万粉丝的用户发一条 → 100 万次写请求 + 100 万份冗余存储。
- **大 V 内容详情本地缓存**：很多用户会刷到大 V 内容，适合本地缓存避免重复 RPC 打包。

## 3. 具体技术选型

| 子问题 | 方案 | 结论 |
| --- | --- | --- |
| Feed 模式 | 拉 / 推 / **推拉结合** | 推拉结合（按大 V + 活跃度） |
| 收件箱存储 | 数据库 / **Redis ZSET** | 两者皆给方案；ZSET 更高并发 |
| 收件箱存什么 | 内容本体 / **内容ID + 发布时间** | 只存 ID+时间（存本体写放大万倍） |
| 推送解耦 | 内容发布服务内嵌 / **MQ + 消费者** | MQ（event_content_meta_change） |

## 4. 技术实现（含推导）

### 4.1 推拉结合的分流逻辑

```mermaid
%%{init: {"theme":"default"}}%%
flowchart TB
    PUB[用户发布内容] --> Q1{是大V?}
    Q1 -->|否,粉丝少| PUSH[推模式:推全部粉丝收件箱]
    Q1 -->|是| Q2{粉丝活跃?}
    Q2 -->|活跃用户| PUSH2[推模式]
    Q2 -->|非活跃用户| PULL[拉模式:读时实时拉]
    READ[读Feed] --> M[关注列表有大V?<br/>有则拉大V发件箱<br/>+ 读自己收件箱<br/>→ 归并]
```

> 退化情况：只关注大 V 的用户，推拉结合退化为纯拉模式（书中 11.5.2 指出）。

### 4.2 推送解耦 + 子任务并行

不在内容发布服务内嵌推送逻辑（耦合 + 进程退出中断推送，推 1000 个只完成 100 个就退出 → 900 个没收到）。

用 **Timeline 消费者**订阅 `event_content_meta_change`，遍历推送，用 DB 记录**每条内容的最近成功推送 user_id**（按 user_id 排序遍历），失败可从断点重试（MQ 重投）。

**子任务并行**（串行遍历慢、消息积压）：

```mermaid
%%{init: {"theme":"default"}}%%
flowchart LR
    EV[内容发布事件] --> DISP[Timeline分发器]
    DISP -->|按1000粒度拆| T1[子任务1: 粉丝1-1000]
    DISP --> T2[子任务2: 粉丝1001-2000]
    DISP --> T3[子任务3: 粉丝2001-3000]
    T1 & T2 & T3 -->|timeline_push主题| EXEC[Timeline执行器多实例并行]
    EXEC -.记录'内容ID-任务编号'进度.-> DB[(DB)]
```

### 4.3 收件箱只存 ID + 时间 + 读请求参数

收件箱只存**内容ID + 发布时间**（存本体会放大粉丝倍数，1 万粉丝 × 100KB 文章 = 1GB）。

**读请求参数**：操作类型（下拉/上滑）、时间戳（最后内容发布时间）、内容数量、**最后内容ID**（解决同一时间多条内容的分页定位——20 个用户同一时间发，只传时间戳会重复拉到前 10 个）。

### 4.4 数据库收件箱（联合索引 Backward Scan）

inbox 表 + **联合索引 `idx_feed(user_id, publish_time, content_id)`**（user_id 分库分表）。

上滑 SQL：
```sql
SELECT content_id, publish_time FROM inbox
WHERE user_id = 111
  AND (publish_time < ts OR (publish_time = ts AND content_id < last_content_id))
ORDER BY publish_time DESC LIMIT N
```

> 索引保证同用户按 publish_time 升序、同时间按 content_id 升序，`ORDER BY DESC` 触发 **Backward Index Scan**（EXPLAIN 显示 Using Index + Backward Index Scan）——免排序、免回表（覆盖索引）。第二个筛选条件 `publish_time=ts AND content_id<last_content_id` 准确定位同发布时间的下一条。

### 4.5 Redis ZSET 收件箱（三方案）

Key=`inbox_{uid}`, Member=内容ID, Score=发布时间。

| 方案 | 做法 | 局限 |
| --- | --- | --- |
| ① 直接用 last_content_id 定位 | ZREVRANK + ZREVRANGE | **只适合纯拉模式**，推拉结合下 last_content_id 可能不在收件箱 |
| ② ts ≤ 全部再过滤 | 取 publish_time≤ts 再筛 | 可行 |
| ③ (优化) | 内容ID 格式化为 **20 位定长字符串**作 Member | 同发布时间按 ID 数值排序,从后向前扫描符合 Feed 排序规则 |

### 4.6 推拉结合构建 Feed（多路归并）

读时 = 收件箱内容列表 + 各大 V 关注者发件箱内容列表，**多路归并**：

```mermaid
%%{init: {"theme":"default"}}%%
flowchart TB
    L1["list_收件箱"] --> M{循环对比各列表首元素}
    L2["list_大V200发件箱"] --> M
    L3["list_大V211发件箱"] --> M
    M -->|"取发布时间最大者<br/>(时间相同取content_id大者)"| F[加入Feed]
    F -->|从对应列表移除| M
    M -->|"Feed达N条 或 列表空"| END[结束]
```

排序规则统一：**发布时间降序、同时间 content_id 降序**。每次取出后从对应列表移除，下次继续对比首元素。上滑时各大 V 发件箱拉取 `publish_time ≤ ts` 的内容，收件箱用 (ts, last_content_id) 定位，再归并。

### 4.7 收尾

按内容 ID 从内容发布服务取原文、计数服务取互动数、用户服务取头像昵称。大 V 内容详情适合**本地缓存**（很多人会刷到，避免重复 RPC 打包）。

## 5. 分析与评价

- **优点**：把 Feed 流核心矛盾（推/拉成本对偶）讲得极清晰，推拉结合 + 活跃度区分是工业级标准方案；最难的"上滑分页 + 同时间多条内容"用 `(publish_time, content_id)` 双键排序统一解决，贯穿 DB 索引、ZSET、归并三种实现。
- **可借鉴**：
  - 推送解耦（MQ + 断点续推）+ 子任务并行拆分，是写扩散落地的关键工程手段。
  - 收件箱只存 ID+时间，避免万倍存储放大。
  - "(publish_time, content_id) 双键排序 + 索引 Backward Scan / ZSET 定长 ID" 是 Feed 分页的通用技巧。
  - 多路归并构建 Feed 配实例讲解，非常清晰。
- **可商榷**：推拉结合下读时仍要实时拉大 V 发件箱并归并，关注大 V 多时拉取成本上升；活跃用户判定依赖登录时间，冷启动用户体验仍有损。
- **易考点**：推/拉/推拉结合成本对比、大 V + 活跃度分流、收件箱存什么、推送解耦与子任务、(publish_time, content_id) 双键排序、DB 联合索引 Backward Scan、ZSET 三方案、归并构建 Feed。
