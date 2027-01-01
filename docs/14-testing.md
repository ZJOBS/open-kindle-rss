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

### OpenAPI 3 与 Swagger UI

- 当前任务（2026-12-27）覆盖：
  - `OpenApiPropertiesTest`（4 项）：默认禁用、默认路径为 `/api/v1/openapi`、`/api/v1/swagger-ui.html` 且关闭时匿名查看模式为空；合法自定义 `/api/v1/` 路径通过并生成对应匿名只读模式（含 `.yaml`、`swagger-config`、同目录 `swagger-ui/**`）；启用后默认仅暴露文档与 UI 只读模式；拒绝 `null`/空/越出 `/api/v1/`（如 `/v3/api-docs`）、`..` 遍历、查询串、尾斜杠、空白、重复斜杠以及两路径相同。
  - `OpenApiSpringdocAlignmentConfigurationTest`（3 项）：`springdoc.*` 开关/路径与 `openapi.*` 对齐（含大小写/空白容忍）时通过；通过 `springdoc.api-docs.enabled`/`springdoc.swagger-ui.enabled` 绕过 `openapi.enabled`、缺少值或仅开启一侧时启动校验拒绝；通过直接设置 `springdoc.*.path` 越出 `/api/v1/` 或偏离 `openapi.*` 时拒绝。
  - `OpenApiDisabledIntegrationTest`（1 项，嵌入式 PostgreSQL 17.12.0 + MockMvc）：默认配置下 `/api/v1/openapi`、`/api/v1/openapi/swagger-config`、`/api/v1/swagger-ui.html`、`/api/v1/swagger-ui/index.html`、`/v3/api-docs`、`/swagger-ui/index.html`、`/webjars/swagger-ui/index.html` 均返回 404。
  - `OpenApiIntegrationTest`（3 项，嵌入式 PostgreSQL 17.12.0 + MockMvc，`openapi.enabled=true`）：（1）匿名访问业务端点 `/api/v1/auth/me`、`/api/v1/catalog/feeds`、`/api/v1/entries`、`/api/v1/filter-rules`、`/api/v1/delivery/batches` 以及写请求 `POST /api/v1/filter-rules` 仍返回 401 `UNAUTHENTICATED`、`retryable=false` 并携带 `X-Request-Id`；默认公开路径 `/webjars/swagger-ui/index.html`、`/webjars/swagger-ui/swagger-ui-bundle.js`、`/v3/api-docs`、`/v3/api-docs/swagger-config`、`/swagger-ui.html`、`/swagger-ui/index.html` 均 404。（2）不携带 Cookie 可读取 200 `/api/v1/openapi`（`Cache-Control: no-store`、安全响应头），断言 OpenAPI 3.x、标题/版本/描述、相对 server `/`、`cookieSession` Cookie 安全方案、公开认证与受保护端点清单、受保护操作声明 `cookieSession` 而 `magic-link`/`verify` 不声明、受保护写操作与 `logout` 声明 `X-CSRF-Token` 头（`logout` 非必填、其余必填）、`magic-link` 无 CSRF 参数、所有操作无内部 `session` 查询参数、契约不含内部 `AuthenticatedSession`/`UserAccount` schema；断言 7 个控制器标签、每个操作均有标签/摘要/说明/唯一 `operationId`/参数说明，每个公开 schema 及字段均有说明，重名请求模型已拆分为 `FilterRule*`/`Subscription*`/`DeliveryPreviewRequest` 且过滤规则 PATCH 不暴露内部 `subscriptionIdPresent`；匿名读取 `/api/v1/openapi.yaml`、`/api/v1/openapi/swagger-config`（`url` 指向 `/api/v1/openapi`）、`/api/v1/swagger-ui.html`（302 重定向到 `/api/v1/swagger-ui/index.html`）、UI 页面、`swagger-initializer.js`（含正确 `swagger-config` 地址）和 `swagger-ui-bundle.js` 均成功且带 `no-store`/安全响应头。（3）运行时契约与版本化快照 `docs/openapi/open-kindle-rss-v1.json` 深度相等，且快照不包含 `password`、`secret`、示例邮箱或测试会话值。
  - `OpenApiCustomPathIntegrationTest`（1 项，嵌入式 PostgreSQL 17.12.0 + MockMvc，自定义 `openapi.api-docs-path=/api/v1/docs/openapi.json`、`openapi.swagger-ui-path=/api/v1/docs/ui.html`）：匿名可读取自定义文档、`swagger-config`、UI 重定向、`/api/v1/docs/swagger-ui/index.html` 与初始化脚本，业务端点 `/api/v1/auth/me` 仍 401，默认文档路径 `/api/v1/openapi` 404。
  - 说明：当前通过 MockMvc 验证 HTML/JS/资源响应与匿名查看/业务保护边界；未在真实浏览器中加载 Swagger UI，也未在容器/反向代理环境验证。文档与 UI 资源端点仅提供只读文档内容，不修改业务数据，Swagger UI 不自动派生 CSRF 令牌，实际业务 API 调用仍受会话/CSRF 校验。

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
- 前端单页 SPA 覆盖（2027-01-01，Vitest 5.1.2 + Testing Library + jsdom，全部 mock `fetch`，不依赖真实后端/登录邮箱/SMTP）：`npm run test` 通过 7 个测试文件 20 项（既有 `App.test.tsx` 4 项 + `api/client.test.ts` 5 项 + 页面 11 项）。页面测试覆盖：文章库加载列表/切换收藏 `PUT` 携带 `X-CSRF-Token`/打开详情抽屉并请求条目详情；订阅管理加载订阅与条目数/启停 `PATCH` 携带 CSRF/发现 Feed 后弹窗内订阅来源（`POST /api/v1/catalog/discover` 与 `POST /api/v1/subscriptions`）；投递页保存计划强制重新输入完整 Kindle 邮箱并提交完整字段（`PUT /api/v1/delivery-plan`）/已发送批次重发前必须勾选确认并提交 `{ confirmResend: true }`/批次详情受保护 EPUB 下载；过滤规则新建全局规则提交 `subscriptionId: null` 与 CSRF/预览/启停/删除 204；系统设置运维摘要/暂停与确认核查后恢复/恢复扫描/清理必须先 dry-run 且勾选确认提交 `{ confirmApply: true }`/隐私删除勾选确认提交 `{ confirmDelete: true }` 并在返回时回到登录页。`npm run lint` 0 错误 0 警告、`npm run build` 成功（`dist/assets/index-*.js` 约 900.87 kB，存在 chunk 体积警告）、`npm run format:check` 通过。未执行真实浏览器 E2E、页面手工/响应式/无障碍验收与真实后端联调；测试运行存在 jsdom 下载导航提示与 Ant Design 6 弃用属性 stderr 警告（不影响通过）。
- 当前阶段 2 后端覆盖（目录、发现、订阅）：
  - `FeedUrlPolicyTest`（7 项）：URL 规范化、非法 scheme/凭据/控制字符/端口/超长、localhost 等保留主机名、IPv4/IPv6 公网与私网/回环/CGNAT/metadata/文档/组播/IPv4-mapped 地址拒绝、DNS 失败分类。
  - `SafeFeedFetcherTest`（7 项）：重定向后重新校验目标、私网重定向与 HTTPS→HTTP 降级拒绝、重定向次数上限、404/503 错误与可重试标记、执行前阻断私网目标、连接时 DNS 阻断/超时映射、声明长度与未知长度流式响应体上限、响应 `Content-Type` 保留并规范化 `charset`（`text/xml;charset=UTF-8`/`text/html; charset=gbk`）。
  - `ValidatingDnsResolverTest`（1 项）：公网地址通过、连接时解析到回环或混合私网地址被阻断。
  - `RomeFeedParserTest`（6 项，含阶段 3 条目与字符集用例）：RSS 2.0、Atom、畸形 XML/HTML/空响应、DOCTYPE/外部实体拒绝、`text/xml; charset=UTF-8` 中文 RSS 解码、条目字段与日期映射。
  - `JsoupAlternateFeedDiscovererTest`（2 项）：绝对化/过滤非 HTTP/去重与候选数量上限。
  - `FeedDiscoveryServiceTest`（5 项）：直接 Feed 发现 upsert 不创建订阅、HTML 候选发现并保存最终重定向 URL、无候选 422 `FEED_NOT_FOUND`、畸形解析 422 `FEED_PARSE_FAILED`、非法/阻断 URL 不触发抓取。
  - `CatalogCursorTest`（2 项）：游标编解码往返、格式/长度非法拒绝。
  - `CatalogSubscriptionIntegrationTest`（5 项，真实嵌入式 PostgreSQL 17.12.0 + MockMvc + 假抓取器/解析器）：目录/发现/订阅路由未认证 401；手动发现 upsert 不创建订阅、重复发现 `created=false`、CSRF 缺失 403、非法/SSRF URL 400、畸形/无候选 422；目录分页游标、搜索、`%` 通配符转义、`subscribed`/`subscriptionId` 按用户隔离、分页参数错误；订阅创建/幂等/列表隔离/PATCH（启停、重命名、清除）/PATCH 空更新 400/状态条目数/CSRF 拒绝/DELETE 204 幂等与保留共享源/不存在源 404；批量操作逐项结果、部分成功、重复订阅 `created=false`、越权只返回逐项错误、批量上限 400、未知操作逐项 `INVALID_OPERATION`、CSRF 403。
  - 说明：集成测试注入 `@Primary` 假抓取器与 DNS 解析器，不访问外网；真实公网 Feed 已由 2026-12-31 `https://www.tmtpost.com/rss.xml` 单次验证并发现/修复 `charset` 丢失缺陷（见 docs/17）；真实 HTTP 重定向服务器、DNS rebinding 实测与容器出站策略未执行。
