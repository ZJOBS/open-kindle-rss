# 17 — 实施状态

## 当前状态

**状态：** 阶段 1 进行中（阶段 0 已完成的基线保留，Compose/真实容器验证仍因无 Docker 阻塞）。阶段 1.1 统一 API 错误格式与请求关联 ID 已完成；认证、业务页面和业务功能尚未实现。

**最近更新：** 2026-12-17

## 阶段状态

| 阶段 | 状态 | 证据/链接 | 阻塞或备注 |
|---|---|---|---|
| 0 验证与架构基线 | 进行中（0.1 框架骨架；0.2 数据层基线；Lombok 接入；环境样例与数据库密码 `_FILE` 读取；模块依赖规则/ArchUnit 已完成） | [open-kindle-rss-backend/](../open-kindle-rss-backend/)、[open-kindle-rss-frontend/](../open-kindle-rss-frontend/)、[DEVELOPMENT.md](../DEVELOPMENT.md)、[.env.example](../.env.example)、[ADR-0004](decisions/ADR-0004-engineering-baseline.md)、[docs/03](03-architecture.md)、[ModuleArchitectureTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/architecture/ModuleArchitectureTest.java)、[V1__baseline.sql](../open-kindle-rss-backend/src/main/resources/db/migration/V1__baseline.sql) | Compose/真实容器验证待做；其他 secret `_FILE` 随对应模块实现；原版行为仍 TBD |
| 1 骨架与身份 | 进行中（1.1 统一 API 错误格式与请求关联 ID 已完成） | [GlobalApiExceptionHandler.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/common/web/GlobalApiExceptionHandler.java)、[GlobalApiExceptionHandlerTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/common/web/GlobalApiExceptionHandlerTest.java) | 认证、会话、前端页面待做；本地 Compose 待 Docker 环境验证 |
| 2 目录与订阅 | 未开始 | TBD | 发现目录数据来源待验证 |
| 3 轮询与条目 | 未开始 | TBD | — |
| 4 正文/搜索/规则/收藏 | 未开始 | TBD | 过滤语义待验证 |
| 5 EPUB 3 | 未开始 | TBD | 目标 Kindle 渲染待验证 |
| 6 SMTP/手动投递 | 未开始 | TBD | 需要用户自有 SMTP 和 Kindle 地址 |
| 7 自动计划/恢复 | 未开始 | TBD | “当天”窗口和 DST 策略待定 |
| 8 NAS 发布 | 未开始 | TBD | 目标机型/资源未确认 |

## 待验证项

维护 docs/02-functional-rules.md 中 V-01 至 V-10 的状态。每条记录：验证人、日期、目标版本/环境、步骤、结果、证据位置、对应需求/API/数据模型变更。如无法验证，保持 TBD 并写采用的临时行为及原因。

当前 V-01 至 V-10 均保持 TBD，本任务未改变任何原版行为假设。

## 决策记录

| 日期 | 决策 | ADR | 影响 |
|---|---|---|---|
| 本设计包 | 模块化单体作为部署形态 | decisions/ADR-0001-modular-monolith.md | 单体模块边界 |
| 本设计包 | 处理管线采用持久化状态与幂等步骤 | decisions/ADR-0002-processing-pipeline.md | RSS/正文/调度 |
| 本设计包 | 邮件投递结果保留不确定状态 | decisions/ADR-0003-kindle-delivery.md | 批次/邮件重试 |
| 2026-12-16 | 工程与构建基线 | decisions/ADR-0004-engineering-baseline.md | 构建工具、迁移、前端、HTTP client、EPUB |
| 2026-12-17 | 构建/运行基线同步为 Java 25；无 Docker 的本地测试采用固定版本嵌入式 PostgreSQL 17 | decisions/ADR-0004-engineering-baseline.md（已更新） | POM、`.java-version`、CI、开发文档与测试栈 |
| 2026-12-17 | 后端接入 Lombok：Java 25 显式注解处理、optional 编译期依赖、重打包排除 | decisions/ADR-0004-engineering-baseline.md（已更新） | POM、identity 实体样板代码 |
| 2026-12-17 | 统一 API 错误包络、服务端生成 `X-Request-Id`、内部异常脱敏 | docs/06-api.md（无新增 ADR） | `common.web`、HTTP 错误处理 |

