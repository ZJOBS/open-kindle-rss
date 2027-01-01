# 12 — 配置与安全

## 1. 配置来源和优先级

配置由应用默认值、环境变量、容器 secret 文件组合。secret 文件路径由受控环境变量 `_FILE` 指定；应用启动时按白名单读取内容并注入对应配置，不自动加载 `.env`。secret 内容不得写入日志或错误信息；错误只指出变量名。数据库存放用户业务设置，但不存 SMTP 主密码、外部服务 secret 或 magic link 明文 token。

当前 `_FILE` 白名单包含 `SPRING_DATASOURCE_PASSWORD`（`SPRING_DATASOURCE_PASSWORD_FILE`）和 `SMTP_PASSWORD`（`SMTP_PASSWORD_FILE`）：每个变量与对应的直接变量只能配置一个；文件必须是 UTF-8 普通文件、内容非空且不超过 64 KiB；仅移除末尾 CR/LF，保留其他字符；拒绝示例占位值 `change-me`。其他 secret 在对应模块实现时再纳入白名单，当前不会读取。

建议配置项：

| 配置 | 用途 | 是否 secret |
|---|---|---|
| APP_PUBLIC_BASE_URL | 登录链接和 API 基础 URL | 否，必须正确 |
| APP_TIMEZONE | 系统默认时区；用户计划仍存 IANA 区 | 否 |
| APP_ALLOWED_LOGIN_EMAILS | 管理员维护的允许登录邮箱列表（逗号分隔）；空列表默认无人可登录，首版无管理员角色/匿名注册 | 隐私敏感配置 |
| SPRING_DATASOURCE_URL / USERNAME | 数据库连接 | 否 |
| SPRING_DATASOURCE_PASSWORD_FILE 或 SPRING_DATASOURCE_PASSWORD | PostgreSQL 凭据；二选一 | 是 |
| SMTP_HOST / PORT / USERNAME / AUTH / STARTTLS | SMTP 连接；默认端口 587、`AUTH=false`、`STARTTLS=true` | 用户名可能敏感 |
| SMTP_PASSWORD_FILE 或 SMTP_PASSWORD | SMTP 凭据；二选一，支持 `_FILE` | 是 |
| SMTP_FROM_ADDRESS | 合法发件地址；默认 `no-reply@example.invalid` | 可能敏感 |
| SMTP_CONNECTION_TIMEOUT_MS / SMTP_TIMEOUT_MS / SMTP_WRITE_TIMEOUT_MS | SMTP 连接/读取/写入超时；默认 5000ms | 否 |
| FEED_FETCH_CONNECT_TIMEOUT / READ_TIMEOUT | Feed 发现抓取超时；默认连接 5s、读取 10s，范围 1s–5m | 否 |
| FEED_FETCH_MAX_RESPONSE_BYTES / MAX_REDIRECTS | Feed 响应体上限默认 2 MiB；重定向次数默认 3（范围 0–10） | 否 |
| FEED_FETCH_MAX_URL_LENGTH / MAX_ALTERNATE_FEEDS | 输入 URL 最大长度默认 2048；HTML 替代 feed 候选默认最多 5（范围 0–20） | 否 |
| FEED_FETCH_USER_AGENT | Feed 请求 User-Agent，默认 `open-kindle-rss/0.1`，非空且不超过 200 字符 | 否 |
| CATALOG_PAGE_SIZE_DEFAULT / PAGE_SIZE_MAX | 来源目录默认分页 20、最大 100 | 否 |
| CATALOG_BULK_MAX | 批量订阅单次最大操作数默认 50（范围 1–500） | 否 |
| LIBRARY_PAGE_SIZE_DEFAULT / LIBRARY_PAGE_SIZE_MAX | 条目与收藏列表默认分页 20、最大 100 | 否 |
| LIBRARY_SEARCH_QUERY_MAX | 条目搜索关键词最大长度默认 200 字符 | 否 |
| LIBRARY_FILTER_VALUE_MAX | 过滤规则匹配值去首尾空白后的最大长度默认 500 字符，须为正数 | 否 |
| POLLING_ENABLED | 是否启用 Quartz 自动轮询；默认 `true`，关闭后手动刷新仍可用 | 否 |
| POLLING_SCHEDULE_INTERVAL | 自动轮询间隔，默认 5m，范围 10s–24h | 否 |
| POLLING_INITIAL_DELAY | 启动后首次自动轮询延迟，默认 30s，范围 0–1h | 否 |
| POLLING_BATCH_SIZE | 单次自动任务最多领取源数，默认 10，范围 1–500 | 否 |
| POLLING_LEASE_DURATION | 单源轮询租约有效期，默认 2m，范围 10s–1h | 否 |
| POLLING_RETRY_BASE / RETRY_MAX / JITTER_RATIO | 失败指数退避基础默认 5m、上限默认 6h（≥ base）、抖动比例默认 0.2（0–0.5） | 否 |
| FETCH_MAX_CONCURRENCY / PER_HOST_DELAY | 抓取并发与每主机频率限制（尚未实现，当前通过 `POLLING_BATCH_SIZE`/间隔做粗粒度上限） | 否 |
| CONTENT_FETCH_ENABLED | 是否启用 Quartz 自动正文抓取；默认 `true`，关闭后手动重试端点仍可用 | 否 |
| CONTENT_FETCH_SCHEDULE_INTERVAL / INITIAL_DELAY | 自动正文抓取间隔默认 1m（10s–24h）；首次延迟默认 30s（0–1h） | 否 |
| CONTENT_FETCH_BATCH_SIZE / LEASE_DURATION / MAX_ATTEMPTS | 单次自动任务最多领取正文数默认 5（1–100）；单篇租约默认 2m（10s–1h）；最大尝试次数默认 3（1–10） | 否 |
| CONTENT_FETCH_RETRY_BASE / RETRY_MAX / JITTER_RATIO | 正文抓取指数退避基础默认 5m、上限默认 1h（≥ base）、抖动比例默认 0.2（0–0.5） | 否 |
| CONTENT_FETCH_MIN_TEXT_LENGTH / MAX_DOM_NODES / MAX_SANITIZED_CHARS / MAX_PLAIN_TEXT_CHARS | 最短正文默认 200 字符（1–100000）；DOM 节点上限默认 50000（100–1000000）；净化 HTML 上限默认 500000 字符（1000–5000000）；纯文本上限默认 500000 字符（1000–5000000） | 否 |
| CONTENT_FETCH_IMAGES_ENABLED / MAX_IMAGES_PER_ARTICLE / MAX_IMAGE_BYTES / MAX_TOTAL_IMAGE_BYTES_PER_ARTICLE / MAX_IMAGE_PIXELS | 正文图片抓取与内嵌；默认开启；单篇最多 8 张（1–50）；单图最大 2 MiB（1024–2097152）；单篇累计默认 6 MiB（不小于单图上限且不超过 64 MiB）；单图像素上限默认 16000000（1–100000000）；关闭后不抓取/内嵌图片；启动时校验 | 否 |
| DELIVERY_BATCH_PAGE_SIZE_DEFAULT / MAX | 批次列表默认分页 20、最大 100（均 1–100 且默认不大于最大）；启动时校验 | 否 |
| DELIVERY_BUILD_LEASE_DURATION | 批次 EPUB 构建租约有效期，默认 `2m`，范围 `10s`–`1h`；启动时校验 | 否 |
| DELIVERY_SEND_LEASE_DURATION | 批次 SMTP 发送租约有效期，默认 `2m`，范围 `10s`–`1h`；租约过期的 `SENDING` 核对为 `UNCERTAIN`，不自动重发；启动时校验 | 否 |
| DELIVERY_MAX_ITEMS / MAX_CANDIDATES / MAX_EPUB_BYTES | 单批最多条目数默认 20（1–100）；单次预览/批次扫描最多候选数默认 500（1–5000 且 ≥ `DELIVERY_MAX_ITEMS`）；单个 EPUB 最大字节估算/校验上限默认 26214400（25 MiB，范围 1024–104857600）；启动时校验 | 否 |
| DELIVERY_ARTIFACT_DIR | 生成 EPUB 的持久化根目录，默认 `data/epubs`（非空）；Compose 注入 `/var/lib/open-kindle-rss/epubs` 并挂载 `app_data` 卷；API 不返回内部路径 | 否 |
| DELIVERY_AUTOMATION_ENABLED | 是否注册 Quartz 持久化自动投递计划任务（`enabled`）；默认 `false`，关闭时手动批次/发送端点仍可用；启动时校验 | 否 |
| DELIVERY_AUTOMATION_SCHEDULE_INTERVAL / INITIAL_DELAY | 自动投递计划扫描间隔默认 `1m`（10s–24h）；首次延迟默认 `30s`（0–1h）；Quartz 触发器使用 `NEXT_WITH_REMAINING_COUNT`；启动时校验 | 否 |
| DELIVERY_AUTOMATION_PLAN_BATCH_SIZE / BUILD_BATCH_SIZE / SEND_BATCH_SIZE | 单次扫描最多处理到期计划数默认 20（1–500，每用户每轮最多推进一个待处理窗口）；最多构建批次数默认 10（1–100）；最多自动发送批次数默认 5（1–100）；启动时校验 | 否 |
| DELIVERY_AUTOMATION_MAX_BACKLOG_WINDOWS | 单个计划允许自动追赶的最大到期未处理窗口数（`max-backlog-windows`）；默认 `3`，范围 `1`–`365`；超过阈值时自动调度挂起该计划并保留原窗口，需人工确认后通过运维 API 释放；启动时校验 | 否 |
| DELIVERY_AUTOMATION_AUTO_SEND_ENABLED | 是否自动发送 `SCHEDULED` 且 `READY` 的批次（`auto-send-enabled`）；默认 `false`，开启时要求 `DELIVERY_AUTOMATION_ENABLED=true`；`UNCERTAIN`/终态不自动重发；启动时校验 | 否 |
| DELIVERY_SAFETY_INSTANCE_MARKER_FILE | 本地卷实例运行标记文件路径（`delivery.safety.instance-marker-file`）；默认 `data/runtime/instance-token`，Compose 注入 `/var/lib/open-kindle-rss/runtime/instance-token`（位于 `app_data` 卷）；仅保存随机 UUID，不保存 secret；非空、≤1024 字符且不含 NUL，启动时校验 | 否 |
| OPERATIONS_RECOVERY_ENABLED | 是否注册 Quartz 持久化恢复作业（`operations.recovery.enabled`）；默认 `true`（测试基类覆盖为 `false`）；关闭仅停周期作业，启动恢复与手动 `/operations/recovery/run` 仍可执行 | 否 |
| OPERATIONS_RECOVERY_SCHEDULE_INTERVAL / INITIAL_DELAY | 恢复作业扫描间隔默认 `5m`（10s–24h）；首次延迟默认 `30s`（0–1h）；Quartz 触发器使用 `NEXT_WITH_REMAINING_COUNT`；启动时校验 | 否 |
| OPERATIONS_RECOVERY_BATCH_SIZE | 单次恢复扫描最多核对的过期/缺失租约 `SENDING` 批次数，默认 `100`（1–1000）；启动时校验 | 否 |
| OPERATIONS_CLEANUP_ENABLED | 是否注册 Quartz 持久化数据与 artifact 清理周期作业（`operations.cleanup.enabled`）；默认 `false`（测试基类覆盖为 `false`）；即使启用，周期作业也只做 dry-run 统计并写审计，破坏性清理只能由受认证/CSRF 保护的 apply API 显式确认触发 | 否 |
| OPERATIONS_CLEANUP_SCHEDULE_INTERVAL / INITIAL_DELAY | 周期清理 dry-run 间隔默认 `24h`（1h–7d）；首次延迟默认 `1m`（0–1h）；Quartz 触发器使用 `NEXT_WITH_REMAINING_COUNT`；启动时校验 | 否 |
| OPERATIONS_CLEANUP_BATCH_SIZE | 单类别单次清理最多处理的对象数，默认 `100`（1–1000）；dry-run/apply 候选计数会同时报告总数与是否截断；启动时校验 | 否 |
| OPERATIONS_CLEANUP_RETENTION_* | 独立保留期，均为时长且范围 1h–3650d：`LOGIN_TOKENS`/`SESSIONS`/`POLL_RUNS` 默认 `30d`，`ARTICLE_CONTENTS` 默认 `180d`，`FEED_ENTRIES` 默认 `365d`，`ARTIFACTS` 默认 `90d`，`TEMP_FILES` 默认 `1d`（受控目录遗留写入临时文件）；启动时校验 | 否 |
| EPUB_MAX_CHAPTER_CHARS / EPUB_MAX_ZIP_ENTRIES | 单个章节 XHTML 最大字符数默认 200000（4096–1000000）；EPUB ZIP 条目数上限默认 500（20–10000）；启动时校验 | 否 |
| APP_LOGIN_TOKEN_TTL / APP_SESSION_TTL | 登录令牌有效期默认 15m；会话有效期默认 30d | 否 |
| OPENAPI_ENABLED | 是否挂载 OpenAPI 3 描述与 Swagger UI；默认 `false`；显式开启后文档/UI 只读入口允许匿名查看，业务 API 仍要求会话与 CSRF；启动时校验 | 否 |
| OPENAPI_API_DOCS_PATH / OPENAPI_SWAGGER_UI_PATH | OpenAPI 文档与 Swagger UI 入口路径，默认 `/api/v1/openapi`、`/api/v1/swagger-ui.html`；必须位于 `/api/v1/` 下、由安全路径段组成、不得含空白/查询串/遍历段且两路径不同；显式启用后按这些路径推导文档/UI 匿名只读排除模式；启动时校验 | 否 |
| RATE_LIMIT_LOGIN_PER_IP / PER_EMAIL / GLOBAL / WINDOW | magic link 请求固定窗口限流；默认每 15 分钟单 IP 10、单邮箱 3、全局 100 次，窗口 1s–24h | 否 |
| DATA_RETENTION_DAYS | 数据清理策略 | 否 |