- 待覆盖：多实例共享限流（当前为进程内计数）；真实浏览器 E2E 与 HTTPS 反向代理后的 Cookie/CSRF/单 IP 限流行为；前端页面已有组件测试（mock `fetch`），真实后端联调与浏览器 E2E 待执行；Docker/Compose 启动验证（当前无 Docker，标阻塞）。跨用户 entry/favorite 越权隔离已在阶段 4.2、batch 详情/取消隔离已在阶段 5.2、artifact 下载隔离已在阶段 5.3、发送/重发隔离已在阶段 6 集成测试覆盖。
- 当前 Compose 基线检查：仓库提供 `compose.yaml`、前后端 Dockerfile、nginx.conf 与 `.dockerignore`，可静态审查配置；`docker compose config`、镜像构建和容器启动尚未实际执行，不能作为 AC-12/OPS-05 的通过证据。

### 数据库迁移与备注

- `DatabaseMigrationIntegrationTest`（13 项）断言 `V1`–`V12` 迁移均成功应用，并断言 `filter_rule_subscription_id_fkey`、`article_image_feed_entry_id_fkey`、`fk_delivery_batch_item_image_item` 等外键删除动作为 NO ACTION（不使用数据库级联删除）；断言 `article_image`/`delivery_batch_item_image` 列类型、主键/唯一键/CHECK、中文表列注释与索引；`app` schema 除 `flyway_schema_history` 外的所有业务表与列均存在非空 PostgreSQL 注释；`quartz` schema 的 11 张 Quartz 表及所有列存在非空注释。
- 已应用迁移不得改写；新增或修改表/列时通过新版本迁移同步数据库 `COMMENT`，并同步映射实体的类/字段备注。

### Feed 与正文

- 阶段 2 已覆盖：RSS/Atom 解析、Web Feed 元数据、畸形 XML/DOCTYPE、URL 规范化与 SSRF IPv4/IPv6/本机/私网/metadata、重定向重新校验与降级拒绝、重定向上限、响应大小上限、连接时 DNS 地址校验与错误分类。
- 当前阶段 3 覆盖（轮询、条目与调度）：
  - `FeedEntryNormalizerTest`（5 项）：GUID 优先、URL 次级、阻止主机/非法链接回退 `(source, title, published)` 哈希、无身份字段条目跳过、标题空白/大小写归一化与来源隔离；去重键均带 `v1:` 前缀。
  - `RomeFeedParserTest`（6 项）：在阶段 2 解析基础上新增条目字段/日期映射断言（GUID、链接、标题、作者、摘要、发布时间/更新时间；缺失日期保持 null）与 `text/xml; charset=UTF-8` 中文 RSS 解析（此前 `SafeFeedFetcher` 丢弃 `charset` 导致 Rome 按 US-ASCII 解码乱码）。
  - `PollingIntegrationTest`（6 项，嵌入式 PostgreSQL 17.12.0 + 假抓取器）：首次轮询写入 2 条有效条目并把 1 条无效条目计入 `entries_seen`；重复手动刷新不重复插入且发送上次 ETag；304 `NOT_MODIFIED` 记录 poll_run 且不变更条目；可重试超时进入 `RETRY_WAIT`、设置退避 `next_poll_at` 且不阻塞同批其他源；永久 404 标记 `INVALID`、保留上次结果并拒绝后续刷新；租约有效时自动/手动均不重复抓取，租约过期后可恢复；refresh 端点未认证 401、缺失 CSRF 403、他人订阅 404、成功返回轮询摘要并更新 status `entryCount`。
  - `QuartzSchedulingIntegrationTest`（1 项）：启用自动轮询的 Spring 上下文中，持久化作业与触发器存在并写入 `quartz.qrtz_job_details`/`quartz.qrtz_triggers`。
  - `PollingIntegrationTest` 未覆盖真实网络条件请求/ETag 与真实 Quartz misfire/进程中断；`QuartzSchedulingIntegrationTest` 未执行多实例集群模式。2026-12-31 真实 `https://www.tmtpost.com/rss.xml` 首次轮询已完成（HTTP 200、19 条入库）；真实条件请求/304 仍未执行。
- 当前阶段 4.1 覆盖（正文抓取与净化）：
  - `ReadabilityArticleExtractorTest`（4 项）：Readability4J 提取中文正文，清理 script/style/nav/form/iframe/input、事件属性 `onclick`/`onerror`、`javascript:` 链接与内联样式；相对链接/图片转为绝对地址并给链接加 `rel="nofollow noopener noreferrer"`；空/过短内容返回空；净化 HTML 超长与 DOM 节点超限均抛出 `ARTICLE_TOO_LARGE`。
  - `SafeArticleFetcherTest`（3 项）：HTML 内容类型通过且 `toString` 不泄露响应体；PDF 等不支持类型返回 `ARTICLE_UNSUPPORTED_TYPE`（不可重试）；Feed 错误码映射为正文错误码并保留可重试标记。
  - `SafeArticleImageFetcherTest`（3 项）：JPEG/PNG 经内存重编码与内容哈希生成、MIME 与实际格式不符/畸形/空字节/超字节/超像素/禁用开关/SSRF 拦截与非法 URL 均返回空且不泄露远端地址。
  - `ContentFetchPropertiesTest`（2 项）：图片配置默认值、边界与非法组合（单篇数量、单图字节、单篇总字节不小于单图上限、像素上限）拒绝。
  - `ArticleContentIntegrationTest`（7 项，嵌入式 PostgreSQL 17.12.0 + MockMvc + `@Primary` 假正文/图片抓取器，不访问外网）：自动抓取净化后写入 `READY` 与 `feed_entry.content_hash`；`GET /entries/{id}` 未认证 401、订阅可见、未订阅且未收藏 404、收藏后可见；`POST /entries/{id}/content/retry` 缺 CSRF 403、成功后重置 `PENDING` 并可再次抓取；图片抓取持久化至 `article_image`（URL/内容哈希/MIME/payload）且手动重试先清空旧图片、再次抓取重新保存；单篇图片数量上限、单篇总字节上限按顺序截断且单张图片异常仍保存正文 `READY`；可重试超时进入 `RETRY_WAIT` 退避且未到期不重复领取、第二次失败达到最大尝试次数进入 `UNAVAILABLE`、手动重试恢复 `READY`；不支持类型与无原文 URL 不重试进入 `UNAVAILABLE`；过期 `FETCHING` 租约被回收；第二用户不能重试不可见条目；抓取进行中手动重试后旧租约任务回写被拒绝、条目不残留旧正文。
  - 说明：2026-12-31 真实 RSS 全链路已通过正文抓取处理 19 篇文章（`READY=19`，当时未内嵌图片）；图片下载/重编码/持久化/上限与失败隔离已由假抓取器自动化验证，真实公网图片抓取、真实 HTTP 客户端异常/重定向、超大恶意页面/图片压力样本与浏览器渲染验证未执行；搜索与收藏由阶段 4.2 实现（见下）。