## 变更记录

### 2026-12-17 — 阶段 1.1 统一 API 错误格式与请求关联 ID

**完成内容：**

- 新增 `common.web` 基础组件：`ApiError`/`ApiErrorResponse` 定义 docs/06 错误包络 `{ "error": { code, message, requestId, retryable } }`；`ApiException` 承载声明式预期失败；`RequestIdFilter` 为每个请求生成 UUID 请求 ID，写入响应头 `X-Request-Id` 和日志 MDC，并在请求结束时清理；`GlobalApiExceptionHandler` 统一映射字段验证、畸形 JSON、未知路径、方法不允许、媒体类型不支持、不可接受、`ApiException` 与未预期异常。
- 未预期异常只返回通用 500 `INTERNAL_ERROR`，不以异常消息、堆栈、SQL 或类名响应；日志仅记录 `requestId` 与异常类型。错误响应不暴露内部细节；`requestId` 响应体与响应头一致。
- 同步更新 `docs/03`（`common.web` 的职责边界）、`docs/06`（已实现状态与错误码说明）、`docs/14`（错误边界测试）和 `DEVELOPMENT.md` 目录说明。

**实际执行的验证：**

- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B test -Dtest=GlobalApiExceptionHandlerTest` → `Tests run: 8, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`；覆盖字段验证 400、409/429 声明错误、畸形 JSON 400 不泄漏解析器细节、未预期异常 500 不泄漏内部消息、未知路径 404、415、405、成功请求的 `X-Request-Id` 与 MDC 匹配及清理。
- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 42, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`；包含既有迁移、identity 持久化、secret、健康端点、架构测试及新增错误处理测试。

**未验证或阻塞：**

- 尚未实现认证端点，因此 401/403/422 以及安全过滤器链产生的错误尚未接入；当前分支未配置认证/CSRF，不能视为已受保护。
- 未编写 OpenAPI/接口实现；本次仅完成跨切面 HTTP 错误边界。未修改数据库、前端或依赖版本；未重跑前端检查，Docker/Compose/真实容器与远程 CI 仍未执行。
- 原版行为 V-01 至 V-10 保持 TBD。

**TBD/ADR 变化：** 未新增 ADR；错误格式落实 docs/06 现有契约，`common.web` 在 `docs/03` 允许的 `common` 边界内。V-01 至 V-10 无变化。

**下一步入口条件：** 用户检查并提交本任务后，按阶段 1 继续下一小任务（登录请求/magic link 与邮件测试 sink 等）；不得跳过单用 token、限流、用户隔离和 secret 不回显验收。

### 2026-12-17 — 模块依赖规则与 ArchUnit 架构测试

**完成内容：**

- 在后端测试依赖加入 ArchUnit `1.5.1`，新增 `ModuleArchitectureTest`，只导入生产类并按 docs/03 固化规则：
  - 生产代码必须位于已定义业务模块的 `domain`/`application`/`adapter` 分层，或 `config`/`common`；根包只允许 Spring Boot 启动类。
  - 业务模块之间不得有循环依赖；跨模块依赖只能访问对方 `application` 包，禁止直接访问 `domain` 或 `adapter`。
  - `domain` 只依赖 JDK、自身 `domain` 与受限 `common`；`application` 不依赖本模块 `adapter`；`config`/`common` 不反向依赖业务模块。
- 按上述分层迁移 identity 持久化代码：`AppUser`、`LoginToken`、`UserSession` 与三个 Spring Data JPA 仓库从 `identity.domain`/`identity.repository` 移至 `com.openkindlerss.identity.adapter.persistence`；`UserStatus`、`LoginTokenDeliveryStatus` 保留在 `com.openkindlerss.identity.domain`。现有表结构、映射、仓库接口和运行时行为不变，相关集成测试导入同步更新。
- 更新 `docs/03-architecture.md`、`docs/14-testing.md` 与 `DEVELOPMENT.md` 的包布局、依赖方向和架构测试说明。

**实际执行的验证：**

- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B test -Dtest=ModuleArchitectureTest` → `Tests run: 7, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。
- 临时加入一个 `catalog.application` 类直接依赖 `identity.adapter.persistence.AppUser` 后运行同一架构测试 → 在 `crossModuleDependenciesTargetApplicationPackagesOnly` 产生 1 个失败并报告违规依赖；临时类移除后规则重新通过，证明跨模块限制实际生效。
- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 34, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`；包含 `ModuleArchitectureTest` 7 项及既有迁移、identity 持久化、secret 和健康端点测试。
- 既有 identity 持久化集成测试在迁移包后通过，确认 JPA 实体与仓库扫描、唯一约束行为未改变。

**未验证或阻塞：**

- 当前只有 identity 一个业务模块有生产类；其余模块的规则在对应模块首次出现代码时才会实际匹配类并开始约束。
- 本次未修改数据库迁移、配置、前端或运行时业务接口；未重跑前端检查，未重新执行 Docker/Compose 验证；远程 CI 仍未执行。
- 原版行为 V-01 至 V-10 保持 TBD。

**TBD/ADR 变化：** 未新增 ADR；落实 ADR-0001/ADR-0004 的包级模块化要求，并细化 docs/03 的当前约定。V-01 至 V-10 无变化。

**下一步入口条件：** 用户检查并提交本任务后，进入阶段 0 剩余事项（Compose/真实容器验证，需要 Docker 或用户认可的环境）或按用户指定进入阶段 1。

### 2026-12-17 — 环境样例与数据库密码 `_FILE` 读取

**完成内容：**

- 新增根目录 `.env.example`：包含数据源 URL/用户名、`SPRING_DATASOURCE_PASSWORD` 与 `SPRING_DATASOURCE_PASSWORD_FILE` 二选一注释、连接池和端口示例；说明 `.env` 不会被应用自动加载，需由 shell/Compose 注入；占位 secret 为 `change-me`。
- `.gitignore` 增加 `.env`、`.env.*`、`!.env.example` 和 `secrets/` 规则，避免本地配置与 secret 文件进入版本控制。
- 新增 `SecretFileEnvironmentPostProcessor` 并通过 `META-INF/spring.factories` 注册为 Spring Boot `EnvironmentPostProcessor`，在数据源绑定前读取白名单中的 `_FILE` secret（当前仅 `SPRING_DATASOURCE_PASSWORD_FILE`）。遵循 `docs/12`：与直接 `SPRING_DATASOURCE_PASSWORD` 互斥；文件需为 UTF-8 普通文件、非空且不超过 64 KiB；仅移除末尾 CR/LF 并保留其他字符；拒绝示例占位值 `change-me`；异常只指出变量名，不输出值，也不修改 `SPRING_DATASOURCE_PASSWORD` 以外的 secret。
- 新增 `SecretFileEnvironmentPostProcessorTest`（10 个测试）：文件加载与换行处理、未配置文件时保持不变、合法直接变量不被覆盖、直接变量/文件占位值拒绝且不泄漏、直接变量与文件冲突、缺失文件、空文件、超限文件、忽略未纳入白名单的 `SMTP_PASSWORD_FILE`。
- 新增 `SecretFileStartupIntegrationTest`：通过真实 `SpringApplication` 启动，使用命令行传入 `SPRING_DATASOURCE_PASSWORD_FILE`，确认 Spring 环境与 `HikariDataSource` 均获得文件中的密码，并在嵌入式 PostgreSQL 17 上完成上下文启动；同时保留单元测试中不依赖 Spring 内置工厂实例化的做法（首次注册断言会触发 Boot 内置处理器加载问题，已改为实际启动验证）。
- 同步更新 `DEVELOPMENT.md`、`docs/12-configuration-security.md`、`docs/11-deployment-nas.md` 和 `docs/14-testing.md` 的配置、secret 与测试说明。

**实际执行的验证：**

- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 27, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`；日志确认嵌入式 PostgreSQL 17.12.0 启动、Spring 应用上下文启动并在 Hikari 中使用 secret 文件密码。
- `git check-ignore -v .env .env.local .env.example secrets/db_password` → `.env`、`.env.local`、`secrets/db_password` 命中忽略规则；`.env.example` 命中否定规则并在 `git status` 中显示为未跟踪文件。
- 全仓库检索旧项目名（大小写不敏感，排除 `.git`、`node_modules`、`target`、`dist`）→ 无匹配。