所有数值默认必须有边界校验。未列出具体默认值的项在阶段 0 定下合理保守值并说明依据。secret 不允许通过公开 API、异常堆栈或配置 dump 暴露。

## 2. 登录安全

- 登录 token 用安全随机数生成，足够熵；数据库只保留加盐或不可逆哈希；一次性、短时有效、不可重放。
- 请求 magic link 对存在/不存在邮箱返回相同文案与近似响应，避免枚举；按 IP、邮箱和全局限制频率；错误响应不泄露账户状态。
- 当前实现（阶段 1.2）：`APP_ALLOWED_LOGIN_EMAILS` 控制允许邮箱（空列表默认无人可登录）；允许邮箱首次请求创建 `ACTIVE` 用户；原始 token 不落库，只存 SHA-256 哈希；默认 15 分钟 TTL；请求 IP 仅以 SHA-256 哈希存 `request_ip_hash`；固定使用 `APP_PUBLIC_BASE_URL` 生成链接。
- 当前实现（阶段 1.3）：`POST /api/v1/auth/verify` 通过数据库条件更新原子消费一次性 token（仅未消费且未过期时写入 `consumed_at`），并在同一事务中创建会话；原始会话令牌为 32 字节安全随机数，只写入 HttpOnly、SameSite=Lax、Path=/ 的 `okr_session` Cookie，数据库只存 SHA-256 哈希。`APP_PUBLIC_BASE_URL` 为 `https://` 时 Cookie 自动带 Secure，本地 `http://` 开发地址不带 Secure，生产必须使用 HTTPS。会话默认 30 天（`APP_SESSION_TTL`，本项目候选值）；同一 token 重放、过期 token、未知 token 和禁用用户均返回统一 401，且不创建会话。
- 当前实现（阶段 1.4/1.6 更新）：`SessionAuthenticationService` 按 Cookie 令牌的 SHA-256 哈希查询会话，校验未撤销、未过期且所属用户未禁用，成功时更新 `last_seen_at`；任何失败原因统一返回 401 `UNAUTHENTICATED`，不区分未知/过期/撤销/禁用。`identity.adapter.web.AuthInterceptor` 默认保护所有 `/api/v1/**` 端点，仅显式白名单公开 `POST /api/v1/auth/magic-link`、`POST /api/v1/auth/verify`、`POST /api/v1/auth/logout`；`/auth/me` 与后续业务控制器通过 `CurrentSessionArgumentResolver` 注入 `AuthenticatedSession`，不再需要手工调用会话校验。`POST /api/v1/auth/logout` 仅撤销当前有效会话（条件更新 `revoked_at`），清除 Cookie 并返回 204，不影响其他会话；无 Cookie 时幂等返回 204，携带 Cookie 时必须通过 CSRF 校验。
- 当前实现（阶段 1.5）：`POST /api/v1/auth/magic-link` 在允许列表判断前按来源 IP、邮箱和全局固定窗口限流；默认 15 分钟单 IP 10 次、单邮箱 3 次、全局 100 次（本项目候选值，`RATE_LIMIT_LOGIN_*` 可调，窗口 1s–24h）。超限返回 429 `RATE_LIMITED` 与 `Retry-After`，不创建用户/token、不发邮件；限流对所有邮箱一致，避免通过 429 推断允许列表。计数器为进程内 Guava Cache，键只保存 IP/邮箱的 SHA-256 哈希，最多跟踪 10,000 个键，应用重启后清空；单实例个人部署可接受，多实例部署需替换为共享限流器。限制：经 Compose `web` nginx 代理时 `getRemoteAddr()` 是代理容器地址，单 IP 桶会被所有客户端共享；未实现可信代理转发头解析，阶段 1 不将单 IP 桶作为唯一公网防线。
- 当前实现（阶段 1.6，CSRF 与安全响应头）：采用同步器令牌模式。服务端用原始会话令牌对固定标签做 HMAC-SHA256 派生 `csrfToken`，只通过 `/auth/verify` 与 `/auth/me` 的 JSON 响应返回给同源前端（不写入 Cookie、URL、数据库或日志）；每个会话对应唯一令牌，随会话变化。携带 `okr_session` Cookie 的 POST/PUT/PATCH/DELETE 请求（包括 logout）必须带匹配的 `X-CSRF-Token` 头，使用常量时间比较；缺失/不匹配返回 403 `CSRF_FAILED`（`retryable=false`）。`magic-link` 与 `verify` 不使用会话 Cookie，显式豁免 CSRF。前端在 `AuthProvider` 内存中保存令牌，所有写请求由 API 客户端自动附加；页面刷新后重新请求 `/auth/me` 获取。未引入 `okr_csrf` Cookie，也无需数据库迁移。后端所有响应附加 `Referrer-Policy: no-referrer`、`X-Content-Type-Options: nosniff`、`X-Frame-Options: DENY`，`/api/**` 附加 `Cache-Control: no-store`；nginx 额外附加 CSP（`script-src 'self'`、`style-src 'self' 'unsafe-inline'` 以兼容 Ant Design 运行时样式）与 `Permissions-Policy`。开发模式下 Vite 也设置 `Referrer-Policy` 等基础安全头。
- 登录 token 仅承载一次认证，不用作长期会话。验证成功后创建新会话，存储其哈希，设置 Secure/HttpOnly/SameSite Cookie，并按上述同步器令牌校验 CSRF。
- 邮件链接使用固定配置的 APP_PUBLIC_BASE_URL，不基于不可信 Host header 拼接。
- 禁止将 magic link token 放在外部分析/追踪系统；前端验证页读取 token 后立即用 `history.replaceState` 清除 URL 参数，前端 `index.html`、Vite 开发头与 nginx 均设置严格 `Referrer-Policy: no-referrer`。
- 账户允许列表由部署方维护；首版没有管理员角色/管理界面，也不开放匿名公开注册。`APP_ALLOWED_LOGIN_EMAILS` 中的邮箱首次登录自动创建 `ACTIVE` 用户；从允许列表移除只阻止新登录，不会立即撤销已有会话。需要立即撤销活跃会话时由数据库管理员将 `app.app_user.status` 置为 `DISABLED`（当前需手工执行并记录审计）；增加/撤销流程记录在 docs/11 第 5 节。

