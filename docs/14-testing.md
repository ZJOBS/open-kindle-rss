# 14 — 测试策略与质量门禁

## 1. 目标

测试证明核心数据不重复、权限不越界、状态可恢复、EPUB 可读、投递结果诚实。测试实现与阶段验收同步，不以覆盖率百分比代替行为证据。本文定义后续代码项目应执行的测试；当前文档包自身只做链接/内容/压缩包一致性检查。

## 2. 分层

| 层 | 检查内容 | 外部依赖 |
|---|---|---|
| Domain 单元 | 状态转换、dedupe key、过滤优先级、时间窗口规则 | 无网络/DB |
| Adapter 单元 | Rome/Jsoup/Readability 适配、净化器、EPUB XML 封装 | fixture |
| Repository 集成 | 唯一键、迁移、全文索引、SKIP LOCKED/租约 | PostgreSQL 17 Testcontainers 或等价实例 |
| API 集成 | 登录、授权隔离、校验、分页、错误格式 | Spring test + DB |
| 作业集成 | Quartz JDBC 持久化、重复 trigger、misfire、恢复 | 独立测试 DB |
| E2E | 浏览器订阅→文章→收藏/搜索→预览→EPUB | 本地前后端和测试 SMTP sink |
| 实机验收 | SMTP 接收、Kindle 转换和阅读 | 用户的目标邮箱/设备 |

不需要把每层的全部场景放入慢速 E2E。单位测试提供确定性，集成和实机测试覆盖边界行为。

## 3. 关键场景

### 配置与 secret

- `_FILE` 注入只接受白名单变量（当前 `SPRING_DATASOURCE_PASSWORD_FILE`、`SMTP_PASSWORD_FILE`）；读取内容去掉末尾 CR/LF，保留其他字符；变量与文件冲突、缺失/空/超限文件、示例占位值均拒绝，错误与日志不包含 secret 内容。
- 启动集成测试验证文件中的数据库密码实际传给 Hikari 数据源；不向日志打印密码。SMTP 文件读取和冲突目前有 `SecretFileEnvironmentPostProcessorTest` 单测覆盖。

### 模块架构

- ArchUnit 只导入生产类（排除测试类），验证业务模块只使用 `domain/application/adapter` 分层包、模块间无循环、跨模块只依赖对方 `application`、`application` 不依赖本模块 `adapter`、`domain` 只依赖 JDK 与 `common`、`config`/`common` 不反向依赖业务模块。
- 新增模块、跨模块调用或新增顶层包时，架构测试必须随代码一起通过；不得通过放宽规则绕过分层。

### HTTP 错误边界

- `GlobalApiExceptionHandlerTest` 覆盖统一错误包络、字段验证、畸形 JSON、404/405/409/415/429/500 状态映射、内部错误信息不泄漏、请求 ID 响应头与 MDC 清理；后续新增公开端点须复用同一错误格式。

### 身份与授权

- 当前阶段 1.2 覆盖：邮箱规范化边界、允许列表外/禁用用户不生成 token、token 只存 SHA-256 哈希、默认 TTL、固定基础 URL 链接、本地 GreenMail SMTP sink 收到登录邮件、统一 202 防枚举、空白邮箱 400 验证错误。
- 当前阶段 1.3 覆盖：有效 magic link 一次性消费并创建会话、重放/过期/未知 token 与禁用用户返回统一 401、空白 token 400 验证错误、HttpOnly/Secure/SameSite=Lax Cookie 属性、会话默认 30 天 TTL、数据库只存会话令牌 SHA-256 哈希。
- 当前阶段 1.4 覆盖：有效会话访问 `/auth/me` 返回当前用户、会话过期时间与 `csrfToken` 并更新 `last_seen_at`；缺失/未知/已撤销/已过期 Cookie 与禁用用户统一返回 401 `UNAUTHENTICATED` 错误包络且不更新最近活跃时间；`/auth/logout` 仅撤销当前会话、清除 Cookie（`Max-Age=0`）；无 Cookie 登出幂等返回 204；verify 颁发的 Cookie 可直接认证 `/auth/me`；`SessionCookies` 单测覆盖 HTTP 公开地址不带 `Secure`、HTTPS 带 `Secure` 与 Cookie 读取边界。
- 当前阶段 1.5 覆盖：magic link 请求按邮箱、IP、全局固定窗口限流；超限返回 429 `RATE_LIMITED`、`Retry-After` 与匹配请求 ID；被限流请求不创建额外 token；窗口重置、不同 IP/邮箱组合与配置边界（非正数、超过 24h）由单元测试覆盖；未允许邮箱同样消耗 IP 限流，避免通过限流响应推断允许列表。
- 当前阶段 1 收尾覆盖（1.6/1.8/1.9）：
  - `CsrfTokensTest` 验证 CSRF 令牌由会话令牌确定性派生、不同会话令牌得到不同令牌、不包含原始令牌、常量时间比较拒绝空值。
  - `TwoUserIsolationIntegrationTest` 验证默认 `/api/v1/**` 受保护（未认证 401 `UNAUTHENTICATED`、匹配 `X-Request-Id`、无 `Set-Cookie`）；两个用户的 `/auth/me` 各自返回本人身份；写请求缺失/错误 CSRF 或使用另一用户 CSRF 令牌均 403 `CSRF_FAILED` 且不执行；有效 CSRF 命中测试端点；logout 缺 CSRF 被拒绝、成功后只撤销当前用户会话且另一用户仍可访问；公开 magic-link 端点不需要会话/CSRF。
  - `SessionAuthIntegrationTest` 验证带会话 Cookie 的 logout 必须提供匹配 `X-CSRF-Token`，否则 403 且会话不撤销；`GlobalApiExceptionHandlerTest`、`SessionAuthIntegrationTest` 验证 `Referrer-Policy: no-referrer`、`X-Content-Type-Options: nosniff`、`X-Frame-Options: DENY`、`/api/**` 的 `Cache-Control: no-store` 与 `Retry-After`。