- 当前阶段 4.2 覆盖（条目列表、搜索与收藏）：
  - `LibraryCursorTest`（2 项）：游标编码/解码往返；空值、畸形 Base64、超长与非法格式统一返回 400 `INVALID_CURSOR`。
  - `EntryLibraryIntegrationTest`（3 项，嵌入式 PostgreSQL 17.12.0 + MockMvc，不访问外网）：`GET /entries` 与 `GET /favorites`、`PUT/DELETE /entries/{id}/favorite` 未认证 401；仅返回当前用户订阅来源条目、两用户共享源与专属源隔离、按 `(COALESCE(published_at, first_seen_at) DESC, id DESC)` 稳定游标分页不重不漏；`feedSourceId`/`from`+`to`（含时区偏移）/`favorite=true|false` 过滤；`query` 命中标题/作者/摘要/`READY` 正文纯文本、无正文条目按元数据命中、非 `READY` 正文不命中、`%`/`_` 通配符按字面转义；收藏写端点 CSRF 缺失 403、`PUT` 幂等保留单条关系、`DELETE` 204 幂等；已收藏但不在订阅中的条目可见性、取消订阅后保留在收藏列表与详情但移出 `/entries`、取消收藏后不可见；跨用户收藏/取消收藏未知或不可见条目统一 404 `ENTRY_NOT_FOUND`；收藏列表按 `favorite.created_at DESC, feed_entry_id DESC` 分页且只返回本人收藏；`limit`/`cursor`/`query`/时间范围/`feedSourceId` 校验返回结构化错误码。
  - 说明：当前搜索为参数化 `ILIKE` 子串匹配并转义通配符，未建立 `tsvector`/GIN 索引；中文分词、相关度排序、默认排序语义 V-05 与禁用订阅是否可见仍 TBD；真实数据规模查询计划、前端真实后端联调与浏览器 E2E 未验证（组件测试已覆盖页面加载/收藏/详情）。
- 当前阶段 4.3 覆盖（过滤规则 CRUD 与预览）：
  - `FilterRuleEvaluatorTest`（3 项）：CONTAINS/NOT_CONTAINS/EQUALS 大小写不敏感匹配、空/null 字段按空字符串、BODY 不回退摘要/不可用正文、启用/作用域/顺序过滤、REGEX 返回 400 `UNSUPPORTED_FILTER_OPERATOR`。
  - `FilterRuleIntegrationTest`（4 项，嵌入式 PostgreSQL 17.12.0 + MockMvc，不访问外网）：全部规则端点未认证 401 与写端点 CSRF 403；CRUD 201/200/204、默认 enabled=true 与 position 追加排序、大小写无关字段/操作符归一化、显式 `subscriptionId: null` 清除作用域、未提交字段保留、空 PATCH 400 `NO_CHANGES`；两用户规则/订阅作用域隔离、越权 PATCH/DELETE/作用域引用统一 404；非法 name/field/operator/REGEX/value/position、类型错误与未知规则/订阅错误码；预览对近期订阅条目按生效时间倒序与 limit 评估启用规则，覆盖标题/作者/摘要/READY 正文、禁用规则忽略、订阅级规则仅作用对应来源、非 READY 正文不读取、匹配规则顺序与汇总统计、预览不写入规则、第二用户只评估自己的可见条目与规则；删除订阅时由 Java 业务层在同一事务内删除当前用户限定到该订阅的规则并保留用户级规则（数据库外键保持 NO ACTION）。
  - 说明：当前匹配规则组合为规则间 OR，不支持 AND/OR 表达式或临时草稿规则预览；`REGEX` 不支持；阶段 5.2 `DeliveryBatchIntegrationTest` 已覆盖投递批次快照复用同一评估语义及规则排除；原版过滤语义 V-04 仍 TBD；前端规则页面组件测试已覆盖 CRUD/预览/启停，真实后端联调与浏览器 E2E 未执行。
- 当前阶段 5.1 覆盖（投递计划与只读候选预览）：
  - `DeliveryWindowPolicyTest`（7 项）：`DAILY_V1` 普通日与跨午夜窗口、夏令时跳时（23 小时、缺口时间顺延）、夏令时重叠（取较早偏移、回拨后的 25 小时窗口）、`nextWindowAt` 在当天边界前/恰在边界/跨 UTC 日期时区的选择、未知策略版本与非法窗口参数拒绝。
  - `DeliveryPlanTest`（1 项）：`DeliveryPlan.toString()` 隐藏完整 Kindle 邮箱；`DeliveryPropertiesTest`（2 项）：默认值、上下界通过，非法 `max-items`/`max-candidates`/`max-epub-bytes` 及 `max-candidates < max-items` 启动校验拒绝。
  - `DeliveryIntegrationTest`（2 项，嵌入式 PostgreSQL 17.12.0 + MockMvc + mock `MailSender`，不访问外网）：计划/预览端点未认证 401、缺失 CSRF 403、未配置计划 404 `DELIVERY_PLAN_NOT_FOUND`；Kindle 邮箱/IANA 时区/本地时间/白名单 `scheduleConfig`/畸形 JSON 错误码与错误不包含原始邮箱；首次保存默认 `enabled=false`、`DAILY_V1`、`planVersion=1`，响应仅脱敏邮箱并格式化为 `HH:mm:ss`，再次保存保持主键并递增版本；两用户计划隔离；预览窗口边界（含起点不含终点）、`COALESCE(published_at, first_seen_at)`、启用订阅过滤（排除禁用订阅与跨用户条目）、启用/禁用/订阅作用域规则排除、`READY` 净化 HTML 优先与安全摘要回退（不读取非 READY 正文）、条目顺序与估算字节、汇总统计、预览不修改计划/表行数且不调用 `MailSender`；非法预览时间与畸形 JSON 400。
  - `DeliveryPreviewLimitsIntegrationTest`（2 项）：以 `max-items=2`、`max-candidates=3`、`max-epub-bytes=1024` 启动上下文，验证扫描上限 `scanTruncated`、条目上限 `truncated`、超限估算标志、空窗口估算 0，以及不创建批次、不调用邮件发送。
  - 说明：预览复用 `FilterRuleService.evaluate`/`FilterRuleEvaluator`，实际批次快照在阶段 5.2 继续复用同一候选选择语义；估算不是实际 EPUB 大小；真实定时触发、Quartz misfire、EPUBCheck 与邮件投递未执行；原版 V-06/V-08 仍 TBD。