## 3. SSRF 与抓取边界

对 feed URL、条目链接、重定向和图片 URL 执行 docs/07 的 DNS/IP 校验、协议限制、超时、大小及并发限制；校验发生在每次连接/重定向。拒绝私网、回环、链路本地、云元数据、IPv6 本地和绕过编码地址。容器可增加出站网络规则作为第二道防线。

当前实现（阶段 3，轮询）：`SafeFeedFetcher` 新增 ETag/Last-Modified 条件请求并保留 SSRF/重定向/超时/大小限制；轮询沿用同一 `FeedFetcher` 端口与 `FeedUrlPolicy`/`PublicAddressPolicy`，条目链接经 `FeedUrlPolicy.validateInput` 规范化后入库，后续正文抓取阶段仍须在抓取前执行完整公网校验。Quartz 使用独立 `quartz` schema 的 JDBC JobStore，默认不启用集群；`polling.*` 参数在启动时做范围校验，默认值为本项目候选配置。`poll_run` 与日志仅记录错误码/异常类型/HTTP 状态，不记录远端响应体或堆栈；JSON 错误响应不包含远端内容。

当前实现（阶段 2，手动 Feed 发现）：`FeedUrlPolicy` 做 URL 语法/规范化与初始 DNS 公网校验；`SafeFeedFetcher` 使用 Apache HttpClient 5，禁用自动重定向/重试/Cookie，手动跟随重定向并逐个重新校验目标、禁止 HTTPS→HTTP 降级；`ValidatingDnsResolver` 在实际建立连接时再次执行 `PublicAddressPolicy` 公网校验，以缓解预校验与连接之间的 DNS rebinding。`PublicAddressPolicy` 默认拒绝 loopback、私网、CGNAT、链路本地/metadata、组播、保留/文档网段、IPv6 ULA/link-local/multicast/Teredo/6to4/NAT64 和 IPv4-mapped IPv6。默认限制为响应体 2 MiB、重定向 3 次、连接 5s、读取 10s、HTML 候选 5 个（`FEED_FETCH_*`，本项目候选配置）；TLS 校验保持开启。响应 `Content-Type` 保留并规范化 `charset` 参数，避免 Rome 按 US-ASCII 解码中文。2026-12-31 已对真实公网 `https://www.tmtpost.com/rss.xml` 完成抓取并修复该字符集缺陷；其他真实站点、DNS rebinding/重定向实测与容器出站策略仍未验证。阶段 4.1 正文抓取通过 `SafeArticleFetcher` 委托同一 `FeedFetcher`/`SafeFeedFetcher` 复用上述 URL/DNS/重定向/超时/响应体限制，仅接受 `text/html`/`application/xhtml+xml`，并新增 Readability4J + Jsoup allowlist 净化、DOM 节点上限与净化 HTML/纯文本长度上限（`CONTENT_FETCH_*`，本项目候选配置）。2027-01-01 起正文图片抓取通过 `SafeArticleImageFetcher` 复用同一公网地址/重定向/超时/响应体边界，仅接受 `image/jpeg`/`image/png`，校验实际编码格式并先读宽高拒绝超像素，再在内存中重编码去除元数据；单张失败/超限/SSRF 拦截按跳过处理，不影响正文 `READY`，图片响应体与原始 URL 不进入错误信息或日志。正文响应体、解析堆栈与完整敏感 URL 不进入日志或 API 错误；`article_content.last_error_code` 仅保存稳定错误码。2026-12-31 已通过真实 RSS 全链路抓取并净化 19 篇文章（`READY=19`）；恶意超大页面与真实客户端异常/重定向实测仍未执行。

