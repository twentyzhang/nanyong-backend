# 南雍社 · 问题记录（debug.md）

> 开发中踩过的坑与解决方案，避免重复踩坑。**开始新任务前，若涉及的技术点这里有记录，先读再做。**
> 触发：排查超 3 次才解决 / 依赖冲突 / 配置错误 / 框架非直觉行为 / 并发事务缓存类 bug。
> 最近更新：2026-06-17

---

### [参数名反射拿不到]

**时间：** 2026-06-17
**服务/模块：** id-generator / 全模块编译
**问题描述：**
`@RequestParam(defaultValue="1") int count` 报 `Name for argument of type [int] not specified ... Ensure that the compiler uses the '-parameters' flag`。
**根本原因：**
父 POM 用 BOM import，未继承 `spring-boot-starter-parent`，缺其默认的 `-parameters` 编译标志，反射拿不到参数名。
**解决方案：**
父 `pom.xml` 的 `maven-compiler-plugin` 配 `<parameters>true</parameters>`。
**预防措施：**
不继承 starter-parent 时默认开 `-parameters`；或 `@RequestParam` 显式写 `name`。

### [改编译配置不重编]

**时间：** 2026-06-17
**服务/模块：** 构建
**问题描述：**
加上 `-parameters` 后直接 `mvn test` 仍失败，像没生效。
**根本原因：**
Maven 增量编译只重编变化的源文件；只改了 pom，源码没变，复用了旧 class。
**解决方案：**
`mvn clean` 后再测。
**预防措施：**
凡改编译器/插件配置，先 `mvn clean`。

### [单模块跑找不到 common]

**时间：** 2026-06-17
**服务/模块：** id-generator / user-service 启动
**问题描述：**
`mvn -pl id-generator spring-boot:run` 报找不到 `com.nanyong:common:jar`。
**根本原因：**
`-pl` 单模块从本地仓库解析依赖，而内部模块 common 从未 install。
**解决方案：**
先 `mvn -DskipTests install`（装 common 到本地仓库），再 `spring-boot:run`。
**预防措施：**
单模块跑某服务前，先对依赖的内部模块或整个 reactor `install`。

### [curl localhost 全 502/404]

**时间：** 2026-06-17
**服务/模块：** 本地自测
**问题描述：**
服务已 Started 并注册 Nacos，但 `curl localhost:8001/...` 返回 502，网关 404，偶发 000。
**根本原因：**
环境设了 `HTTP_PROXY=HTTPS_PROXY=ALL_PROXY=http://127.0.0.1:65532`，curl 把 localhost 也发往代理。
**解决方案：**
`curl --noproxy '*' ...`（PowerShell 用 `curl.exe --noproxy "*"`）；或设 `NO_PROXY=localhost,127.0.0.1`。
**预防措施：**
本机自测一律带 `--noproxy`；PowerShell 里 `curl` 是 `Invoke-WebRequest` 别名，要用 `curl.exe`。

### [compose 端口被占用]

**时间：** 2026-06-17
**服务/模块：** docker-compose 基础设施
**问题描述：**
`docker compose up` 报 `ports are not available ... bind`，发生在 3306（MySQL）、8081（RocketMQ proxy）。
**根本原因：**
宿主机已有进程占用：3306 是本机原生 MySQL，8081 被其他进程占。
**解决方案：**
改宿主映射端口（容器内不变）：MySQL `3307:3306`，RocketMQ proxy `8089:8081`；服务连库用 3307。
**预防措施：**
选宿主端口前 `netstat -ano | grep ":<port>"` 查占用。

### [Testcontainers 卡死]

**时间：** 2026-06-17
**服务/模块：** id-generator 测试
**问题描述：**
带 Testcontainers 的测试停在 `Image name substitution will be performed ...` 数分钟无进展，`docker ps` 也无响应。
**根本原因：**
此前 C 盘被撑满（0 字节）把 Docker 引擎搞进半卡死状态，Testcontainers 连不上 daemon。
**解决方案：**
`taskkill //F //IM java.exe` 杀卡住进程；DAO 测试改用 **H2 内存库**（不依赖 Docker）；恢复 Docker 重启 Docker Desktop / `wsl --shutdown`。
**预防措施：**
保证 C 盘余量（迁 Docker 数据到 E 盘）；DAO 测试优先 H2，只有验 MySQL 方言才上 Testcontainers。

---

## 环境小记（非 bug，备查）

- PATH 上 `java` 可能是 JDK8/20，但 Maven 跑在 JAVA_HOME 指定的 JDK17（Azul）；全程用 `mvn` 即可。
- git 提示 `LF will be replaced by CRLF` 是 Windows 换行警告，非错误；嫌吵可加 `.gitattributes`（`* text=auto eol=lf`）。
- 服务注册 IP 可能是虚拟网卡（如 192.168.88.1）；多网卡机器可在 `application.yml` 配 `spring.cloud.nacos.discovery.ip` 显式指定。