- 当前阶段 5.2 覆盖（批次登记、不可变快照、唯一键幂等、租约与状态机、列表/详情/取消）：
  - `DeliveryBatchTest`（3 项）：批次必填字段/窗口顺序/`plan_version`/手动 `trigger_request_id` 校验；`toString()` 不输出 `artifact_location` 与完整哈希；状态机合法迁移与 `PLANNED`/`BUILDING`/`READY`/`PARTIAL`/`FAILED` 可取消、`SENDING`/`SENT`/`UNCERTAIN` 不可取消。
  - `DeliveryBatchCursorTest`（1 项）：`(created_at, id)` 游标往返；空值、畸形 Base64、超长与非法格式统一 400 `INVALID_CURSOR`。
  - `DeliveryPropertiesTest`（3 项，阶段 5.2 由 2 项扩展）：默认值/上下界通过；非法 `max-items`/`max-candidates`/`max-epub-bytes` 与 `max-candidates < max-items` 拒绝；批次分页默认/最大范围、默认大于最大与构建租约 `10s`–`1h`/空值拒绝。
  - `DatabaseMigrationIntegrationTest`（7 项，阶段 5.2 由 6 项扩展）：Flyway 版本断言更新为 `1,2,3,4`；新增断言 `delivery_batch_item.content_source` 为 `character varying`、含 `FULL_TEXT`/`SUMMARY` 中文列注释与 `ck_delivery_batch_item_content_source` CHECK；既有全部业务表/列中文注释与无数据库级联删除断言保持通过。
  - `DeliveryBatchIntegrationTest`（4 项，嵌入式 PostgreSQL 17.12.0 + MockMvc + mock `MailSender`，不访问外网）：（1）手动批次未认证 401、缺失 CSRF 403、未配置计划 404、非法/缺失 `Idempotency-Key` 400、非法时间/畸形 JSON 400；候选条目/顺序/`FULL_TEXT` 与 `SUMMARY` 回退/排除规则/禁用订阅与跨用户条目过滤/边界时间与预览逐项一致；201 新建 `PLANNED` 批次与不可变快照，重放相同幂等键返回 200 既有批次且计划更新或时间变化不重算；源条目与 READY 正文变化不改写历史快照；空窗口 409 `DELIVERY_BATCH_EMPTY` 不落库；响应不含完整正文或违规条目 ID；无 `MailSender` 交互。（2）批次列表按 `(created_at DESC, id DESC)` 游标分页与默认 `limit`、非法 `limit`/`cursor`/类型错误错误码；详情包含按 `ordinal` 排序条目与脱敏 `attempts`（不含 `recipient_hash`/完整邮箱）；两用户列表/详情/取消隔离统一 404；取消幂等、`SENT` 不可取消 409、`BUILDING` 可取消并清除租约；无 `MailSender` 交互。（3）自动批次按窗口/计划版本唯一，重复与并发触发只落一个批次和一套快照；计划升级递增 `plan_version` 后建立新批次；禁用计划或空窗口不创建；无 `MailSender` 交互。（4）构建租约领取 `PLANNED` → `BUILDING`、有效期内不可重复领取、非持有者续租/完成/失败失败、持有者续租/完成转 `READY` 并记录 EPUB 元数据/哈希/清租约、过期 `BUILDING` 被新持有者回收且旧持有者不能回写、持有者失败转 `FAILED` 后不再领取、已取消批次不被领取；无 `MailSender` 交互。
  - `DeliveryBatchIntegrationTest`（5 项）：新增图片快照不可变场景——创建批次时仅复制 `FULL_TEXT` 条目的 `article_image` 到 `delivery_batch_item_image`，删除源 `article_image` 后仍能生成 `v7` EPUB 并包含图片资源。
  - 说明：批次仅登记快照与 `PLANNED` 状态，实际 EPUB 生成、`READY` 产物与 EPUBCheck 在 5.3 验证；自动 Quartz 调度/misfire 由阶段 7 覆盖；真实 SMTP 与设备结果见 docs/17；原版 V-06/V-10 仍 TBD。
- 当前阶段 5.3 覆盖（EPUB 3 生成、artifact 持久化、受保护下载与 EPUBCheck）：
  - `DefaultEpubGeneratorTest`（6 项）：ZIP 条目顺序与 `mimetype` STORED/无 extra 字段、固定 ZIP 时间、`META-INF/container.xml`、OPF 3.0 元数据（批次 UUID、标题、候选默认语言 `zh-CN`、publisher、`<meta name="cover" content="cover-image"/>`、`dcterms:modified`、nav/cover-image、spine，模板版本 `v7`）、nav 含 `toc` 与隐藏 `landmarks`（`cover`/`toc`）、nav/cover/chapter 的 `xml:lang`/`lang` 为 `zh-CN`、nav 封面与文章标题、`book.css` 正文相对字号 `1.25em` 与元信息相对字号 `0.9em`、`FULL_TEXT` 安全净化（移除 script/事件属性/内联样式/iframe/`javascript:`/未映射远程图片，保留安全链接与占位文本）、模板 `v7` 按内容哈希去重写入正文图片与 manifest、按原始 URL 精确映射 `../images/<hash>.<ext>`、缺失图片占位文本、哈希与 MIME/字节冲突失败、非法控制字符/实体处理、`SUMMARY` 回退与“摘要（正文未取得）”、空标题回退“无标题”、cover-image 为 `images/cover.png`/`image/png`、封面 XHTML 引用 PNG、PNG 签名与 1200x1600 可解码尺寸、OPF 不含 SVG/cover.svg、同书稿字节与 SHA-256 确定性、`ul`/`ol` 直接子元素规范化回归（`<ul><span></span><li>合法项</li><span>补充文本</span></ul>` 归并为合法 `li`，`<ol><p>列表说明</p></ol>` 包入 `li`）；单篇超长内容按 `max-chapter-chars` 拆分多章且每章不超过上限；空批次/条目上限/ZIP 条目上限/产物字节上限分别抛出 `EPUB_EMPTY_BATCH`/`EPUB_LIMIT_EXCEEDED`/`EPUB_TOO_LARGE`；`safeHttpUrl` 仅接受含主机名的 http/https 并拒绝控制字符、空白、反斜杠、相对地址与危险协议。
  - `EpubCheckValidationTest`（1 项）：对生成器产物写入临时文件并调用固定版本 EPUBCheck `5.4.0` API，断言 fatal/error/warning 与结果位掩码均为 0；覆盖含非法 `ul` 直接子元素（`<span>`）的输入与模板 `v7` 真实 PNG 图片内嵌（manifest 与章节相对引用），验证规范化与图片嵌入后通过。
  - `EpubPropertiesTest`（2 项）：`epub.max-chapter-chars`（4096–1000000）与 `epub.max-zip-entries`（20–10000）默认值与边界校验；`DeliveryPropertiesTest`（3 项）扩展验证 `delivery.artifact-directory` 非空校验。
  - `DeliveryBatchBuildServiceTest`（7 项）：`buildNext` 领取/生成/续租/存储/条件 `markReady` 成功路径并传递快照字段；生成异常映射 `EPUB_TOO_LARGE`、空快照 `EPUB_EMPTY_BATCH`、未知异常 `EPUB_GENERATION_FAILED`；存储异常 `EPUB_STORAGE_FAILED` 且不写 `READY`；存储前续租失败不写 artifact、不完成；条件 `markReady` 失败（批次取消/租约丢失）时删除本次 artifact 且不覆盖状态；无错误码泄露或额外状态写入。
  - `FilesystemEpubArtifactStoreTest`（2 项）：原子写入与随机独立路径、读取/删除正常路径；拒绝绝对路径、`..` 越界、反斜杠、空字符、空路径与符号链接，读取限制大小并拒绝缺失/目录。
  - `DatabaseMigrationIntegrationTest`（13 项，当前 Flyway 版本断言为 `1`–`12`；图片表断言见下）：Flyway 版本断言更新为 `1,2,3,4,5`；新增断言 `delivery_batch` 的 `epub_size_bytes`/`epub_generator_version`/`epub_template_version` 列类型、可空性、中文列注释与 `ck_delivery_batch_epub_size` CHECK；既有全部业务表/列中文注释与无数据库级联删除断言保持通过。
  - `DeliveryEpubIntegrationTest`（3 项，嵌入式 PostgreSQL 17.12.0 + MockMvc + mock `MailSender`，不访问外网）：（1）已配置计划与订阅的用户创建手动 `PLANNED` 批次（未构建时 EPUB 元数据为 `null`）；下载端点未认证 401、他人批次 404、本人未就绪 409 且不写 artifact；`buildNext` 生成并转 `READY`、记录文件名/SHA-256/大小/生成器版本/模板版本/相对路径并清租约，再次领取为空；详情 API 返回 EPUB 元数据但不含 `artifactLocation`/路径；HTTP 下载返回 `application/epub+zip`、`Content-Length`、`Cache-Control: private, no-store` 与安全 `Content-Disposition`，字节 SHA-256 与记录一致；ZIP 条目顺序与 `mimetype` STORED，章节包含中文标题转义/来源/作者/图片占位/摘要提示/空标题回退且不含脚本/危险 URL/iframe/远程图片/不可用正文；对下载产物再次运行真实 EPUBCheck `5.4.0` 断言 0 fatal/error/warning；无 `MailSender` 交互。（2）artifact 被替换为不同大小、同大小不同内容、删除时下载均返回 410 `DELIVERY_EPUB_UNAVAILABLE` 且响应不泄露内部路径/目录；状态非 `PLANNED`/`BUILDING` 但 EPUB 元数据不完整时返回 409 `DELIVERY_EPUB_NOT_READY`；无 `MailSender` 交互。（3）删除快照条目模拟空批次，`buildNext` 转 `FAILED` 并记录 `EPUB_EMPTY_BATCH`，不写任何 EPUB 元数据/artifact、目录不残留文件，下载返回 409；无 `MailSender` 交互。
  - 说明：已验证内存结构校验、真实 EPUBCheck、artifact 完整性校验与 HTTP 下载；2026-12-31 真实 RSS 19 篇批次生成的 `v5` EPUB 被 EPUBCheck 发现 2 个 `RSC-005` 列表结构错误，模板 `v6` 修复及回归测试通过但尚未重新生成/发送该真实批次复检；模板 `v7` 已加入正文图片内嵌并通过自动化与 EPUBCheck 测试，2027-01-01 真实含图片批次已生成、发送并由用户目标 Kindle 实机确认图片正常加载、清晰度可以、排版正常；Quartz 自动构建由阶段 7 覆盖；真实投递/设备阅读与 SELinux/容器目录权限未验证。