**未验证或阻塞：**

- 本机无 Docker；Compose、容器启动、真实容器网络和外部独立 PostgreSQL 实例启动仍未验证。
- 启动集成测试使用嵌入式 PostgreSQL 17.12.0；未验证密码认证受保护的独立数据库，嵌入式实例上的连接认证行为不代表生产数据库的认证配置。
- 只实现了数据库密码的 `_FILE` 读取；`SMTP_PASSWORD_FILE` 等其他 secret 尚未实现，会在对应模块阶段加入白名单并补充测试。
- 本次只验证精确的示例占位值 `change-me`（忽略大小写及首尾空白）被拒绝，尚未实现通用密码强度/泄露检测。
- 本次未修改前端，未重跑前端检查；远程 CI 仍未执行；原版行为 V-01 至 V-10 保持 TBD。

**TBD/ADR 变化：** 未新增 ADR；按 `docs/12-configuration-security.md` 落地配置与 secret 约束；V-01 至 V-10 无变化。

**下一步入口条件：** 用户检查并提交本任务后，再进入阶段 0 剩余事项（模块依赖规则/ArchUnit、Compose；Compose 验证需要 Docker 或用户认可的环境）或按用户指定进入阶段 1。

### 2026-12-17 — 后端接入 Lombok

**完成内容：**

- `open-kindle-rss-backend/pom.xml` 新增 `org.projectlombok:lombok`（`optional=true`，版本由 Spring Boot BOM 管理，当前 1.18.46）。
- 为 `maven-compiler-plugin` 增加 `annotationProcessorPaths` 显式注册 Lombok；`spring-boot-maven-plugin` 配置排除 Lombok，防止进入最终可执行 jar。
- `AppUser`、`LoginToken`、`UserSession` 改用类级 `@Getter`/`@Setter`，删除手写 getter/setter；未使用 `@Data`，保持 JPA 实体相等性/字符串语义不变。
- 更新 ADR-0004 记录 Lombok 使用约束。

**实际执行的验证：**