不能允许抓取响应自动访问任意 CSS、脚本、iframe 或外部字体。不要使用浏览器自动化加载内容页。请求头不转发用户 cookie、Authorization 或本机内部凭据。当前 `SafeFeedFetcher` 仅发送固定 User-Agent/Accept/Accept-Encoding，不转发调用方凭据或 Cookie。

## 4. 内容安全与数据保护

- HTML 按 allowlist 清理；页面 CSP 限制脚本和远程源；EPUB 内容不带可执行脚本。
- 使用参数化 SQL/ORM；分页和排序字段白名单化；过滤规则正则默认禁用，避免 ReDoS。
- 当前实现（阶段 5.1）：`GET/PUT /api/v1/delivery-plan` 与 `POST /api/v1/delivery/preview` 均由全局认证拦截器保护，写端点校验 `X-CSRF-Token`；计划读写始终按会话 `user_id`，用户只能读写自己的唯一计划；`kindleEmail` 在服务端规范化后保存，API 仅返回脱敏值（`X***@domain`），错误消息不包含原值，`DeliveryPlan.toString()` 输出 `<redacted>`；`schedule_config` 仅接受白名单 `windowPolicy`（`DAILY_V1`），不接受 cron 或任意表达式；SMTP secret 不进入用户 API 或计划表；`delivery.max-items/max-candidates/max-epub-bytes` 启动时校验范围；预览只读当前用户启用订阅与启用规则覆盖的窗口候选，复用参数化 JDBC 查询，不写入计划/批次/规则/正文，不触发任何邮件发送。
- 当前实现（阶段 5.2）：`POST/GET /api/v1/delivery/batches`、`GET /api/v1/delivery/batches/{id}` 与 `POST /api/v1/delivery/batches/{id}/cancel` 均要求有效会话，写端点校验 `X-CSRF-Token`；所有批次查询、取消与列表 SQL 均带当前会话 `user_id`，不存在或他人批次统一 404 `DELIVERY_BATCH_NOT_FOUND`；手动创建 `Idempotency-Key` 必须为 UUID 并映射 `trigger_request_id`，同用户幂等重放返回既有批次，跨用户唯一键不共享；`delivery.batch-page-size-default/max`（1–100 且默认不大于最大）与 `delivery.build-lease-duration`（10s–1h）启动时校验；批次详情只返回快照元数据、`content_source` 与字符数，不回显完整正文、`artifact_location`、租约持有者、完整 Kindle 邮箱或 `recipient_hash`；列表游标仅编码 `(created_at, id)` 且畸形返回 400；取消仅允许 `PLANNED`/`BUILDING`/`READY`/`PARTIAL`/`FAILED`，对 `SENDING`/`SENT`/`UNCERTAIN` 返回 409；批次/快照/租约写入使用参数化 SQL、部分唯一索引条件插入与状态/持有者条件更新，不使用数据库级联删除；本阶段不调用 `MailSender`、不生成或发送 EPUB。
- 当前实现（阶段 5.3）：`GET /api/v1/delivery/batches/{id}/download` 通过全局认证拦截器按会话用户隔离，未知或他人批次统一 404 `DELIVERY_BATCH_NOT_FOUND`；响应不缓存（`SecurityHeadersFilter` 对下载路径统一设置 `Cache-Control: private, no-store`，其余 `/api/**` 为 `no-store`），`Content-Disposition` 使用 ASCII 安全文件名与 UTF-8 `filename*`，不暴露内部 `artifact_location` 或目录路径。artifact 存储拒绝绝对路径、反斜杠、空字符、`..` 越界与符号链接，写入使用同目录临时文件 + 原子移动，读取前限制大小并重新校验 SHA-256，数据库大小/哈希不符、缺失或不可读返回 410 `DELIVERY_EPUB_UNAVAILABLE`。EPUB 生成不访问网络、不调用 `MailSender`：`FULL_TEXT` 快照 HTML 重新按 allowlist 净化并仅允许安全 http/https 链接（带 `rel="nofollow noopener noreferrer"`），移除脚本/事件属性/内联样式/表单/嵌入元素与远程资源，模板 `v7` 起 `<img>` 仅按原始 URL 精确匹配批次图片快照并映射为本地 `../images/<hash>.<jpg|png>`，未匹配/失败图片仍输出可读占位文本；封面为内置确定性 PNG（模板 `v4` 起不再使用 SVG，模板 `v5` 起为 1200x1600 并带 EPUB 2 兼容 cover 元数据）；`SUMMARY` 输出纯文本并标注“摘要（正文未取得）”且不携带图片快照；模板 `v6` 起 `ul`/`ol` 仅输出 `li` 直接子元素并将非法直接子元素归并入 `li`，避免 EPUBCheck `RSC-005`。生成器与校验器拒绝远程、越界、未登记或哈希/MIME 不一致的图片引用；图片快照随批次隔离，隐私删除仅删除本人批次图片快照而保留共享 `article_image`。`epub.max-chapter-chars`/`epub.max-zip-entries` 与 `delivery.artifact-directory` 启动时校验；下载与构建均不发送邮件。真实 SMTP 已用于发送测试书与真实 19 篇 RSS 批次（`v5` 已 SMTP `ACCEPTED`，但含 2 个列表结构错误；`v6` 修复待重新生成/发送复检，设备确认见 docs/17）。
- 当前实现（阶段 6）：`POST /api/v1/delivery/batches/{id}/send` 受全局认证拦截器保护，要求当前会话与 `X-CSRF-Token`；批次与计划按当前用户隔离，未知/他人批次 404，未配置计划 404；仅 `READY` 批次可领取发送租约并调用 `MailSender`，活跃 `SENDING` 租约 409，过期/缺失租约核对为 `UNCERTAIN` 并返回 409，不自动重发；`SENT`/`FAILED`/`UNCERTAIN` 必须 `confirmResend=true` 克隆不可变快照创建带 `resent_from_batch_id` 的新审计批次。发送前重新校验 EPUB 文件名/大小/SHA-256 与受控 artifact，失败记 `DELIVERY_EPUB_UNAVAILABLE` 且不调用 SMTP；`delivery.send-lease-duration` 默认 2m、10s–1h 启动校验，复用批次租约列不新增迁移。`SmtpMailSender` 使用 `MimeMessageHelper` UTF-8 正文与 MIME 附件、拒绝发件/收件/主题中的 CR/LF/控制字符和超长头字段，附件对象校验安全文件名/MIME/非空字节并防御性拷贝；异常仅保留稳定错误码（明确拒绝/认证/未配置/准备失败→`REJECTED`/`FAILED`，超时/断连/未知运行时→`UNKNOWN`/`UNCERTAIN`），异常消息、`toString()`、API 响应与日志不包含完整收件邮箱、`recipient_hash`、正文、附件字节、artifact 路径或 SMTP secret。`delivery_attempt` 仅保存 `recipient_hash`（完整规范化 Kindle 邮箱 UTF-8 的 SHA-256）和可选 `smtp_message_id`，不保存完整邮箱或 SMTP 会话；自动化测试使用本地 GreenMail sink 与 mock `MailSender`。2026-12-31 已使用真实外部 SMTP 多次发送测试 EPUB 与 19 篇真实 RSS 批次并记录 `SENT`/`ACCEPTED`；SMTP 接受不等同于 Kindle 设备已收到/阅读，设备反馈与待验证项见 docs/17。
- 当前实现（阶段 7.1）：`delivery.automation.*` 启动时校验范围，自动计划调度与自动发送默认均为 `false`；`auto-send-enabled=true` 必须同时 `enabled=true`，避免仅开自动发送产生无效配置。自动计划仅在显式启用时注册持久化 Quartz 作业/触发器；`DeliveryPlan` 持久化下一窗口游标（UTC），自动窗口处理在事务内锁计划行、写 `delivery_schedule_run`（含空窗口 `WINDOW_EMPTY`）并以 `plan_version` + 窗口终点条件推进游标，misfire/关机补跑保留原计划窗口而不改成当前日；自动构建复用既有租约/失败清理，自动发送仅选取连接 `enabled=true` 计划的 `SCHEDULED/READY` 批次并复用既有 `UNCERTAIN` 保护，不自动重试 `SENT`/`FAILED`/`UNCERTAIN`，暂停计划不发送。窗口/自动发送日志仅包含用户/批次 UUID、窗口、版本、延迟秒数、决策/结果/错误码或异常类名，不记录完整邮箱、标题、正文、artifact 路径、附件字节或 SMTP secret；`DeliveryScheduleRun` 与配置错误输出不包含 secret。不新增公开 API，不修改既有会话/CSRF/OpenAPI 边界，前端不变。
- 当前实现（阶段 7.3）：新增 `operations.cleanup.*`（`OPERATIONS_CLEANUP_*`）启动时校验范围：`enabled` 默认 `false`，`schedule-interval` 1h–7d（默认 24h），`initial-delay` 0–1h（默认 1m），`batch-size` 1–1000（默认 100），六类保留期默认 30d/30d/30d/180d/365d/90d 且范围 1h–3650d。周期作业仅做 dry-run 统计并写入 `app.cleanup_run` 审计；破坏性清理仅由受全局会话与 CSRF 保护的 `POST /api/v1/operations/cleanup/apply` 触发且必须显式 `{"confirmApply":true}`（缺失/`false`/`null` 返回 409 `CLEANUP_CONFIRMATION_REQUIRED` 且不改数据）。清理不删除收藏引用、任何状态批次快照引用条目、非终态正文（`PENDING`/`FETCHING`/`RETRY_WAIT`）及任何 `PLANNED`/`BUILDING`/`READY`/`SENDING`/`UNCERTAIN` 批次引用正文；artifact 仅清理 `SENT`/`PARTIAL`/`FAILED`/`CANCELLED` 终态且删除受控目录文件成功后才清空 `artifact_location`；审计与 API 响应仅含模式/触发/操作者用户 ID/类别候选与受影响计数/失败数/候选对象 UUID，不记录或返回邮箱、token、正文、错误明细或 artifact 路径；日志仅记录运行 UUID、模式、触发、类别计数与异常类名。清理服务逐类别隔离异常并计入 `failures`。前端不变。
- 当前实现（阶段 7.4）：新增只读 `GET /api/v1/operations/status`（无新配置、无新迁移），受全局会话保护，不因 OpenAPI 启用而匿名开放；状态汇总只返回计数、枚举、时间与布尔标志，不返回邮箱、正文、令牌、`secret`、SMTP 主机/凭据/发件地址、Feed URL 或 artifact/临时目录路径。`SmtpMailConfigurationStatusProvider` 只判断主机非空且发件地址非默认占位 `no-reply@example.invalid`，不发起连接；`FileStoreStorageStatusReader` 只读查询卷容量且沿父目录查找，不创建目录；`QuartzSchedulerStatusReader` 异常仅记录异常类名并降级为不运行/零计数。阶段 7.4 时最近备份时间/过期状态暂无数据来源，不在响应中伪造；该数据来源由阶段 7.8 以只读状态文件补充。
- 当前实现（阶段 7.5）：新增 `delivery.automation.max-backlog-windows`（`DELIVERY_AUTOMATION_MAX_BACKLOG_WINDOWS`，默认 3，范围 1–365，启动校验）；超过阈值的计划挂起状态持久化在 `delivery_plan`（迁移 `V9` 增加可空 `backlog_hold_since`/`backlog_released_through` 与 CHECK），新表 `delivery_backlog_release` 仅保存释放审计元数据（计划版本、释放水位、当时到期窗口数、操作者与时间），两用户外键保持 NO ACTION。受全局会话保护的只读 `GET /api/v1/operations/delivery-backlog` 只返回当前用户计划的窗口、计数、布尔与时间，不含邮箱、正文或路径；`POST /api/v1/operations/delivery-backlog/release` 受会话与 `X-CSRF-Token` 保护，必须显式 `confirmBacklogReviewed=true` 否则 409 `DELIVERY_BACKLOG_CONFIRMATION_REQUIRED`，未配置计划 404 `DELIVERY_PLAN_NOT_FOUND`；未处于挂起时幂等返回且不写审计，实际释放仅解除计划积压挂起，不解除实例级安全门控、不发送/重发任何批次、不绕过 `UNCERTAIN` 保护；日志仅包含 `userId`/`planVersion`/窗口/计数/时间，不包含邮箱、正文或路径。前端不变。
- 当前实现（阶段 7.6）：新增当前用户隐私删除 API：`GET /api/v1/operations/privacy/deletion-preview` 只读返回当前用户各类个人数据、将解除的跨用户重发关联与 artifact 文件计数（不含邮箱、姓名、正文、令牌或路径，不修改数据或文件）；`POST /api/v1/operations/privacy/delete` 受全局会话与 `X-CSRF-Token` 保护，必须显式 `{"confirmDelete":true}` 否则 409 `PRIVACY_DELETION_CONFIRMATION_REQUIRED`，存在 `BUILDING`/`SENDING` 批次返回 409 `PRIVACY_DELETION_IN_PROGRESS`，任一受控 artifact 无法安全删除（越界/符号链接/目录/I/O 检查失败）返回 409 `PRIVACY_DELETION_ARTIFACT_FAILED` 且不修改数据库或文件。成功时在单事务内锁定计划/批次与 `ACTIVE` 用户行，按依赖顺序显式删除本人过滤规则/收藏/订阅/分组/投递计划/批次/条目快照/尝试/调度记录/积压释放审计/登录令牌/会话，解除他人批次指向本人批次的重发关联（`resent_from_batch_id` 置空），删除本人受控 artifact，并将 `app_user` 匿名停用为不可逆墓碑（清空展示名、邮箱改为 `deleted+<uuid>@deleted.invalid`、状态 `DISABLED`、保留 UUID 行以维持实例级审计 NO ACTION 外键）；共享 `FeedSource`/`FeedEntry`/文章正文与其他用户数据保持不变，当前会话失效。迁移 `V10` 新增 `privacy_deletion_audit`（17 列，仅用户 UUID、删除时间与 14 项计数，CHECK 非负、用户唯一、NO ACTION 外键、索引与中文注释），响应/日志/审计不含邮箱、姓名、正文、令牌、路径或 secret；无新增配置项；前端不变。
- 当前实现（阶段 7.7）：新增 `operations.cleanup.retention.temp-files`（`OPERATIONS_CLEANUP_RETENTION_TEMP_FILES`，默认 `1d`，范围 `1h`–`3650d`，启动校验）并纳入既有清理 dry-run/apply 与 `cleanup_run` 审计。按当前代码实现，抓取在内存处理、无抓取临时目录；仅清理受控目录中本应用实际创建的临时文件：artifact 根下 UUID 批次目录内 `.tmp-*.epub` 与实例标记文件同目录 `instance-token-*.tmp`。`FilesystemTempFileCleanupStore` 仅识别受控非符号链接目录内的匹配命名普通文件且修改时间早于 cutoff，不递归、不跟随符号链接、不删除目录或非匹配文件；候选 ID 为按受控相对位置确定性派生的不透明 UUID，响应/审计/日志不输出路径或文件名；删除前重新校验候选 ID、目录与普通文件属性及修改时间，缺失视为幂等成功，非法/越界/篡改/I/O 失败计入 `failures`。`cleanup_run` 迁移 `V11` 增加仅计数的 `temp_file_candidates`/`temp_file_affected`（22 列，重建非负、受影响不超过候选与 dry-run 零受影响 CHECK，中文注释）；无新增 API/错误码，前端不变。
- 当前实现（阶段 7.8）：新增 `operations.backup.*`（`OPERATIONS_BACKUP_STATUS_FILE` 默认 `data/runtime/last-backup-at`，Compose 为 `app_data` 卷内 `/var/lib/open-kindle-rss/runtime/last-backup-at`；`OPERATIONS_BACKUP_MAX_AGE` 默认 `7d`，范围 `1h`–`365d`，启动校验非空路径/长度/空字符与范围）。应用不执行备份，`FileBackupStatusReader` 仅以 `NOFOLLOW_LINKS` 只读解析外部备份流程写入的单行 UTC ISO-8601 时间戳状态文件：仅接受非符号链接普通文件、UTF-8 内容 1–64 字节、无多行、可解析且不晚于当前时刻；缺失、不可读、目录、符号链接、非法、超长或未来时间均降级为 `available=false`/`lastBackupAt=null`/`ageSeconds=null`/`overdue=true`，不创建或修改文件、不返回路径或文件内容，异常日志只记录异常类名。`GET /api/v1/operations/status` 响应新增 `backup` 字段（`available`、`lastBackupAt`、`ageSeconds`、`maxAgeSeconds`、`overdue`），`ageSeconds <= maxAgeSeconds` 视为未过期；该字段仅表示外部写入的成功备份时间记录与过期阈值，不代表备份可恢复或已完成恢复演练。无新增 API 路径/错误码/数据库迁移；状态读取仍只读受会话保护，前端不变。
- 当前实现（阶段 7.9）：新增受全局会话保护、只读的 `GET /api/v1/operations/diagnostics`（无 CSRF 要求，不因 OpenAPI 启用而匿名开放），无新配置项、迁移或错误码。仅返回应用名称/构建版本/Java 运行时版本、JDBC metadata 数据库可达性与产品名称/版本、Flyway 版本化迁移当前版本/已应用数/待应用数/是否最新、liveness/readiness 探针状态码与既有脱敏运维状态；不返回邮箱、正文、令牌、凭据、完整 URL 查询参数、JDBC 连接串/主机/用户名/密码、数据库名、迁移脚本路径/SQL、存储或备份状态文件路径、健康明细/组件信息与异常消息。各观测点独立隔离异常并降级为安全默认值，日志仅记录异常类名；不读取包含邮件健康检查的聚合健康，避免查看诊断触发外部 SMTP 连接，不调用 `MailSender`、不修改任何状态。`BuildApplicationInfoProvider` 只读取构建版本与 Java 版本，不读取环境变量列表或 JVM 参数。当前端点不是 ZIP 诊断包，不提供错误码样例，也不导出配置是否存在布尔值；前端不变。
- 当前实现（阶段 7.2）：`delivery.safety.instance-marker-file` 与 `operations.recovery.*` 启动时校验范围；`delivery_safety_state` 默认暂停、`delivery_automation` 自动调度/自动构建/自动发送在持久门控暂停时全部跳过（手动批次/发送端点不受影响）；启动时 `DeliverySafetyService.verifyInstanceMarker()` 将数据库 `app.runtime_instance_state` 随机令牌与本地卷标记文件比对（文件只存随机 UUID，不是 secret），缺失/损坏/不一致视为疑似备份恢复，暂停自动投递、追加 `BACKUP_RESTORE_DETECTED` 审计与积压计数快照并轮换令牌；日志仅记录结果/异常类型，不输出令牌、完整邮箱、正文、artifact 路径或 SMTP secret。`OperationsController` 的 4 个运维端点受全局会话与 CSRF 保护（不因 OpenAPI 启用而匿名开放）：`GET /operations/delivery-safety`、`POST /operations/delivery-safety/pause`、`POST /operations/delivery-safety/resume`（必须 `confirmBacklogReviewed=true` 且无 `SENDING` 批次，否则 409）、`POST /operations/recovery/run`；响应与审计事件仅包含状态/原因/时间、操作者用户 ID、批次状态计数与恢复计数，不包含批次内容、邮箱、正文、artifact 路径或 secret；`RecoveryService` 对过期/缺失 `SENDING` 租约逐个复用既有保守核对逻辑转 `UNCERTAIN`，不调用 `MailSender`、不自动重发 `UNCERTAIN`。前端不变。
- 当前实现（阶段 4.3）：`GET/POST/PATCH/DELETE /api/v1/filter-rules` 与 `POST /api/v1/filter-rules/preview` 全部要求有效会话，写端点校验 `X-CSRF-Token`；规则读写 SQL 始终带当前会话 `user_id`，未知或他人规则统一 404，作用域订阅也校验当前用户归属；`REGEX` 在创建/更新/预览阶段明确拒绝（400 `UNSUPPORTED_FILTER_OPERATOR`），不执行用户提供的正则；规则名称与匹配值去首尾空白后限制长度，`library.filter-value-max` 默认 500；预览使用参数化 JDBC 与 `LIMIT` 读取当前用户订阅可见条目，不读取原始 HTML 或跨用户条目，不持久化任何变更。
- 当前实现（阶段 4.2）：`GET /api/v1/entries` 的来源/收藏/时间/关键词过滤与 `GET /api/v1/favorites` 分页均为参数化 JDBC SQL，游标由服务端编码并校验格式；关键词使用 `ILIKE` 时转义 `%`/`_`/`\`，不拼接用户输入；条目可见性与收藏状态始终限定当前会话 `user_id`，不存在或不可见条目统一 404 避免枚举。
- 文件名清理路径遍历；ZIP 解压功能（如导入时实现）限制路径、文件数和展开大小。
- 对用户邮箱、SMTP 主机、源 URL、异常文本在日志中脱敏；全文和 SMTP payload 不记日志。
- TLS 用于浏览器和反向代理；DB 内部网络访问。用户自管 NAS 磁盘加密由部署环境决定，文档需说明备份文件可能含正文和邮箱。
- 依赖按发布锁版本，定期升级安全修复；容器以非 root 用户运行，只挂载必需目录。

## 5. 邮件安全

SMTP secret 通过 Docker secret/文件挂载优先；使用 TLS 和证书验证；禁用开放 relay；校验 Header CR/LF。邮件只发送用户明确配置的 Kindle 目标，避免滥发，并限制每日批次数/尝试数。阶段 6 后端实现了显式单批次发送/确认重发、头字段 CR/LF/控制字符拒绝、附件安全文件名与 MIME 校验、稳定错误码分类和不泄露敏感值的日志/异常；每日批次数/尝试数限流仍未实现，真实外部 SMTP 已单次/多次成功发送测试书与 19 篇真实批次（见 docs/17），但服务商长期稳定性、TLS/认证细节与独立日志审查仍未验证。

## 6. 网络和部署安全

- PostgreSQL 无 host port；应用容器默认不映射主机端口，仅 `web` 绑定 loopback；nginx 只代理 `/api/` 与两个健康探测端点，不代理其他 Actuator 管理端点；生产 HTTPS 配置和可信代理 header 白名单明确。
- 不信任任意 X-Forwarded-*；应用当前不读取转发头，等待后续引入按代理地址白名单校验后再用于客户端 IP/协议判断。Compose `web` 代理造成的单 IP 限流桶问题见第 2 节。
- 默认关闭调试模式、SQL 参数日志、Swagger/OpenAPI 入口和堆栈返回。当前实现（2026-12-27）：OpenAPI 3 描述与 Swagger UI 默认 `OPENAPI_ENABLED=false`，不挂载任何文档端点；仅显式开启时由 springdoc `2.10.3` 在 `/api/v1/` 命名空间提供（默认 `/api/v1/openapi`、`/api/v1/openapi.yaml`、`/api/v1/openapi/swagger-config`、`/api/v1/swagger-ui.html` 与 `/api/v1/swagger-ui/**`）。按用户要求，显式开启后查看文档与 Swagger UI 不需要登录：`IdentityWebConfiguration` 仅将根据 `openapi.*` 派生的文档与 UI 只读模式从 `AuthInterceptor` 排除，因此这些入口可匿名只读；业务 API（以及其他 `/api/v1/**` 路径）仍要求有效 `okr_session` 会话与写操作 CSRF 校验，Swagger UI 不自动派生 CSRF 令牌，写请求仍须手工提供 `X-CSRF-Token`（详见 docs/06 第 9 节）。部署者不得在不可信公网环境随意开启；个人部署使用后应恢复 `OPENAPI_ENABLED=false`。路径启动时校验必须位于 `/api/v1/` 下且不得含空白、查询串、`..` 遍历段或特殊字符；应用启动时还校验 `springdoc.api-docs.*`/`springdoc.swagger-ui.*` 的开关与路径始终与 `openapi.*` 一致，拒绝通过独立 `SPRINGDOC_*` 配置绕过默认关闭或受控路径校验（不一致则启动失败，错误不输出 secret）。关闭 Spring Boot 默认静态资源映射（`spring.web.resources.add-mappings: false`），使 `/webjars/swagger-ui/**`、`/swagger-ui.html`、`/swagger-ui/**`、`/v3/api-docs` 等默认公开路径返回 404。文档/UI 响应沿用 `/api/**` 的 `Cache-Control: no-store` 与安全响应头。公开契约快照 `docs/openapi/open-kindle-rss-v1.json` 不包含完整邮箱、SMTP/数据库 secret 或内部会话参数/类型。
- CORS 默认同源；若外部域名分离，明确配置精确 origin，禁止 wildcard + credentials。
- 安全更新、备份和暴露面检查频率由用户按环境管理；具体运维流程记录在 docs/13。

## 7. 安全事件处理

若 SMTP 凭据/登录 token 泄漏，撤销凭据/会话、停止投递、检查审计记录并轮换。若应用暴露公网且发现异常抓取或登录请求，暂时限制入口并检查 SSRF/日志。事件记录只保留必要证据，避免复制敏感内容。个人部署的事件联络方式由拥有者维护，不在仓库写真实地址。

## 8. 配置示例的规则

仓库只提交 `.env.example`，字段值使用 `change-me`/example 域名等无效占位，启动时拒绝明显默认 secret（当前数据库密码和 SMTP 密码均拒绝 `change-me`）。实际 `.env`、`.env.*`（`.env.example` 除外）、`secrets/`、本地数据目录 `data/` 与 `open-kindle-rss-backend/data/` 已加入 `.gitignore`；阶段 5.3 生成的 EPUB 默认落在 `data/epubs`（Compose 为 `app_data` 卷 `/var/lib/open-kindle-rss/epubs`），备份文件不得提交到仓库。`.env` 不自动加载，需由 shell 或 Compose 显式注入。环境变量命名在 Java 配置、Compose 和本文保持一致。