- 当前阶段 6 覆盖（手动 SMTP 发送、`delivery_attempt` 状态与显式重发审计）：
  - `SmtpMailSenderTest`（6 项）：UTF-8 纯文本 + EPUB MIME 附件发送并记录 Message-ID、`MailMessage.toString()` 不泄露收件地址/正文/附件内容；无 `JavaMailSender`/空主机/空发件人返回 `MAIL_NOT_CONFIGURED`；主题/收件人 CR/LF 头注入返回 `MAIL_SEND_FAILED` 且不调用 `JavaMailSender.send`；`MailAttachment` 拒绝路径分隔符/非 `.epub` 的 EPUB 文件名/空字节并防御性拷贝字节；认证失败、`SendFailedException`、`AuthenticationFailedException`、连接拒绝分别分类为 `MAIL_SEND_REJECTED`/`MAIL_SEND_FAILED`；超时、未知 `MailSendException` 与未预期运行时异常分类为 `MAIL_SEND_UNCERTAIN`，异常消息不包含测试 secret。
  - `DeliverySendIntegrationTest`（5 项，嵌入式 PostgreSQL 17.12.0 + MockMvc + mock `MailSender`，不访问外网）：`READY` 批次 `/send` 需认证与 CSRF、跨用户 404、成功写 `SENT`/`sent_at`/attempt `ACCEPTED`/`smtpMessageId`、收件箱邮箱与全正文不出现在响应/错误、`recipient_hash` 为 32 字节哈希、租约清空、重复发送未确认返回 409 `DELIVERY_BATCH_RESEND_CONFIRMATION_REQUIRED` 且不重复调用发送器；SMTP `MAIL_SEND_REJECTED`/`MAIL_SEND_UNCERTAIN`/`MAIL_NOT_CONFIGURED` 分别映射 `FAILED`/`UNCERTAIN` 与尝试 `REJECTED`/`UNKNOWN` 且不泄露异常内部信息；过期 `SENDING` 租约核对为 attempt `UNKNOWN`+`SMTP_RESULT_UNKNOWN`、批次 `UNCERTAIN` 并返回 409 `DELIVERY_BATCH_SEND_UNCERTAIN`，未确认不重发，显式 `confirmResend=true` 新建带 `resentFromBatchId` 的 201 批次且原批次保持 `UNCERTAIN`；活跃 `SENDING` 租约返回 409 `DELIVERY_BATCH_SEND_IN_PROGRESS` 且不改状态，发送成功后显式重发克隆原不可变快照创建新 201 批次（`FULL_TEXT` 条目保留）且原批次保持 `SENT`；`PLANNED` 批次返回 409 `DELIVERY_BATCH_NOT_SENDABLE`，artifact 被篡改时返回 200 批次 `FAILED`/尝试 `REJECTED`/`DELIVERY_EPUB_UNAVAILABLE` 且不调用 `MailSender`；显式重发克隆原批次 `delivery_batch_item_image` 图片快照并归属新批次，原批次图片快照保持不变。
  - `DeliverySmtpDeliveryIntegrationTest`（1 项，嵌入式 PostgreSQL 17.12.0 + 动态端口本地 GreenMail SMTP sink，关闭 STARTTLS/AUTH，不访问外部 SMTP/真实 Kindle）：真实装配的 `SmtpMailSender` 将已构建 EPUB 作为 MIME 附件投递；接收端可读取纯文本正文且不含条目标题/正文、EPUB 文件名以 `.epub` 结尾、媒体类型含 `application/epub+zip`、附件字节与受控 artifact 一致；SMTP 返回的 Message-ID 写入 `delivery_attempt.smtp_message_id`，批次 `SENT`、尝试 `ACCEPTED`、租约清空，响应不泄露收件地址或 artifact 路径。
  - `DeliveryPropertiesTest`（3 项，阶段 6 扩展）：默认/边界配置通过；非法 `max-items`/`max-candidates`/`max-epub-bytes` 与 `max-candidates < max-items` 拒绝；批次分页、构建租约 `10s`–`1h` 与新增发送租约 `delivery.send-lease-duration` 默认/`10s`–`1h`/空值拒绝。
  - 说明：发送状态映射、显式重发审计、MIME 附件与本地 SMTP sink 已自动化验证；2026-12-31 真实外部 SMTP 已多次接受测试 EPUB 与 19 篇真实 RSS 批次，用户反馈 v4 可重排、v5 封面可见，但真实 19 篇 `v5` 批次的设备接收/阅读与修复后的 `v6` 尚未确认；SMTP 服务商长期稳定性/TLS/认证细节、独立日志审查、自动重试策略由阶段 7 覆盖/待验证；原版 V-10 仍 TBD。