- 首次执行 `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` 失败：JDK 25 下未显式注册注解处理器，测试编译找不到 Lombok 生成的访问器。
- 增加 `annotationProcessorPaths` 后重新执行同一命令 → `Tests run: 16, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。
- `jar tf target/open-kindle-rss-0.1.0-SNAPSHOT.jar | grep -i lombok` → 无匹配，确认 Lombok 未打入可执行 jar。
- `javap -classpath target/classes com.openkindlerss.identity.domain.AppUser` → 已生成 `getId`/`getEmailNormalized` 等 getter/setter。

**未验证或阻塞：**

- 本任务未改动前端与数据库结构，未重跑前端检查；沿用既有证据。
- 未在远程 CI 运行，未验证其他平台；Lombok 仅作为编译期依赖，无运行时新增配置。
- 原版行为 V-01 至 V-10 保持 TBD。

**TBD/ADR 变化：** ADR-0004 增补 Lombok 使用约束；V-01 至 V-10 无变化。

**下一步入口条件：** 用户检查并提交本任务后，再处理下一子任务。

### 2026-12-17 — 阶段 0.2 PostgreSQL 17 + Flyway + Spring Data JPA 数据层基线

**完成内容：**

- 按用户要求将项目构建/运行基线从 Java 21 同步为 Java 25：`pom.xml` 使用 `java.version=25`、`maven.compiler.release=25`，并同步 `.java-version`、CI、README、AGENTS、DEVELOPMENT、概览和 ADR 记录。
- 后端依赖新增 `spring-boot-starter-data-jpa`、`flyway-core`、`flyway-database-postgresql`、`postgresql` 运行时驱动；测试范围加入 Zonky `embedded-postgres` 2.2.3，并通过 OS profile 固定 PostgreSQL 17.12.0 二进制。
- 数据源配置改为环境变量驱动：`SPRING_DATASOURCE_URL`、`SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_PASSWORD`、`DB_POOL_MAX_SIZE`、`DB_POOL_MIN_IDLE`；Hikari 连接池设置连接/校验超时。仓库未写入真实密码。
- Flyway 从 `classpath:db/migration` 对 `app` schema 执行纯 SQL 迁移，校验迁移命名并自动创建 schema；Hibernate 配置 `open-in-view=false`、`ddl-auto=validate`、UTC 时区和默认 schema，不通过 JPA 自动建表或改表。
- `V1__baseline.sql` 建立 `app` schema 和 15 张业务表（`app_user`、`login_token`、`user_session`、`user_feed_group`、`feed_source`、`subscription`、`feed_entry`、`article_content`、`filter_rule`、`favorite`、`delivery_plan`、`delivery_batch`、`delivery_batch_item`、`delivery_attempt`、`poll_run`）：UUID 主键、UTC `timestamptz`、外键、状态/数值 CHECK 约束、唯一键与文档要求的索引。
- 通过部分唯一索引保证自动批次 `(user_id, window_start, window_end, plan_version)` 唯一、手动批次 `(user_id, trigger_request_id)` 幂等；CHECK 约束要求 MANUAL 批次必须带 `trigger_request_id` 且 `window_end > window_start`。这为 AC-08 提供数据库约束基础，批次业务服务与并发/重启测试尚未实现。
- `app_user.email_normalized` 使用 `varchar(320)` 唯一约束，未引入 CITEXT 扩展；邮箱规范化由应用后续实现。
- 新增 identity 模块 JPA 映射：`AppUser`、`LoginToken`、`UserSession` 实体、对应状态枚举与 Spring Data JPA 仓库（`AppUserRepository`、`LoginTokenRepository`、`UserSessionRepository`）。其他业务表暂不映射实体，随对应模块阶段补充，避免一次性生成未实现模块的持久化代码。
- Actuator 保持仅暴露 `health`、`show-details=never`；readiness 分组显式包含 `readinessState` 与 `db`，数据库不可用时 readiness 不返回 `UP`；liveness 仍只表示进程存活（对应 OPS-04 的当前实现基础，尚未做数据库故障注入测试）。
- 测试支撑：`PostgresIntegrationTest` 每个测试 JVM 启动一个临时 PostgreSQL 17.12.0 实例并通过动态属性注入数据源；原有 context/健康端点测试改为使用真实 PostgreSQL，新增迁移、身份仓库唯一约束、批次部分唯一索引/CHECK 约束集成测试。

**实际执行的验证：**

- 在 macOS arm64、Java 25.0.2 环境首次运行 `./mvnw -B test` 时，旧测试因尝试连接本机 `127.0.0.1:5432` 而失败；改为嵌入式 PostgreSQL 测试支撑后修复。
- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 16, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（包含 9 个主源码文件与 6 个测试源码文件编译；测试覆盖迁移、15 张业务表、timestamptz、身份实体读写与唯一约束、批次唯一/CHECK 约束、应用上下文与健康端点）。
- 上述测试日志确认实际使用嵌入式 PostgreSQL 17.12.0（`aarch64-apple-darwin`），Flyway 成功应用 V1，Hibernate `ddl-auto=validate` 初始化通过；第二个 Spring 测试上下文复用同一数据库时 Flyway 校验版本 1 已是最新。
- 全仓库检索旧项目名（大小写不敏感，排除 `.git`、`node_modules`、`target`、`dist`）→ 无匹配。
- 本任务未修改前端源码，因此未重跑前端 format/lint/build；沿用阶段 0.1 的前端检查证据。

**未验证或阻塞：**

- 本机无 Docker，且未安装独立 `psql`/PostgreSQL 服务；Docker Compose、容器启动、真实容器网络和独立 PostgreSQL 实例启动未执行。数据层仅在嵌入式真实 PostgreSQL 17.12.0 上验证，未使用 H2 或 mock 替代。
- 嵌入式 PostgreSQL 测试二进制仅在 macOS arm64 实际运行；Linux/macOS x86_64 profile 已配置但本环境未执行，GitHub Actions 工作流尚未在远程实际运行。
- `_FILE` secret 文件加载、`SPRING_DATASOURCE_PASSWORD_FILE`、`.env.example` 与 Compose 文件尚未实现；当前数据库密码通过 `SPRING_DATASOURCE_PASSWORD` 环境变量读取（`_FILE` 与 `.env.example` 已在同日后继任务完成，Compose 仍待做）。
- 其他 12 张业务表尚无 JPA 实体/仓库和服务层；无 API、登录、业务页面或邮件投递实现。
- 原版行为 V-01 至 V-10 仍未验证，保持 TBD；未默认开启匿名注册或真实 Kindle 邮件发送。

**TBD/ADR 变化：** ADR-0004 已记录 Java 25 基线更新与嵌入式 PostgreSQL 17 本地测试回退方案；新增实现采用应用规范化文本列而非 CITEXT 扩展；V-01 至 V-10 无变化。未新增微服务、消息代理或额外基础设施前提。

**下一步入口条件：** 用户检查并提交本任务后，进入阶段 0 剩余配置/环境基线与最小验证（`.env.example`、secret `_FILE` 读取或明确的注入方式、模块依赖规则/ArchUnit、Compose；Compose 验证需要 Docker 或用户认可的环境），或按用户指定先进入阶段 1 登录/会话功能。在这些入口条件完成前不进入下一阶段业务实现。

### 2026-12-16 — 阶段 0.1 前后端框架骨架（历史记录：Java 基线已于 0.2 升级为 25）

**完成内容：**

- 新增 ADR-0004，固定 Maven 3.9.9、Spring Boot 3.5.16、Java 21、Flyway、Spring Data JPA + JdbcTemplate、Vite 8 + React 19 + Ant Design 6、Apache HttpClient 5、自研 EPUB 3 和测试栈。
- 后端：Maven Wrapper、最小 Spring Boot 服务、Actuator liveness/readiness；仅暴露 health，`show-details=never`。
- 前端：Vite + React + TypeScript + Ant Design SPA 骨架；系统状态页通过 Vite 代理读取后端 readiness；404 页面。
- 目录统一命名为 `open-kindle-rss-backend` 与 `open-kindle-rss-frontend`，同步更新构建命令、CI、忽略规则和文档链接。
- 项目标识统一为 `open-kindle-rss`：Java 包改为 `com.openkindlerss`，Maven `artifactId` 改为 `open-kindle-rss`，前端包名改为 `open-kindle-rss-frontend`，移除全部旧项目名字样。
- 工程基础：根 `.gitignore`、`.editorconfig`、`.java-version`、`DEVELOPMENT.md`、GitHub Actions CI 配置（后端 `verify`、前端 lint/build）。
- 前端使用 oxlint + Prettier；后端编译目标 `--release 21`。

**实际执行的验证：**

- `cd open-kindle-rss-backend && JAVA_HOME=<jdk21> ./mvnw -B clean verify` → `Tests run: 4, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。
- `cd open-kindle-rss-frontend && npm run format:check` → 所有文件符合 Prettier。
- `cd open-kindle-rss-frontend && npm run lint` → 通过，无警告。
- `cd open-kindle-rss-frontend && npm run build` → TypeScript 检查与 Vite 构建通过。
- 手工联调：后端监听 18080、Vite 监听 15173；`GET http://127.0.0.1:15173/actuator/health/readiness` 经代理返回 `{"status":"UP"}`；首页标题为 `Open Kindle RSS`。

**未验证或阻塞：**

- 本机未安装 Docker，PostgreSQL/Flyway/Compose 尚未实现和验证。
- CI 工作流已加入配置，但尚未在远程仓库实际运行。
- 前端目前只有系统状态页，无登录、订阅、文章或投递页面。
- 原版行为 V-01 至 V-10 仍未验证，保持 TBD。

**TBD/ADR 变化：** 新增 ADR-0004；Flyway、ORM、HTTP client 和 EPUB 方案已定案，但尚未落地代码。

## 变更日志模板

~~~text
日期：YYYY-MM-DD
阶段：
改动：
验收 ID：
实际执行的构建/测试/手工检查：
结果及证据：
未执行项/原因：
TBD 或 ADR 变化：
遗留问题：
下一阶段入口条件：
~~~

不得将自动生成的设计内容标记成已实现；更新状态前检查实际代码、迁移和运行证据。