- 当前阶段 1 收尾覆盖（前端）：`npm run test`（Vitest + Testing Library + jsdom）覆盖 API 客户端错误包络/`Retry-After`/401 会话过期事件/网络错误、未登录重定向 `/login`、登录请求 202/429 提示（含 `Retry-After` 秒数）、验证页在 `StrictMode` 下只提交一次 token 并立即清除地址栏查询参数。CI 工作流已加入 `npm run test`。
- 待覆盖：两个用户互相请求 subscription/entry favorite/batch/artifact ID 的越权隔离（阶段 2–6 随业务资源实现时补充）；多实例共享限流（当前为进程内计数）；真实浏览器 E2E 与 HTTPS 反向代理后的 Cookie/CSRF/单 IP 限流行为；Docker/Compose 启动验证（当前无 Docker，标阻塞）。
- 当前 Compose 基线检查：仓库提供 `compose.yaml`、前后端 Dockerfile、nginx.conf 与 `.dockerignore`，可静态审查配置；`docker compose config`、镜像构建和容器启动尚未实际执行，不能作为 AC-12/OPS-05 的通过证据。

### 数据库迁移与备注

- `DatabaseMigrationIntegrationTest` 断言 `V1__baseline.sql`、`V2__baseline_comments.sql` 均成功应用；`app` schema 除 `flyway_schema_history` 外的所有业务表与列均存在非空 PostgreSQL 注释。
- 已应用迁移不得改写；新增或修改表/列时通过新版本迁移同步数据库 `COMMENT`，并同步映射实体的类/字段备注。

### Feed 与正文

- RSS/Atom、多种日期、GUID 缺失、重复条目、内容更新、ETag 304、畸形 XML。
- HTTP timeout/404/429/500、重定向循环、大小超限、内容编码异常。
- SSRF：IPv4/IPv6 本机地址、私网、metadata、DNS rebinding、跨域重定向及编码绕过。
- 正文含脚本、事件属性、恶意 URL、表格、图片、中文和长文章；清理后不可执行。
- 单来源失败不会阻塞其他来源；超时后重试不会重复写条目。

### 过滤、搜索和收藏

- 大小写、空字段、包含/排除组合、来源级与用户全局规则、排序顺序。
- 未验证的规则配置被拒绝；规则预览与实际批次命中结果一致。
- 正文不可用时只搜索可得元数据；favorite 写入幂等，跨用户隔离。

### EPUB 和投递

- 符合 EPUB 包结构；mimetype 第一且 STORED；OPF/nav/XML 引用完整；没有脚本/危险远程资源。
- 中文、长标题、空作者、文章摘要回退、图片缺失、链接、多个条目和空批次。
- SMTP 接受、认证拒绝、附件超限、明确拒绝、连接超时结果不确定。
- 相同窗口 Quartz 重复触发只有一批次；SMTP uncertain 不被自动标失败后再次发送。

### 调度与恢复

- 应用在抓取/构建/发送各阶段重启，重启后租约/状态收敛。
- misfire、时区跨日、DST 跳时/重复、迟到 feed 项、规则变更版本。
- 单作业异常、DB 不可用、积压限速、计划 disable/enable。

## 4. Fixture 和测试环境

- 使用仓库内固定 RSS、Atom、HTML、图片 fixture，不请求真实站点作为常规自动测试依赖。
- 邮件测试使用本地 SMTP sink（当前测试依赖 GreenMail 2.1.18，动态端口启动）；测试不得发送给真实 Kindle 邮箱或外部 SMTP。
- 时间使用注入 Clock 和固定 IANA zone；不使用 `sleep` 等待计划任务。
- Testcontainers 镜像版本固定到 PostgreSQL 17 兼容版本；生产迁移要用同类版本验证。无 Docker 的本地开发可使用仓库已配置的 Zonky `embedded-postgres` 固定 PostgreSQL 17 二进制启动临时实例；不得用 H2 替代 PostgreSQL 执行迁移或仓库测试。
- 安全测试的公网访问需隔离测试域名，避免探测真实内网。

## 5. CI 质量门禁

每次 PR/阶段提交至少执行：格式/静态检查、后端构建与单测、前端 lint/测试/类型检查/构建、数据库迁移集成测试、API/授权测试、EPUB 校验、安全依赖扫描。CI 工作流当前运行后端 `./mvnw -B verify`，前端 `npm ci`、`npm run lint`、`npm run test`、`npm run build`；Docker/镜像构建与 EPUB 校验在后续阶段或目标环境中补充。单个门禁不适用于阶段时，记录原因和替代证据。

测试结果必须是实际命令输出；agent 不得声称跳过的项目已通过。阶段验收分档见 docs/16。

## 6. 追踪

需求条目以 docs/16 中的验收 ID 为主键，测试或手工验证记录指向 ID、环境、日期、结果和缺陷。原版对照项另记录来源和证据，不与系统实现测试混淆。