- 正文图片与批次图片快照（2027-01-01）：迁移 `V12` 新增 `app.article_image` 与 `app.delivery_batch_item_image`（主键、唯一键、CHECK、中文表列注释、NO ACTION 外键与索引），`DatabaseMigrationIntegrationTest` 扩展为 13 项并断言两表全部列/约束/注释/外键动作；`CleanupIntegrationTest`（3 项）断言正文保留期清理与条目删除同步删除 `article_image`，并验证收藏/批次引用保护；`PrivacyDeletionIntegrationTest`（3 项）断言隐私删除清理本人批次图片快照并保留源 `article_image` 与他批次图片快照；`OperationsDiagnosticsIntegrationTest` 与 `DeliveryEpubIntegrationTest` 同步迁移版本/模板 `v7` 预期。全量 `./mvnw -B clean verify` 通过 337 项（2027-01-01T11:36:18+08:00，`BUILD SUCCESS`，Java 25 + 嵌入式 PostgreSQL 17.12.0）；2027-01-01 真实 `v7` 含图片批次（临时验证类与嵌入式 PostgreSQL 17.12.0，`.env` 仅进程环境注入，执行后临时类/日志已删除）：因源站 tmtpost RSS 当时返回空 `channel`（HTTP 200、0 `<item>`），使用同源首页 19 篇真实文章链接入库并真实抓取，正文 `READY=19`、`article_image` 48 张（45 JPEG/3 PNG、16 篇含图、6,168,096 字节），批次 `959d25f0-de41-43e0-9d98-1c7013da3266`（19 条全 `FULL_TEXT`、48 张快照）生成 `open-kindle-rss-2026-12-31-959d25f0.epub`（5,434,703 字节、SHA-256 `17f8cd8188f679fbf0af6210fa0803e382ee4831a4eb405bfb08ca0e51be8554`、模板 `v7`、ZIP 71 项、19 章、45 个去重图片文件），EPUBCheck `5.4.0` 0 fatal/error/warning，真实 SMTP 发送 `SENT`/`ACCEPTED`（Message-ID `<769463695.2.1798775071371@mac>`）；2027-01-01 用户在目标 Kindle 实机确认该批次图片能正常加载、清晰度可以、排版正常；真实恶意图片/解码炸弹压力样本仍未验证。
- 后续待覆盖（阶段 7+）：多种日期/时区、真实 DNS rebinding/跨域重定向网络级测试、真实进程中断恢复与 Quartz misfire/关机跨多日积压实测；真实 19 篇批次设备阅读与 `v6` 复检、独立日志审查；真实容器/NAS 部署与磁盘压力清理演练（阶段 8/手工）；受控遗留临时文件清理的真实部署/磁盘压力/并发写入竞争演练（自动化见阶段 7.7）、真实备份副本过期与用户隐私删除的部署演练；运维状态端点的真实磁盘不足/Quartz standby/卷变化故障注入与前端页面真实后端联调（组件测试已覆盖系统设置页面关键操作）。

### 过滤、搜索和收藏

- 大小写、空字段、包含/排除组合、来源级与用户全局规则、排序顺序。
- 未验证的规则配置被拒绝；规则预览与实际批次命中结果一致。
- 正文不可用时只搜索可得元数据；favorite 写入幂等，跨用户隔离。

### EPUB 和投递

- 符合 EPUB 包结构；mimetype 第一且 STORED；OPF/nav/XML 引用完整；没有脚本/危险远程资源。
- 中文、长标题、空作者、文章摘要回退、图片缺失/内嵌/重复哈希/大小限制、链接、多个条目和空批次；真实 `v7` 含图片批次已生成、EPUBCheck 通过并 SMTP 接受，2027-01-01 用户在目标 Kindle 实机确认图片正常加载、清晰度可以、排版正常。
- SMTP 接受、认证拒绝、附件超限、明确拒绝、连接超时结果不确定。
- 相同窗口 Quartz 重复触发只有一批次；SMTP uncertain 不被自动标失败后再次发送。

### 调度与恢复

- 应用在抓取/构建/发送各阶段重启，重启后租约/状态收敛。
- misfire、时区跨日、DST 跳时/重复、迟到 feed 项、规则变更版本。
- 单作业异常、DB 不可用、积压限速、计划 disable/enable。
- 自动投递计划（阶段 7.1）：`delivery.automation.*` 默认关闭与范围校验；`DeliveryPlan` 游标初始化/保留/重置与 `plan_version` 条件推进；到期扫描每个计划每轮推进一个窗口、misfire/关机补跑保留原窗口、空窗口记录 `WINDOW_EMPTY`、多用户隔离与暂停计划跳过；Quartz 持久化作业仅在显式启用时注册；自动发送默认关闭、仅 `SCHEDULED/READY` 且计划启用、`UNCERTAIN`/`SENT`/`FAILED` 不自动重发、发送批量上限与跨用户公平；日志不输出完整邮箱/正文/artifact 路径/secret。
- 数据与 EPUB artifact 清理 dry-run / 保留策略（阶段 7.3，OPS-03）：`operations.cleanup.*` 默认关闭与范围校验（调度间隔 1h–7d、首次延迟 0–1h、批量 1–1000、六类保留期 1h–3650d）；默认不注册 `cleanup-job`/`cleanup-trigger`，显式启用才持久化注册且周期作业仅 dry-run；受保护 `POST /operations/cleanup/dry-run` 列出六类候选总数/最多 `batch-size` 个候选 UUID/截断标志且不改数据或文件、写入 `DRY_RUN` 审计；`POST /operations/cleanup/apply` 未显式 `confirmApply=true` 返回 409 `CLEANUP_CONFIRMATION_REQUIRED` 且不改数据；确认后按固定顺序有界清理，删除过期登录令牌/过期或已撤销会话/已完成轮询记录，清空 `READY`/`UNAVAILABLE` 过期正文载荷并置 `UNAVAILABLE`/`CONTENT_RETENTION_EXPIRED`、清 `feed_entry.content_hash`，在同一事务先删正文再删无收藏、无任何 `delivery_batch_item` 引用、无非终态正文的旧条目；跳过收藏引用、任何状态批次快照引用条目、非终态正文、`PLANNED`/`BUILDING`/`READY`/`SENDING`/`UNCERTAIN` 批次正文与产物；仅终态（`SENT`/`PARTIAL`/`FAILED`/`CANCELLED`）过期批次文件在受控目录幂等删除（不存在视为成功，符号链接/目录/越界路径拒绝）成功后写 `artifact_purged_at`/清 `artifact_location`；响应与审计不含邮箱、令牌、正文、错误明细或 artifact 路径；未认证 401、缺 CSRF 403；`cleanup_run` 审计表含 20 列/CHECK/NO ACTION 外键/索引与中文注释；迁移 `V8` 同步断言；真实大规模数据量、NAS 磁盘压力与容器未执行（受控临时文件清理自动化由阶段 7.7 覆盖，审计表升级为 22 列）。
- 运维状态与指标摘要（阶段 7.4，OPS-04/AC-11/SEC-04）：受会话保护的只读 `GET /api/v1/operations/status`（未认证 401、无 CSRF 要求、不修改数据）；返回 Quartz 运行/作业与触发器计数/最早下一触发时间、自动作业开关、Feed 源与轮询状态/失败来源/过期轮询租约计数、正文各状态/过期抓取租约计数、安全门控与当前会话用户批次计数、SMTP 主机/非占位发件地址布尔、artifact/临时卷可用与总字节、最近一次清理审计摘要；响应不含邮箱、正文、`secret`、SMTP 主机、Feed URL 或存储路径；`QuartzSchedulerStatusReaderTest` 与 `SmtpMailConfigurationStatusProviderTest` 覆盖调度器降级与配置布尔脱敏；真实磁盘不足、Quartz standby 运维切换与容器卷变化未执行。
- 受控遗留临时文件清理（阶段 7.7，OPS-03/AC-12/SEC-01/SEC-04）：`operations.cleanup.retention.temp-files`（`OPERATIONS_CLEANUP_RETENTION_TEMP_FILES`，默认 1d，范围 1h–3650d，默认值/边界/空值/越界校验）；按代码证据修正范围为受控 artifact 根下 UUID 批次目录 `.tmp-*.epub` 与实例标记同目录 `instance-token-*.tmp`（现有抓取在内存处理、无抓取临时目录）；`FilesystemTempFileCleanupStoreTest`（2 项）验证仅匹配两类命名与修改时间截止线、只读查询不删除、排序与 `limit` 截断确定、候选 `toString()` 不含批次 ID/文件名/目录路径、候选 ID 篡改与相对路径越界拒绝、删除前重校验修改时间、缺失幂等成功，符号链接（文件/批次目录/非 UUID 目录）、目录、非匹配文件、新鲜文件与外部文件受保护且不跟随；`CleanupIntegrationTest` 新增临时文件场景（共 3 项，嵌入式 PostgreSQL 17.12.0 + MockMvc + 共享测试 artifact/实例标记目录并在 `finally` 清理）验证 dry-run 列候选不删除、apply 按 batch-size=2 先删最早 2 个再推进剩余 1 个、非匹配/目录/符号链接/新鲜/外部文件保留、响应/审计/日志不含目录路径、批次 ID 或 `.tmp-`/`instance-token-` 名称片段、`cleanup_run` 新两列 dry-run=3/0 与 apply=3/2；`DatabaseMigrationIntegrationTest` 扩展现有迁移用例覆盖 `V1`–`V11`、`cleanup_run` 22 列、`temp_file_candidates`/`temp_file_affected` 类型/非空/中文注释与三个 CHECK 纳入新列；`OpenApiIntegrationTest` 断言快照与 `tempFiles` schema（8 标签/37 路径/44 操作/78 schema）一致；真实 NAS 磁盘压力/并发写入竞争/容器卷权限/独立日志审查未执行。
- 最近备份时间/过期可见性（阶段 7.8，OPS-04/SEC-04）：`OperationsBackupPropertiesTest`（3 项）验证 `operations.backup.status-file` 默认路径/空值/超长/空字符与 `max-age` 默认 `7d`/范围 `1h`–`365d`；`FileBackupStatusReaderTest`（4 项，JUnit 临时目录）验证单行 UTC 时间戳读取、`ageSeconds`、恰好等于最大间隔不算过期与超过 1 秒即过期、缺失不创建文件/目录、非法/空/多行/未来/超长/目录/符号链接返回不可用且过期且不输出路径；`OperationsStatusIntegrationTest`（共 3 项，嵌入式 PostgreSQL 17.12.0 + MockMvc + 临时状态文件）验证缺失时不伪造时间且不创建文件、近期备份 `available=true`/`overdue=false` 且不泄露路径、超期备份 `overdue=true` 且状态文件内容未被修改；`OpenApiIntegrationTest` 断言快照与 `backup` 属性/`BackupStatusSummary` schema（8 标签/37 路径/44 操作/79 schema）一致；真实外部备份脚本、真实时间推进/恢复演练与容器卷挂载未执行。
- 脱敏运维诊断摘要（阶段 7.9，OPS-04/AC-11/SEC-04）：`JdbcDatabaseStatusReaderTest`（2 项）验证仅从 JDBC metadata 读取可达性与产品名称/版本、失败降级且不暴露连接信息；`FlywayMigrationStatusReaderTest`（2 项）验证仅统计版本化迁移的当前版本/已应用数/待应用数/是否最新与异常降级；`ActuatorHealthStatusReaderTest`（2 项）验证仅读取 liveness/readiness 探针状态码、不调用聚合健康 `health()`（避免诊断触发邮件健康检查/外部 SMTP 连接）且失败降级 `UNKNOWN`；`OperationsDiagnosticsServiceTest`（1 项）验证应用/数据库/迁移/健康/状态各观测点独立隔离异常并安全降级；`OperationsDiagnosticsIntegrationTest`（1 项，嵌入式 PostgreSQL 17.12.0 + MockMvc）验证未认证 401、授权 200 返回应用名称/构建版本/Java 版本、数据库可达性与产品版本、Flyway 当前版本/计数/是否最新、健康探针状态码与既有运维状态摘要，响应不含邮箱、正文、token、凭据、连接串、路径或异常消息且不触发邮件；`OpenApiIntegrationTest` 断言快照同步（8 标签/38 路径/45 操作/84 schema）与诊断模型 schema/`cookieSession` 安全声明；全量 `./mvnw -B clean verify` 通过 324 项（2026-12-31T21:42:35+08:00，`BUILD SUCCESS`）。真实数据库不可用/Actuator 故障注入、ZIP 诊断包下载、错误码样例、配置导出布尔、独立日志审查、容器与前端未执行（真实外部 SMTP 结果见 2026-12-31 真实 RSS 全链路条目与 docs/17）。
- 用户隐私删除（阶段 7.6，OPS-02/OPS-03/AC-11/SEC-01/SEC-04）：受会话保护的只读 `GET /api/v1/operations/privacy/deletion-preview`（未认证 401、无 CSRF、只返回本文类别计数，不含邮箱/姓名/正文/令牌/路径，不修改数据库或文件）与受会话+CSRF 保护的 `POST /api/v1/operations/privacy/delete`（缺 CSRF 403；`confirmDelete` 缺失/`false`/空体 409 `PRIVACY_DELETION_CONFIRMATION_REQUIRED` 且不改数据；存在 `BUILDING`/`SENDING` 批次 409 `PRIVACY_DELETION_IN_PROGRESS` 且数据库/文件不变；受控 artifact 为符号链接/越界/目录或不可读时 409 `PRIVACY_DELETION_ARTIFACT_FAILED` 且数据库/文件不变）；确认删除仅清理当前用户过滤规则/收藏/订阅/分组/投递计划/批次/条目快照/尝试/调度记录/积压释放审计/登录令牌/会话与受控 artifact，解除其他用户批次 `resent_from_batch_id` 关联并计数，`app_user` 改为不可逆匿名停用墓碑（`DISABLED`、清空展示名、`deleted+<uuid>@deleted.invalid`、保留 UUID 行），共享 FeedSource/FeedEntry/正文与其他用户数据不变，当前会话失效且原邮箱再次 magic link 统一 202 不建令牌/不恢复旧账号；响应、日志与 `privacy_deletion_audit`（迁移 `V10`，17 列/唯一用户/非负 CHECK/NO ACTION 外键/索引/中文注释）不含邮箱、姓名、正文、令牌或签名值；`FilesystemEpubArtifactStoreTest` 验证 `isDeletable` 对正常/越界/符号链接/目录/缺失文件的判定；真实 Docker/浏览器/独立日志审查、备份副本过期与真实进程并发删除未执行。
- 跨窗口积压限速与人工释放（阶段 7.5，AC-11/OPS-02/AC-08/SEC-01/SEC-04）：`delivery.automation.max-backlog-windows` 默认 3、范围 1–365 与非法值校验；`DeliveryWindowPolicy.countDueWindows` 到期窗口计数边界/时区/DST；迁移 `V9` `delivery_plan` 积压挂起/释放列 CHECK 与 `delivery_backlog_release` 7 列/CHECK/中文注释/NO ACTION 外键/索引；受会话保护的 `GET /api/v1/operations/delivery-backlog`（未认证 401、无 CSRF、只读脱敏），`POST /api/v1/operations/delivery-backlog/release`（缺 CSRF 403；确认缺失/`false`/空体 409 `DELIVERY_BACKLOG_CONFIRMATION_REQUIRED` 且确认校验先于计划存在性；未配置计划 404 `DELIVERY_PLAN_NOT_FOUND`；未挂起幂等 200 不写审计）；超过阈值时挂起计划（保留原窗口、不创建批次、不写 `delivery_schedule_run`、不发送邮件、后续扫描排除且不重复挂起）；释放写审计（计划版本、释放水位、到期窗口数、操作者、时间）并清除挂起；释放后按原计划窗口逐轮逐窗口补处理且空窗口记录 `WINDOW_EMPTY`；仅改邮箱保留积压状态、规则变更/禁用/重启用清空；用户隔离且释放不解除实例级安全门控；日志与响应不含邮箱/正文/标题；真实长时间关机跨多日积压、真实重启/misfire 与前端未执行。
- 恢复作业与备份恢复门控（阶段 7.2）：`delivery.safety.instance-marker-file` 与 `operations.recovery.*` 范围校验；`operations.recovery.enabled` 默认注册持久化 `operations/recovery-job`/`recovery-trigger`，显式关闭不注册；`RecoveryJob` 带 `@DisallowConcurrentExecution`；启动 runner 先核对实例标记再执行一次恢复扫描且异常隔离不阻断就绪；数据库实例令牌初始化、匹配不轮换、标记文件缺失/损坏或令牌不一致判定 `BACKUP_RESTORE_SUSPECTED`、暂停自动投递、写 `BACKUP_RESTORE_DETECTED` 审计与积压计数快照并轮换令牌/重写文件，日志不泄露令牌；`delivery_safety_state` 迁移默认暂停 `INITIAL_SAFE_DEFAULT` 并写 `INITIAL_PAUSED` 事件；自动调度在门控暂停时不扫描窗口/不自动构建/不自动发送，手动端点不受影响；恢复扫描跨用户按有界批次将过期/缺失租约 `SENDING` 逐批保守核对为 `UNCERTAIN`（`SMTP_RESULT_UNKNOWN`）并清租约，绝不调用 `MailSender` 或自动重发，有效租约保留，过期 `POLLING`/`FETCHING`/`BUILDING` 租约仅报告计数，单批异常隔离计入 `failures`；运维 API 受认证/CSRF 保护，`resume` 缺少 `confirmBacklogReviewed=true` 或存在 `SENDING` 批次返回 409 且不改状态，暂停/恢复幂等并写审计快照；批次计数按当前用户隔离；迁移 `V7` 三表类型/CHECK/中文注释/NO ACTION 外键/索引；OpenAPI 契约快照更新为 8 标签/30 路径/37 操作/61 schema。

- 真实 RSS 全链路与校验缺陷回归（2026-12-31）：`SafeFeedFetcherTest` 新增响应 `Content-Type` 保留/规范化 `charset`（7 项）；`RomeFeedParserTest` 新增 `text/xml; charset=UTF-8` 中文 RSS 解码（6 项）；`DefaultEpubGeneratorTest` 模板版本断言提升为 `v6` 并新增 `ul`/`ol` 非法直接子元素归并回归（5 项）；`EpubCheckValidationTest` 输入加入 `<ul><span></span><li>合法项</li><span>补充文本</span></ul>`。定向验证：`SafeFeedFetcherTest,RomeFeedParserTest` 13 项通过（2026-12-31T23:08:15+08:00）；`DefaultEpubGeneratorTest,EpubCheckValidationTest` 6 项通过。全量 `./mvnw -B clean verify` 通过 327 项（`Tests run: 327, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`，2026-12-31T23:13:07+08:00）。真实 `https://www.tmtpost.com/rss.xml` 轮询入库 19 条、正文 `READY=19`、19 篇 `v5` EPUB 生成并经真实 SMTP 接受；EPUBCheck 对该真实 `v5` EPUB 报 2 个 `RSC-005`，`v6` 修复尚未重新生成/发送复检。真实设备接收、独立日志审查、容器与恶意压力样本未验证。

## 4. Fixture 和测试环境

- 使用仓库内固定 RSS、Atom、HTML、图片 fixture，不请求真实站点作为常规自动测试依赖。
- 邮件测试使用本地 SMTP sink（当前测试依赖 GreenMail 2.1.18，动态端口启动）；测试不得发送给真实 Kindle 邮箱或外部 SMTP。
- 时间使用注入 Clock 和固定 IANA zone；不使用 `sleep` 等待计划任务。
- Testcontainers 镜像版本固定到 PostgreSQL 17 兼容版本；生产迁移要用同类版本验证。无 Docker 的本地开发可使用仓库已配置的 Zonky `embedded-postgres` 固定 PostgreSQL 17 二进制启动临时实例；不得用 H2 替代 PostgreSQL 执行迁移或仓库测试。
- 安全测试的公网访问需隔离测试域名，避免探测真实内网。

## 5. CI 质量门禁

每次 PR/阶段提交至少执行：格式/静态检查、后端构建与单测、前端 lint/测试/类型检查/构建、数据库迁移集成测试、API/授权测试、EPUB 校验、安全依赖扫描。CI 工作流当前运行后端 `./mvnw -B verify`，前端 `npm ci`、`npm run lint`、`npm run test`、`npm run build`；阶段 5.3 已把固定版本 EPUBCheck `5.4.0` 作为 test 依赖接入后端 `verify`（`EpubCheckValidationTest` 与 `DeliveryEpubIntegrationTest` 实际校验生成/下载产物），阶段 6 已将 `SmtpMailSenderTest`、`DeliverySendIntegrationTest` 与 GreenMail 动态端口 `DeliverySmtpDeliveryIntegrationTest` 纳入 `verify`；Docker/镜像构建校验仍待目标环境执行。单个门禁不适用于阶段时，记录原因和替代证据。

测试结果必须是实际命令输出；agent 不得声称跳过的项目已通过。阶段验收分档见 docs/16。跨阶段任务“引入 Swagger/OpenAPI 接口文档”已将 `OpenApiPropertiesTest`、`OpenApiSpringdocAlignmentConfigurationTest`、`OpenApiDisabledIntegrationTest`、`OpenApiIntegrationTest`、`OpenApiCustomPathIntegrationTest` 纳入 `./mvnw -B verify`（OpenAPI 配置/路径校验、默认关闭、启用后文档/UI 匿名只读、业务端点会话保护、契约内容与快照一致性）。阶段 7.1 已将 `DeliveryAutomationPropertiesTest`、`DeliveryScheduleRunTest`、`DeliveryScheduleConfigurationTest`、`DeliveryAutomationIntegrationTest`、`DeliveryAutomationAutoSendIntegrationTest`、`DeliveryAutomationDefaultIntegrationTest`、`DeliveryQuartzSchedulingIntegrationTest` 与 `DatabaseMigrationIntegrationTest` 的 `V6` 迁移断言纳入 `./mvnw -B verify`；阶段 7.2 已将 `DeliverySafetyPropertiesTest`、`OperationsRecoveryPropertiesTest`、`RecoveryScheduleConfigurationTest`、`DeliverySafetyIntegrationTest`、`DeliverySafetyStartupIntegrationTest`、`RecoveryIntegrationTest`、扩展后的 `DeliveryAutomationAutoSendIntegrationTest`、`QuartzSchedulingIntegrationTest`、`OpenApiIntegrationTest` 与 `DatabaseMigrationIntegrationTest` 的 `V7` 迁移断言纳入 `./mvnw -B verify`；阶段 7.3 已将 `OperationsCleanupPropertiesTest`、`CleanupScheduleConfigurationTest`、`CleanupIntegrationTest`、`CleanupQuartzSchedulingIntegrationTest`、扩展后的 `FilesystemEpubArtifactStoreTest`、`QuartzSchedulingIntegrationTest`、`OpenApiIntegrationTest` 与 `DatabaseMigrationIntegrationTest` 的 `V8` 迁移断言纳入 `./mvnw -B verify`；阶段 7.4 已将 `OperationsStatusIntegrationTest`、`QuartzSchedulerStatusReaderTest`、`SmtpMailConfigurationStatusProviderTest` 与扩展后的 `OpenApiIntegrationTest` 纳入 `./mvnw -B verify`；阶段 7.5 已将 `DeliveryBacklogIntegrationTest` 及扩展后的 `DeliveryAutomationPropertiesTest`、`DeliveryWindowPolicyTest`、`DatabaseMigrationIntegrationTest`（`V9` 断言）与 `OpenApiIntegrationTest` 纳入 `./mvnw -B verify`；阶段 7.6 已将 `PrivacyDeletionIntegrationTest` 及扩展后的 `FilesystemEpubArtifactStoreTest`、`DatabaseMigrationIntegrationTest`（`V10` 断言）与 `OpenApiIntegrationTest` 纳入 `./mvnw -B verify`；阶段 7.7 已将 `FilesystemTempFileCleanupStoreTest` 及扩展后的 `OperationsCleanupPropertiesTest`、`CleanupIntegrationTest`、`DatabaseMigrationIntegrationTest`（`V11` 断言）与 `OpenApiIntegrationTest` 纳入 `./mvnw -B verify`；真实进程重启/Quartz misfire/备份恢复演练/大规模清理/容器验证仍按 docs/17 阻塞。

## 6. 追踪

需求条目以 docs/16 中的验收 ID 为主键，测试或手工验证记录指向 ID、环境、日期、结果和缺陷。原版对照项另记录来源和证据，不与系统实现测试混淆。
