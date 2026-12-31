# 06 — HTTP API 契约基线

## 1. 通用约定

- 根路径 `/api/v1`；JSON；UTF-8；时间戳 ISO-8601 UTC；分页采用 limit + opaque cursor，默认和最大值由配置限定。
- 后端授权每个用户资源；user_id 从会话解析，客户端不得指定覆盖。
- 写操作的幂等性通过资源唯一约束或 Idempotency-Key 支持；外部副作用必须可查状态。
- 错误格式：`{ "error": { "code": "...", "message": "...", "requestId": "...", "retryable": false } }`。message 可展示，内部细节只写脱敏日志。
- 未认证 401；无权限 403 或为防枚举返回 404；字段验证 400/422；限流 429；冲突 409；服务器错误 500。
- 当前已实现统一错误处理骨架（`common.web`）：每个响应携带服务端生成的 UUID `X-Request-Id`，错误体 `requestId` 与响应头一致并写入日志 MDC；字段验证返回 400 `VALIDATION_ERROR`，格式错误/畸形 JSON 返回 400 `INVALID_REQUEST`，未知路径 404 `NOT_FOUND`，方法不允许 405 `METHOD_NOT_ALLOWED`，媒体类型不支持 415 `UNSUPPORTED_MEDIA_TYPE`，不可接受 406 `NOT_ACCEPTABLE`；声明式 `ApiException` 返回指定状态/错误码/可重试性（如 401 `INVALID_OR_EXPIRED_TOKEN`/`UNAUTHENTICATED`、403 `CSRF_FAILED`、409 `CONFLICT`、429 `RATE_LIMITED`）；未预期异常只返回通用 500 `INTERNAL_ERROR`，日志仅记录 `requestId` 与异常类型，不输出异常消息或堆栈到响应。403/422/503 等业务状态码随对应模块实现接入同一格式。
- 当前响应头策略（阶段 1 收尾）：所有后端响应附加 `Referrer-Policy: no-referrer`、`X-Content-Type-Options: nosniff`、`X-Frame-Options: DENY`；`/api/**` 响应附加 `Cache-Control: no-store`。前端静态托管由 nginx 附加 CSP（允许同源脚本与 Ant Design 所需内联样式）、`Referrer-Policy: no-referrer`、`X-Content-Type-Options`、`X-Frame-Options` 与 `Permissions-Policy`；`index.html` 同时声明 `<meta name="referrer" content="no-referrer">`。
- 认证与 CSRF 默认策略（阶段 1 收尾）：除 `POST /api/v1/auth/magic-link`、`POST /api/v1/auth/verify`、`POST /api/v1/auth/logout` 外，所有 `/api/v1/**` 端点默认要求有效 `okr_session` 会话，缺失/无效/过期/撤销或禁用用户统一返回 401 `UNAUTHENTICATED`（`Authentication is required.`）。携带 `okr_session` Cookie 的 `POST`/`PUT`/`PATCH`/`DELETE` 请求还必须提供匹配的 `X-CSRF-Token` 头，否则返回 403 `CSRF_FAILED`（`CSRF validation failed.`、`retryable=false`）；`magic-link` 与 `verify` 不受 CSRF 校验。CSRF 令牌由服务端根据原始会话令牌派生，只在 `/auth/verify` 与 `/auth/me` 的 JSON 响应中返回，不写入 Cookie、URL 或日志。
- 以下是资源和行为契约基线；各节“已实现”记录当前落地范围，未标注项仍为规划。具体 DTO、OpenAPI 3 描述由后端 springdoc 从实现生成，当前已实现端点的版本化契约快照纳入 [docs/openapi/open-kindle-rss-v1.json](openapi/open-kindle-rss-v1.json)，机制见第 9 节。

## 2. 身份

| 方法 | 路径 | 用途 |
|---|---|---|
| POST | /auth/magic-link | 请求登录邮件；返回统一确认，防邮箱枚举 |
| POST | /auth/verify | 提交一次性 token，创建 HttpOnly 会话 Cookie |
| GET | /auth/me | 当前用户和非敏感配置摘要 |
| POST | /auth/logout | 撤销当前会话、清除 Cookie |

魔法链接 token 不应通过 Referer 泄漏；验证页面要从 URL 中尽快清除 token。邮件发送和请求频率受限。注册/allowlist 策略详见 docs/12。

已实现（阶段 1.2）：`POST /api/v1/auth/magic-link` 请求体 `{ "email": "..." }`，成功或未允许/无效/禁用邮箱统一返回 202 `{ "message": "If the address is allowed, a sign-in link has been sent." }`；空白/超长邮箱返回 400 错误包络。允许列表来自 `APP_ALLOWED_LOGIN_EMAILS`；允许邮箱首次请求创建 `ACTIVE` 用户；token 只存 SHA-256 哈希，默认 15 分钟过期；邮件链接固定为 `APP_PUBLIC_BASE_URL` + `/auth/verify?token=...`，不使用请求 Host 头。

已实现（阶段 1.3/1.6 更新）：`POST /api/v1/auth/verify` 请求体 `{ "token": "..." }`；有效 token 被原子消费并创建会话，返回 200 `{ "user": { "id": "uuid", "email": "规范化邮箱" }, "session": { "expiresAt": "ISO-8601 UTC" }, "csrfToken": "..." }`，同时通过 `Set-Cookie` 设置 `okr_session`（HttpOnly、SameSite=Lax、Path=/；`APP_PUBLIC_BASE_URL` 为 https 时加 Secure；默认 `Max-Age` 30 天，由 `APP_SESSION_TTL` 配置）。数据库只保存会话令牌的 SHA-256 哈希。无效、过期、已消费 token 或禁用用户统一返回 401 错误包络 `{ "error": { "code": "INVALID_OR_EXPIRED_TOKEN", ... } }`，不设置 Cookie；空白 token 返回 400 验证错误。

已实现（阶段 1.4/1.6 更新）：`GET /api/v1/auth/me` 是与所有受保护端点一样由 `AuthInterceptor` 注入当前会话的端点；有效时返回 200 `{ "user": { "id", "email" }, "session": { "expiresAt": "ISO-8601 UTC" }, "csrfToken": "..." }` 并更新 `last_seen_at`；缺少 Cookie、未知令牌、已撤销、已过期或所属用户禁用统一返回 401 `UNAUTHENTICATED`（message `Authentication is required.`），不设置 Cookie。`POST /api/v1/auth/logout` 公开但受 CSRF 保护：无 Cookie 时幂等返回 204 并清除 `okr_session`；携带会话 Cookie 时必须带匹配的 `X-CSRF-Token`，否则 403 `CSRF_FAILED`；通过后撤销当前有效会话并以 `Max-Age=0` 清除 `okr_session`（保留 HttpOnly、SameSite=Lax、Path=/，HTTPS 公开地址带 Secure），不影响其他会话。

已实现（阶段 1.5）：`POST /api/v1/auth/magic-link` 在允许列表判断前按来源 IP、邮箱和全局做固定窗口限流（默认 15 分钟单 IP 10 次、单邮箱 3 次、全局 100 次，可通过 `RATE_LIMIT_LOGIN_*` 调整）。超限返回 429 错误包络 `{ "error": { "code": "RATE_LIMITED", "message": "Too many requests", "retryable": true, ... } }`，并带 `Retry-After` 秒数响应头；被限流请求不创建用户/token、不发邮件，且无论邮箱是否在允许列表都同样处理，避免枚举。计数只保存在当前进程，应用重启后清空，适用于单实例部署。

已实现（阶段 1 收尾，前端路由）：`/login` 请求 magic link 并展示 202/400/429（含 `Retry-After`）结果；`/auth/verify` 读取邮箱链接中的一次性 token 后立即通过 `history.replaceState` 清除地址栏参数并只提交一次校验，成功后进入受保护的 `/`；受保护页面在未认证或收到 401 `UNAUTHENTICATED` 时跳转登录页，顶栏显示当前用户邮箱并提供登出按钮（自动携带 `X-CSRF-Token`）。前端在内存中保存 `csrfToken`，刷新后从 `/auth/me` 重新取得。

## 3. 来源目录与订阅

| 方法 | 路径 | 用途 |
|---|---|---|
| GET | /catalog/feeds | 分页检索来源目录，支持 query/category（类别是否启用 TBD） |
| POST | /catalog/discover | 对用户提供的 URL 执行安全发现/解析，不创建订阅 |
| GET | /subscriptions | 当前用户订阅列表、过滤状态 |
| POST | /subscriptions | 以 feed_source_id 或已验证发现结果创建订阅 |
| PATCH | /subscriptions/{id} | 启停、重命名、分组等允许字段 |
| DELETE | /subscriptions/{id} | 取消订阅，不删除共享源 |
| POST | /subscriptions/bulk | 批量创建/更新/删除，返回逐项结果 |
| POST | /subscriptions/{id}/refresh | 请求一次后台轮询，返回 poll_run_id |
| GET | /subscriptions/{id}/status | 最近轮询、条目数、错误码 |

目录记录要显式标识 curated/community/user-added 来源；若社区共享未确认，则禁止公开个人添加项。bulk API 必须限制数量并允许部分成功明细。

已实现（阶段 2 后端，均需有效会话；写端点需 `X-CSRF-Token`；当前未修改前端）：

- `GET /api/v1/catalog/feeds`：查询参数 `query`（可选，最长 200 字符）、`limit`（可选，默认由 `CATALOG_PAGE_SIZE_DEFAULT=20` 决定，范围 1–`CATALOG_PAGE_SIZE_MAX=100`）、`cursor`（可选 opaque 游标）。成功返回 200 `{ "items": [ { "id", "feedUrl", "siteUrl", "title", "description", "language", "status", "subscribed", "subscriptionId", "lastPolledAt", "nextPollAt", "failureCount", "lastErrorCode", "createdAt", "updatedAt" } ], "nextCursor": "..." | null }`；只返回 `ACTIVE` 源，`subscribed`/`subscriptionId` 始终按当前会话用户计算，`updated_at DESC, id DESC` 排序。搜索为参数化 `ILIKE` 并转义 `%`/`_`/`\`。`limit` 非法返回 400 `INVALID_PAGE_SIZE`，`query` 超长返回 400 `INVALID_QUERY`，游标格式非法返回 400 `INVALID_CURSOR`。
- `POST /api/v1/catalog/discover`：请求体 `{ "url": "https://..." }`；先做 URL 语法/长度校验和 SSRF 校验，再进行受限抓取与 Rome 解析，必要时探测 HTML 的 `link rel="alternate"` 候选（默认最多 5 个）。成功返回 200 `{ "source": { "id", "feedUrl", "siteUrl", "title", "description", "language", "status", "createdAt", "updatedAt" }, "created": true | false }`；只 upsert 共享 `FeedSource`，不创建当前用户订阅。重复发现同一规范化 `feedUrl` 更新源元数据并返回 `created=false`。错误码：400 `INVALID_FEED_URL`、400 `FEED_URL_BLOCKED`（非公网/回退降级）、422 `FEED_TOO_LARGE`、422 `FEED_PARSE_FAILED`（非 HTML 且不是有效 Feed）、422 `FEED_NOT_FOUND`（HTML 无有效候选）、502 `FEED_DNS_FAILED`/`FEED_TLS_FAILED`/`FEED_FETCH_FAILED`/`FEED_HTTP_ERROR`/`FEED_REDIRECT_INVALID`/`FEED_REDIRECT_LIMIT`（5xx/429 的可重试标记为 true）、504 `FEED_TIMEOUT`（retryable=true）；错误响应遵循统一包络且不返回远端响应体或解析堆栈。
- `GET /api/v1/subscriptions`：返回 200 `{ "items": [ { "id", "feedSourceId", "feedUrl", "siteUrl", "title", "description", "enabled", "displayName", "groupId", "feedStatus", "pollStatus", "lastPolledAt", "nextPollAt", "failureCount", "lastErrorCode", "createdAt", "updatedAt" } ] }`，仅当前用户订阅（含禁用），按创建时间倒序；源信息由 catalog application 批量查询，避免 N+1。
- `POST /api/v1/subscriptions`：请求体 `{ "feedSourceId": "uuid", "displayName": "可选，最长 200" }`；返回 201（新建）或 200（已存在）`{ "subscription": { ... }, "created": true | false }`。只允许订阅 `ACTIVE` 源；不存在或非 `ACTIVE` 源按错误返回 404 `FEED_SOURCE_NOT_FOUND` / 409 `FEED_SOURCE_UNAVAILABLE`。同一 `(user_id, feed_source_id)` 重复请求幂等返回已有订阅（并发唯一键冲突时回读已有记录；极端竞争仍可能 409 `ALREADY_SUBSCRIBED`）。
- `PATCH /api/v1/subscriptions/{id}`：请求体 `{ "enabled": true|false, "displayName": "..." }`，至少提供一个字段，否则 400 `NO_CHANGES`；空字符串/纯空白 `displayName` 视为清除为 `null`，去首尾空白后超过 200 字符返回 400 `INVALID_DISPLAY_NAME`/验证错误。成功返回 200 `{ "subscription": { ... } }`；不存在或属于其他用户统一 404 `SUBSCRIPTION_NOT_FOUND`。
- `DELETE /api/v1/subscriptions/{id}`：仅删除当前用户的订阅并返回 204；不存在或属于其他用户返回 404 `SUBSCRIPTION_NOT_FOUND`；不删除共享 `FeedSource`。
- `POST /api/v1/subscriptions/bulk`：请求体 `{ "operations": [ { "type": "SUBSCRIBE" | "UNSUBSCRIBE" | "UPDATE", "feedSourceId"?, "subscriptionId"?, "enabled"?, "displayName"? } ] }`。空数组由验证层返回 400 `VALIDATION_ERROR`；超过 `CATALOG_BULK_MAX`（默认 50）返回 400 `BULK_LIMIT_EXCEEDED`。每项在独立事务中执行并返回 200 `{ "results": [ { "index": 0, "status": "OK" | "ERROR", "subscriptionId", "created", "errorCode", "message", "retryable" } ] }`，顺序与输入一致，允许部分成功；单项错误包括 `INVALID_OPERATION`、`SUBSCRIPTION_NOT_FOUND`、`FEED_SOURCE_NOT_FOUND`、`FEED_SOURCE_UNAVAILABLE` 等，未知用户资源只产生该项 `SUBSCRIPTION_NOT_FOUND`，不影响其他项。
- `GET /api/v1/subscriptions/{id}/status`：返回 200 `{ "subscription": { ... }, "entryCount": 0 }`；`entryCount` 为共享源在 `app.feed_entry` 的条目总数，`pollStatus` 等来自 `feed_source`；不存在或属于其他用户返回 404 `SUBSCRIPTION_NOT_FOUND`。
- 阶段 3 已实现 `POST /api/v1/subscriptions/{id}/refresh`：需要有效会话与 `X-CSRF-Token`，按当前用户校验订阅归属（不存在或他人订阅 404 `SUBSCRIPTION_NOT_FOUND`），随即对共享源执行一次同步、受限的手动轮询（忽略 `next_poll_at`，仍受 `ACTIVE` 状态与轮询租约约束）。成功返回 200 `{ "poll": { "pollRunId", "feedSourceId", "status", "httpStatus", "entriesSeen", "entriesInserted", "errorCode", "polledAt", "etag", "lastModified" } }`，其中 `status` 为 `SUCCESS`/`NOT_MODIFIED`/`FAILED`；远端抓取/解析失败记录 `poll_run` 与 `feed_source` 状态后在 `poll` 中返回 `FAILED` 与错误码（HTTP 仍为 200，因为刷新请求本身已受理并完成诊断）。源正在被其他 worker/请求轮询时返回 409 `FEED_POLL_IN_PROGRESS`（`retryable=true`）；源不存在或非 `ACTIVE`/`INVALID`/`DISABLED` 时返回 409 `FEED_SOURCE_UNAVAILABLE`（`retryable=false`）。基线“请求后台轮询并返回 poll_run_id”的实现差异：当前采用同步受限刷新，响应包含 `pollRunId` 与结果摘要；异步排队/202 语义待后续确认，不静默改变契约。
- 阶段 3 暂不实现分组 CRUD、类别筛选、目录种子数据或条目查询 API；前端页面与 E2E 尚未接入本阶段 API。

## 4. 条目、搜索与收藏

| 方法 | 路径 | 用途 |
|---|---|---|
| GET | /entries | 分页列出当前用户订阅可见条目；支持 feed、日期、favorite、query 过滤 |
| GET | /entries/{id} | 条目元数据与正文状态；授权需验证当前订阅或收藏关系 |
| POST | /entries/{id}/content/retry | 请求重试正文抓取，返回内容状态 |
| PUT | /entries/{id}/favorite | 幂等收藏 |
| DELETE | /entries/{id}/favorite | 幂等取消收藏 |
| GET | /favorites | 当前用户收藏列表 |

搜索不透露其他用户的条目关系；无正文条目仍可按元数据搜索。查询语法仅开放明确列出的参数，不拼接 SQL。

阶段 4.1 已实现（后端，均需有效会话；`POST` 需 `X-CSRF-Token`；当前未修改前端）：

- `GET /api/v1/entries/{id}`：返回 200 `{ "entry": { "id", "feedSourceId", "sourceTitle", "sourceSiteUrl", "title", "author", "summary", "canonicalUrl", "publishedAt", "firstSeenAt", "lastSeenAt", "favorite", "content": { "status", "sanitizedHtml", "plainText", "extractorName", "processorVersion", "fetchedAt", "attemptCount", "nextAttemptAt", "lastErrorCode", "retryable" } } }`。授权要求当前用户存在该条目所属源的订阅关系或已收藏该条目（当前包含已禁用的订阅关系，属本项目候选语义，是否排除禁用订阅待确认）；不存在或无权查看统一返回 404 `ENTRY_NOT_FOUND`，不泄露条目是否存在。仅 `content.status=READY` 时返回 `sanitizedHtml`/`plainText`，其他状态这两个字段为 `null`（JSON 中仍存在），仍返回 feed 元数据与摘要；尚无正文记录时按 `PENDING`、`attemptCount=0` 返回。`retryable` 在 `FETCHING` 时为 false，其他状态为 true。
- `POST /api/v1/entries/{id}/content/retry`：按同一可见性校验后把条目的正文状态重置为 `PENDING`（清空旧净化正文、提取器信息、错误码与尝试次数并清除 `feed_entry.content_hash`），返回 200 `{ "content": { ... } }` 重置后的状态；不存在或无权返回 404 `ENTRY_NOT_FOUND`。当前重试由后续自动正文抓取任务执行（`content.fetch.enabled=true` 时），不是同步抓取；进行中的旧抓取任务因租约已清空不能回写覆盖结果。
阶段 4.2 已实现（后端，均需有效会话；`PUT`/`DELETE` 需 `X-CSRF-Token`；当前未修改前端）：

- `GET /api/v1/entries`：可选查询参数 `query`（最长 200 字符，去首尾空白后对标题、作者、摘要与 `READY` 正文纯文本做参数化 `ILIKE` 子串搜索，转义 `%`/`_`/`\`，不搜索原始 HTML）、`feedSourceId`（UUID）、`from`/`to`（ISO-8601 带偏移时间戳，`from` 含、`to` 不含，作用于 `COALESCE(published_at, first_seen_at)`）、`favorite`（`true`/`false`）、`limit`（默认 `LIBRARY_PAGE_SIZE_DEFAULT=20`，范围 1–`LIBRARY_PAGE_SIZE_MAX=100`）、`cursor`（opaque 游标）。仅返回当前用户存在订阅关系（当前包含已禁用的订阅，候选语义待确认）的来源条目，按 `COALESCE(published_at, first_seen_at) DESC, id DESC` 稳定排序；收藏列表或已收藏关系不会使条目进入本列表（`GET /favorites` 负责收藏列表）。成功返回 200 `{ "items": [ { "id", "feedSourceId", "sourceTitle", "sourceSiteUrl", "title", "author", "summary", "canonicalUrl", "publishedAt", "firstSeenAt", "lastSeenAt", "favorite" } ], "nextCursor": "..." | null }`；不存在正文记录的条目仍按元数据返回和命中。错误码：未认证 401 `UNAUTHENTICATED`；`limit` 非法 400 `INVALID_PAGE_SIZE`；`query` 超长 400 `INVALID_QUERY`；时间格式非法或 `from >= to` 400 `INVALID_TIME_RANGE`；游标非法 400 `INVALID_CURSOR`；`feedSourceId`/`favorite`/`limit` 类型错误 400 `INVALID_REQUEST`。
- `PUT /api/v1/entries/{id}/favorite`：要求条目对当前用户可见（当前订阅关系或已有收藏），不存在或不可见统一返回 404 `ENTRY_NOT_FOUND`；幂等写入收藏关系，成功返回 200 `{ "entryId": "uuid", "favorite": true }`；缺少/错误 `X-CSRF-Token` 返回 403 `CSRF_FAILED`。
- `DELETE /api/v1/entries/{id}/favorite`：按同一可见性校验后幂等删除当前用户收藏关系，成功返回 204；条目不存在或不可见返回 404 `ENTRY_NOT_FOUND`；缺少/错误 `X-CSRF-Token` 返回 403 `CSRF_FAILED`。只删除当前用户自己的收藏关系，不影响其他用户或共享条目。
- `GET /api/v1/favorites`：可选 `limit`、`cursor`（校验与错误码同上）；仅返回当前用户自己的收藏条目，按 `favorite.created_at DESC, feed_entry_id DESC` 稳定排序，返回 200 `{ "items": [ 同 GET /entries 条目结构且 favorite=true ], "nextCursor": "..." | null }`。取消订阅不会删除已有收藏；收藏条目仍保留在此列表并可通过 `GET /entries/{id}` 访问，但在 `GET /entries` 中不再出现。

## 5. 规则

| 方法 | 路径 | 用途 |
|---|---|---|
| GET | /filter-rules | 列出当前用户规则 |
| POST | /filter-rules | 创建规则，服务端验证 field/operator/value |
| PATCH | /filter-rules/{id} | 修改规则 |
| DELETE | /filter-rules/{id} | 删除规则 |
| POST | /filter-rules/preview | 对一组近期条目预览匹配结果，不持久化 |

API 必须把规则应用范围、比较语义、错误正则策略明确化；首版如未支持 REGEX，必须拒绝，不可静默解释成普通文本。

阶段 4.3 已实现（后端，均需有效会话；`POST`/`PATCH`/`DELETE` 需 `X-CSRF-Token`；当前未修改前端）：

- 规则对象字段：`{ "id", "subscriptionId" | null, "name", "field", "operator", "value", "enabled", "position", "createdAt", "updatedAt" }`。`field` 枚举 `TITLE`/`AUTHOR`/`SUMMARY`/`BODY`；`operator` 首版仅开放 `CONTAINS`/`NOT_CONTAINS`/`EQUALS`，`REGEX` 明确返回 400 `UNSUPPORTED_FILTER_OPERATOR`，不静默降级。字段与操作符输入允许大小写差异，响应与存储统一为大写枚举名。文本比较使用 `Locale.ROOT` 小写后的大小写不敏感子串/整体匹配，空或 null 字段按空字符串处理，`BODY` 仅使用 `article_state=READY` 的正文纯文本、不回退到摘要或原始 HTML。启用规则按 `position ASC, created_at ASC, id ASC` 顺序独立匹配，任意一条命中即视为排除（规则间为 OR，不支持表达式分组）。
- `GET /api/v1/filter-rules`：返回 200 `{ "items": [ 规则对象 ] }`，仅当前用户规则（含禁用），按 `position ASC, created_at ASC, id ASC` 排序。
- `POST /api/v1/filter-rules`：请求体 `{ "subscriptionId": "uuid" | null?, "name", "field", "operator", "value", "enabled"?: true }`。`name` 去首尾空白后 1–200 字符；`value` 去首尾空白后 1–`LIBRARY_FILTER_VALUE_MAX`（默认 500）字符；`subscriptionId` 非空时必须属于当前用户（不存在/他人订阅 404 `SUBSCRIPTION_NOT_FOUND`，包含禁用订阅）；`enabled` 缺省 `true`；`position` 由服务端追加到当前用户末尾。成功返回 201 `{ "rule": 规则对象 }`。
- `PATCH /api/v1/filter-rules/{id}`：请求体为上述可变字段的任意子集（至少一个字段，否则 400 `NO_CHANGES`）；未提供的字段保持不变，显式 `"subscriptionId": null` 清除订阅作用域；`position` 必须 ≥ 0；成功返回 200 `{ "rule": 规则对象 }`；不存在或属于他人统一 404 `FILTER_RULE_NOT_FOUND`。
- `DELETE /api/v1/filter-rules/{id}`：删除当前用户规则并返回 204；不存在或属于他人返回 404 `FILTER_RULE_NOT_FOUND`。删除订阅时由服务端业务逻辑在同一事务内删除当前用户限定到该订阅的规则再删除订阅，用户级规则保留；不依赖数据库级联删除。
- `POST /api/v1/filter-rules/preview`：可选请求体 `{ "limit": 20 }`（默认 `LIBRARY_PAGE_SIZE_DEFAULT=20`，范围 1–`LIBRARY_PAGE_SIZE_MAX=100`，非法返回 400 `INVALID_PAGE_SIZE`）。只读评估当前用户已保存的启用规则，对当前用户订阅关系可见的近期条目按 `COALESCE(published_at, first_seen_at) DESC, id DESC` 取最多 `limit` 条；订阅级规则仅适用于对应来源，禁用规则不参与。返回 200 `{ "enabledRuleCount": 0, "items": [ { "entry": { ...同 GET /entries 条目结构... }, "excluded": true | false, "matchedRuleIds": [ "uuid" ] } ], "summary": { "evaluated": 0, "excluded": 0, "included": 0 } }`；`matchedRuleIds` 按规则顺序排列。预览不持久化规则变更、不修改条目或正文状态；当前不接受未保存的临时规则草稿。
- 错误码：未认证 401 `UNAUTHENTICATED`；CSRF 缺失/错误 403 `CSRF_FAILED`；400 `INVALID_FILTER_RULE_NAME`/`INVALID_FILTER_FIELD`/`INVALID_FILTER_OPERATOR`/`UNSUPPORTED_FILTER_OPERATOR`/`INVALID_FILTER_VALUE`/`INVALID_FILTER_POSITION`/`NO_CHANGES`/`INVALID_PAGE_SIZE`；404 `FILTER_RULE_NOT_FOUND`/`SUBSCRIPTION_NOT_FOUND`；字段类型或 JSON 格式错误 400 `INVALID_REQUEST`。原版规则字段、组合与优先级语义 V-04 保持 TBD。

## 6. 投递

| 方法 | 路径 | 用途 |
|---|---|---|
| GET | /delivery-plan | 当前用户安全配置，不返回 SMTP secret |
| PUT | /delivery-plan | 保存 Kindle 地址、时区、时间、过滤/计划参数 |
| POST | /delivery/preview | 返回候选条目数、清单、估算体积；不发送邮件 |
| POST | /delivery/batches | 手动创建/构建批次，Idempotency-Key 映射到 trigger_request_id |
| GET | /delivery/batches | 列出当前用户批次 |
| GET | /delivery/batches/{id} | 状态、窗口、项目、尝试记录（脱敏） |
| GET | /delivery/batches/{id}/download | 下载已构建 EPUB；需会话授权、不缓存、文件名安全化 |
| POST | /delivery/batches/{id}/send | 显式发送 READY 批次；已 SENT/FAILED/UNCERTAIN 批次需 `confirmResend=true` 创建新审计批次 |
| POST | /delivery/batches/{id}/cancel | 取消未发送/可取消批次 |

自动调度不通过公开 API 暴露任意 cron。SMTP 配置是实例级部署设置，通过运维环境配置，不从普通用户 API 接收密码。

阶段 5.1 已实现（后端，均需有效会话；`PUT`/`POST` 需 `X-CSRF-Token`；当前未修改前端）：

- `GET /api/v1/delivery-plan`：读取当前用户投递计划，成功返回 200 `{ "plan": { "id", "enabled", "kindleEmailMasked", "timezone", "localTime", "scheduleConfig": { "windowPolicy": "DAILY_V1" }, "ruleVersion", "planVersion", "updatedAt" } }`；尚未配置返回 404 `DELIVERY_PLAN_NOT_FOUND`。响应不包含完整 Kindle 邮箱或任何 SMTP 配置。
- `PUT /api/v1/delivery-plan`：请求体 `{ "enabled"?: false, "kindleEmail", "timezone", "localTime", "scheduleConfig"?: { "windowPolicy": "DAILY_V1" } }`。`kindleEmail` 去首尾空白、域名转小写后校验（本地部分允许 ASCII atom 常用字符与点，域名至少一个点且标签合法，总长 ≤ 320），失败返回 400 `INVALID_KINDLE_EMAIL` 且错误不包含原值；`timezone` 只接受 `ZoneId.getAvailableZoneIds()` 中的 IANA 时区 ID（拒绝 `+08:00` 等固定偏移），失败 400 `INVALID_TIMEZONE`；`localTime` 接受 ISO 本地时间并要求整秒（如 `08:30` 或 `08:30:00`，拒绝小数秒），失败 400 `INVALID_LOCAL_TIME`，响应统一格式化为 `HH:mm:ss`；`scheduleConfig` 缺省/`null`/空对象或 `windowPolicy` 大小写不敏感等于 `DAILY_V1` 时保存为该策略，其他字段、非对象或未知策略（含任意 cron 字段）返回 400 `INVALID_SCHEDULE_CONFIG`；`enabled` 缺省或 `null` 按 `false`。成功返回 200 `{ "plan": { ... } }`，仅包含脱敏 `kindleEmailMasked`（本地部分首个字符 + `***@domain`，单字符本地部分为 `***@domain`）。首次保存 `planVersion=1`，之后每次保存保持同一 `id` 并递增 `planVersion`；`ruleVersion` 由服务端按窗口策略写入（`DAILY_V1` 为 1）。字段类型错误或畸形 JSON 返回 400 `INVALID_REQUEST`。
- `POST /api/v1/delivery/preview`：可选请求体 `{ "at": "带偏移的 ISO-8601 时间戳" }`；请求体缺省或 `at` 缺省时使用服务端当前时刻，空白、无偏移或非法时间返回 400 `INVALID_PREVIEW_TIME`。尚未配置投递计划返回 404 `DELIVERY_PLAN_NOT_FOUND`。按计划 `DAILY_V1` 计算 `[windowStart, windowEnd)`（窗口规则见 docs/10），只扫描当前用户 `enabled=true` 订阅关系覆盖、且 `COALESCE(published_at, first_seen_at)` 落在窗口内的条目，按该时间键倒序取最多 `delivery.max-candidates`（查询多取 1 条判断 `scanTruncated`）；复用当前用户已保存的启用过滤规则（用户级与订阅作用域，规则间 OR）排除，再按顺序取前 `delivery.max-items` 条。每条内容来源：`article_content.status=READY` 且净化 HTML 非空白时为 `FULL_TEXT`（返回净化 HTML 的字符数与 UTF-8 字节估算），否则为 `SUMMARY`（使用安全摘要，不读取原始抓取 HTML 或不可用正文）。返回 200 未包装对象 `{ "planVersion", "ruleVersion", "windowPolicy", "timezone", "windowStart", "windowEnd", "enabledRuleCount", "maxItems", "maxEpubBytes", "items": [ { "entry": { ...同 GET /entries 条目结构，favorite 按当前用户计算... }, "contentSource": "FULL_TEXT" | "SUMMARY", "contentChars", "estimatedBytes" } ], "summary": { "windowEntries", "excludedByRules", "included", "truncated", "scanTruncated", "estimatedEpubBytes", "exceedsMaxEpubBytes" } }`。`windowEntries` 为本次实际扫描的窗口条目数，`included` 为最终预览条数；估算为每篇固定开销 + 标题/作者/来源/URL/内容 UTF-8 字节，空列表为 0，否则含容器固定开销；仅为估算，不是生成后的 EPUB 实际大小。预览只读：不创建或修改计划、批次、规则、条目和正文，不调用邮件发送；`delivery.max-candidates`/`max-items`/`max-epub-bytes` 由 `DELIVERY_MAX_CANDIDATES`/`DELIVERY_MAX_ITEMS`/`DELIVERY_MAX_EPUB_BYTES` 配置并启动校验。
- 错误码汇总（阶段 5.1）：未认证 401 `UNAUTHENTICATED`；CSRF 缺失/错误 403 `CSRF_FAILED`；400 `INVALID_KINDLE_EMAIL`/`INVALID_TIMEZONE`/`INVALID_LOCAL_TIME`/`INVALID_SCHEDULE_CONFIG`/`INVALID_PREVIEW_TIME`/`INVALID_REQUEST`；404 `DELIVERY_PLAN_NOT_FOUND`。原版窗口规则与每批容量 V-06/V-08 仍为 TBD。

阶段 5.2 已实现（后端，批次登记/不可变快照/列表/详情/取消；均需有效会话，POST 端点需 `X-CSRF-Token`；未修改前端，不发送邮件）：

- `POST /api/v1/delivery/batches`：手动创建批次。必须携带 `Idempotency-Key` 请求头，值为 UUID（缺失、空白或非法返回 400 `INVALID_IDEMPOTENCY_KEY`），映射到 `trigger_request_id`；可选请求体 `{ "at": "带偏移的 ISO-8601 时间戳" }`，空体或 `at` 缺省使用服务端当前时刻，空白、无偏移或非法时间返回 400 `INVALID_BATCH_TIME`。当前用户尚未配置投递计划返回 404 `DELIVERY_PLAN_NOT_FOUND`。候选计算与阶段 5.1 预览一致（窗口规则、启用订阅、`COALESCE(published_at, first_seen_at)`、启用规则、`max-candidates`/`max-items` 与排序）；窗口内无合格条目返回 409 `DELIVERY_BATCH_EMPTY` 且不落库。成功在同一事务写入 `delivery_batch`（`trigger_type=MANUAL`、`status=PLANNED`、保存窗口/时区/`plan_version`）与不可变 `delivery_batch_item` 快照（`ordinal` 从 0 递增；`title/author/sourceTitle/url/publishedAt` 快照；`sanitized_content_snapshot` 与 `content_source` 按 `READY` 净化 HTML 非空白为 `FULL_TEXT` 否则安全摘要 `SUMMARY`）。首次请求返回 201 `{ "batch": 批次摘要, "items": [ 条目快照视图 ], "attempts": [] }`；相同用户以相同 `Idempotency-Key` 重放返回 200 同一批次与原快照，即使期间计划版本、时间或源条目/正文发生变化也不重算旧批次；不同用户可使用相同幂等键互不影响。条目视图字段为 `feedEntryId/ordinal/title/author/sourceTitle/url/publishedAt/contentSource/contentChars`（`contentChars` 为快照内容 Unicode 码点数，不返回完整正文）；批次摘要字段为 `id/triggerType/status/windowStart/windowEnd/timezone/planVersion/createdAt/buildStartedAt/readyAt/sentAt/itemCount/epubFilename/epubSha256/epubSizeBytes/epubGeneratorVersion/epubTemplateVersion/lastErrorCode/resentFromBatchId`（阶段 5.3 新增三个 EPUB 元数据字段，未构建时为 `null`），不暴露租约持有者、`artifact_location`、邮箱或 SMTP 配置。阶段 5.2 生产路径只创建 `PLANNED`，不生成 EPUB 或 `READY`；阶段 5.3 内部构建服务可将批次转为 `READY` 并记录母版元数据（见下）。自动批次由应用服务按相同唯一键语义创建，不通过公开 API 暴露。
- `GET /api/v1/delivery/batches`：按 `(created_at DESC, id DESC)` 倒序列出当前用户批次。可选 `limit`（默认 `delivery.batch-page-size-default=20`，范围 1–`delivery.batch-page-size-max=100`，非法返回 400 `INVALID_PAGE_SIZE`）与 opaque `cursor`（非法/超长返回 400 `INVALID_CURSOR`）。返回 200 `{ "items": [ 批次摘要 ], "nextCursor": "..." | null }`；批次摘要含 `itemCount`，不含 `items` 明细和 `attempts`。
- `GET /api/v1/delivery/batches/{id}`：读取当前用户批次详情，返回 200 `{ "batch": 批次摘要, "items": [ 按 ordinal 升序的条目快照视图 ], "attempts": [ 按 attemptNo 升序的投递尝试视图 ] }`。阶段 6 开始写入投递尝试，未发送批次或构建失败无 attempt 时该列表为空；尝试视图仅含 `id/attemptNo/status/startedAt/finishedAt/smtpMessageId/errorCode/sanitizedDetail`，不返回 `recipient_hash` 或完整收件地址。批次不存在或属于其他用户统一返回 404 `DELIVERY_BATCH_NOT_FOUND`。
- `POST /api/v1/delivery/batches/{id}/cancel`：取消当前用户批次。请求体为空；`PLANNED`/`BUILDING`/`READY`/`PARTIAL`/`FAILED` 转为 `CANCELLED` 并清除 `lease_owner`/`lease_until`，返回 200 批次详情；批次已处于 `CANCELLED` 时幂等返回 200 同一详情；`SENDING`/`SENT`/`UNCERTAIN` 返回 409 `DELIVERY_BATCH_NOT_CANCELLABLE` 且状态不变；不存在或属于其他用户返回 404 `DELIVERY_BATCH_NOT_FOUND`。取消不代表撤回已发邮件。
- 错误码汇总（阶段 5.2 增量）：400 `INVALID_IDEMPOTENCY_KEY`/`INVALID_BATCH_TIME`/`INVALID_PAGE_SIZE`/`INVALID_CURSOR`/`INVALID_REQUEST`；401 `UNAUTHENTICATED`；403 `CSRF_FAILED`；404 `DELIVERY_PLAN_NOT_FOUND`/`DELIVERY_BATCH_NOT_FOUND`；409 `DELIVERY_BATCH_EMPTY`/`DELIVERY_BATCH_NOT_CANCELLABLE`。`GET /delivery/batches/{id}/download` 由阶段 5.3 实现，`POST /delivery/batches/{id}/send` 与 SMTP 尝试由阶段 6 实现；Quartz 自动调度仍留待阶段 7。原版 V-06/V-08/V-10 仍为 TBD。

阶段 5.3 已实现（后端，EPUB 3 生成与受保护下载；需有效会话；不发送邮件；未修改前端）：

- **持久记录扩展（迁移 `V5__delivery_batch_epub_metadata.sql`）**：`delivery_batch` 新增可空 `epub_size_bytes`、`epub_generator_version`、`epub_template_version` 列及中文注释和 `epub_size_bytes > 0` CHECK；批次摘要对象（列表、创建、详情、取消响应中的 `batch`）在 `epubSha256` 后新增 `epubSizeBytes`、`epubGeneratorVersion`、`epubTemplateVersion`（未构建时为 `null`），仍不返回 `artifact_location`、租约持有者或完整邮箱。
- **构建编排与状态**：`DeliveryBatchBuildService.buildNext(owner, now)` 仅供内部任务/测试调用（尚无公开 HTTP 构建端点，Quartz 自动触发留待阶段 7）。它按 `FOR UPDATE SKIP LOCKED` 领取最早的 `PLANNED` 或租约过期 `BUILDING` 批次并写租约；读取不可变 `delivery_batch_item` 快照生成 EPUB 3，经生成器结构校验后重续租约、写入受控 artifact 目录并调用条件 `markReady` 记录文件名/SHA-256/大小/生成器版本/模板版本/相对存储位置；生成或校验失败（`EPUB_EMPTY_BATCH`/`EPUB_LIMIT_EXCEEDED`/`EPUB_TOO_LARGE`/`EPUB_GENERATION_FAILED`）或存储失败（`EPUB_STORAGE_FAILED`）时，仅租约持有者以条件 `markFailed` 记录稳定 `lastErrorCode`，不伪造 `READY`。若完成前租约丢失或批次被取消，不覆盖既有状态并清理本次临时/已写 artifact。重跑同一快照生成的 ZIP（含条目时间与 `dcterms:modified`）稳定，哈希可重现。
- **EPUB 3 内容**：ZIP 第一项为 STORED 的 `mimetype`（内容固定 `application/epub+zip`），随后为 `META-INF/container.xml`、`EPUB/package.opf`（EPUB 3.0，唯一 `urn:uuid:{batchId}` identifier、`dcterms:modified`、`nav`、`cover-image`、语言 `und`、publisher `Open Kindle RSS personal edition`）、`EPUB/nav.xhtml`（含封面与按快照 `ordinal` 排序的文章标题）、`EPUB/styles/book.css`、`EPUB/images/cover.svg`（纯净 SVG，无脚本/外链）、`EPUB/text/cover.xhtml`、`EPUB/text/chapter-*.xhtml`。`FULL_TEXT` 将快照净化 HTML 再按 allowlist 输出为 XHTML：仅保留语义元素与安全 `href`（http/https，带 `rel="nofollow noopener noreferrer"`），移除脚本/事件属性/内联样式/嵌入内容/远程资源，`<img>` 不内嵌远程图片而替换为含 `alt` 的可读占位文本；`SUMMARY` 以纯文本段落输出并标明“摘要（正文未取得）”。每篇包含标题（空标题回退“无标题”）、来源、作者（若有）、发布时间（若有）、原文链接（仅安全 http/https）及返回目录链接。单章 XHTML 超过 `epub.max-chapter-chars` 时按块拆分，ZIP 条目数超过 `epub.max-zip-entries` 或产物超过 `delivery.max-epub-bytes` 时明确失败，不静默截断为可发送空书。
- **受保护下载** `GET /api/v1/delivery/batches/{id}/download`：要求有效会话（GET 无需 CSRF），按当前用户 ID 查询批次；不存在或属于他人返回 404 `DELIVERY_BATCH_NOT_FOUND`。仅当批次已记录完整 EPUB 元数据且状态不属于 `PLANNED`/`BUILDING` 时下载，否则返回 409 `DELIVERY_EPUB_NOT_READY`；当已登记的 artifact 缺失、不可读、大小不符或 SHA-256 与数据库不一致时返回 410 `DELIVERY_EPUB_UNAVAILABLE`。响应 `200`，`Content-Type: application/epub+zip`、`Content-Length`、`Cache-Control: private, no-store`、`Content-Disposition: attachment; filename="<ASCII安全文件名>"; filename*=UTF-8''<百分号编码文件名>`；响应体为持久化 EPUB 字节，不包含内部 `artifact_location`。下载不调用 `MailSender`。
- **错误码汇总（阶段 5.3 增量）**：401 `UNAUTHENTICATED`；404 `DELIVERY_BATCH_NOT_FOUND`；409 `DELIVERY_EPUB_NOT_READY`；410 `DELIVERY_EPUB_UNAVAILABLE`。`POST /delivery/batches/{id}/send` 与 SMTP 尝试由阶段 6 实现；Quartz 自动调度仍留待阶段 7；原版 V-06/V-08/V-10 仍为 TBD。

阶段 6 已实现（后端，手动 SMTP 发送、`delivery_attempt` 状态与显式重发审计；均需有效会话，写端点需 `X-CSRF-Token`；未修改前端；不自动重试或自动调度）：

- `POST /api/v1/delivery/batches/{id}/send`：显式发送当前用户批次。请求体可省略；可选 JSON `{ "confirmResend": boolean }`（空对象或 `confirmResend=null/false` 等价于未确认；畸形 JSON 或字段类型错误返回 400 `INVALID_REQUEST`）。批次不存在或属于他人统一 404 `DELIVERY_BATCH_NOT_FOUND`；当前用户尚未配置投递计划返回 404 `DELIVERY_PLAN_NOT_FOUND`。
  - **直接发送**：仅 `READY` 批次在原批次上发送。事务内行锁批次、登记新的 `delivery_attempt`（`attempt_no` 递增，`CREATED→SENDING`，写入 `recipient_hash`）、批次条件转 `SENDING` 并写入发送租约（复用 `lease_owner`/`lease_until`，时长取 `delivery.send-lease-duration`，默认 2m、10s–1h）。事务外复核 artifact：要求 `epubFilename`/`epubSha256`（32 字节）/`epubSizeBytes`/`artifactLocation` 完整，读取受控 artifact 且文件大小等于记录、SHA-256 与记录一致，否则尝试记 `REJECTED`、批次记 `FAILED`（`DELIVERY_EPUB_UNAVAILABLE`），不调用 `MailSender`。附件元数据非法同样记 `DELIVERY_EPUB_UNAVAILABLE`。
  - **邮件内容**：主题 `"Open Kindle RSS delivery <YYYY-MM-DD> (<n> item|items)"`，日期取批次 `windowEnd` 在批次时区的本地日历日；正文仅含投递日期、批次 ID、条目数、时区与帮助提示，不包含文章标题、摘要或正文；附件文件名来自批次安全 EPUB 文件名、MIME 类型 `application/epub+zip`、字节为校验后的 EPUB。发件地址取实例配置 `app.mail-from-address`，收件地址取用户计划中的规范化 Kindle 邮箱。
  - **结果映射与响应 200**：发送成功/SMTP 返回成功时尝试为 `ACCEPTED`、批次为 `SENT`、写 `sent_at` 并清空批次错误码/租约（若 SMTP 返回 Message-ID 则写入 `smtp_message_id`）；响应为 200 批次详情（结构同 `GET /delivery/batches/{id}`，含批次状态、`lastErrorCode`、按 `attemptNo` 升序的尝试记录，不返回 `recipient_hash`、完整邮箱、正文快照或附件/存储路径）。SMTP 明确拒绝/认证失败/未配置/邮件准备失败映射为尝试 `REJECTED`、批次 `FAILED` 与 `MAIL_SEND_REJECTED`/`MAIL_NOT_CONFIGURED`/`MAIL_SEND_FAILED`；超时/断连/未知运行时异常/未归类投递异常映射为尝试 `UNKNOWN`、批次 `UNCERTAIN` 与 `MAIL_SEND_UNCERTAIN`/`SMTP_RESULT_UNKNOWN`。对已执行发送但明确失败或结果不确定的调用仍返回 200 批次详情以显式呈现状态与错误码，不伪装 `SENT`。
  - **前置冲突**：非 `READY`（如 `PLANNED`/`BUILDING`/`CANCELLED`/`PARTIAL`）在未确认重发路径返回 409 `DELIVERY_BATCH_NOT_SENDABLE`；处于 `SENDING` 且发送租约仍有效返回 409 `DELIVERY_BATCH_SEND_IN_PROGRESS`（`retryable=true`）；处于 `SENDING` 且租约已过期或缺失时，事务内核对将当前 `SENDING` 尝试转 `UNKNOWN`（`SMTP_RESULT_UNKNOWN`）、批次转 `UNCERTAIN` 并清租约，随后返回 409 `DELIVERY_BATCH_SEND_UNCERTAIN`，不自动重发。
  - **显式重发**：对 `SENT`/`FAILED`/`UNCERTAIN` 批次，未确认时返回 409 `DELIVERY_BATCH_RESEND_CONFIRMATION_REQUIRED`；`confirmResend=true` 时先确认计划仍存在（否则 404 `DELIVERY_PLAN_NOT_FOUND` 且不建批次），克隆原不可变 `delivery_batch_item` 快照创建新的 `MANUAL`/`PLANNED` 批次（新 ID、新 `trigger_request_id`、`resent_from_batch_id` 指向原批次，保留原窗口/时区/计划版本，不重算候选），同步构建并尝试发送；新批次发送成功或发送后明确失败/不确定时返回 201 新批次详情（新批次 `SENT`/`FAILED`/`UNCERTAIN` 与 `resentFromBatchId`），构建失败时返回 201 且新批次为 `FAILED`（无 attempt）；原批次状态与尝试记录不变。确认重发不要求 `Idempotency-Key`，每次确认调用均创建并保留新的审计批次。
  - **错误码汇总（阶段 6 增量）**：400 `INVALID_REQUEST`；401 `UNAUTHENTICATED`；403 `CSRF_FAILED`；404 `DELIVERY_BATCH_NOT_FOUND`/`DELIVERY_PLAN_NOT_FOUND`；409 `DELIVERY_BATCH_NOT_SENDABLE`/`DELIVERY_BATCH_SEND_IN_PROGRESS`/`DELIVERY_BATCH_SEND_UNCERTAIN`/`DELIVERY_BATCH_RESEND_CONFIRMATION_REQUIRED`。SMTP/artifact 失败通过 200（或显式重发 201）批次详情中的 `attempts[].status/errorCode` 与 `batch.status/lastErrorCode` 表达；错误消息、日志与响应不包含完整收件邮箱、`recipient_hash`、邮件正文、附件字节、artifact 路径或 SMTP secret。尚无自动重试、Quartz 自动发送，原版 V-10 重发语义仍为 TBD。

## 7. 运维与健康

`GET /actuator/health/liveness` 仅检查进程存活；`GET /actuator/health/readiness` 检查 DB 和关键依赖。管理细节端点应只绑定内部网络或关闭。应用版本、迁移版本和不敏感配置状态可以受保护的页面展示。

阶段 7.2–7.7 已实现（后端，运维与恢复 API；全部要求有效会话，`POST` 端点需要 `X-CSRF-Token`；当前未修改前端；响应不包含收件邮箱、正文、令牌、artifact/临时目录路径、临时文件名、Feed URL 或 SMTP 配置值）：

- `GET /api/v1/operations/status`：只读运维状态与指标摘要（阶段 7.4，无 CSRF 要求、不修改任何业务状态）。返回 200 `OperationsStatus`：`observedAt`（UTC）；`scheduler`（`running`、`registeredJobCount`、`registeredTriggerCount`、`earliestNextFireAt`；仅当 Quartz 已启动、未关闭且不处于待机模式时 `running=true`，查询失败或不可用时降级为 `false` 与零计数）；`automation`（`pollingEnabled`、`contentFetchEnabled`、`deliveryAutomationEnabled`、`deliveryAutoSendEnabled`、`recoveryEnabled`、`cleanupEnabled` 配置开关）；`feeds`（`totalSources`、`activeSources`、`disabledSources`、`invalidSources`、`idleSources`、`pollingSources`、`retryWaitSources`、`sourcesWithFailures`、`stalePollingLeases`，仅计数）；`content`（`totalContents`、`pending`、`fetching`、`ready`、`unavailable`、`retryWait`、`staleFetchingLeases`，仅计数）；`deliverySafety`（同 `GET /delivery-safety` 的门控状态与当前会话用户的 `batchCounts`）；`mail`（`smtpHostConfigured`、`fromAddressConfigured`、`configured` 布尔值，不返回值、不发起 SMTP 连接，默认占位发件地址 `no-reply@example.invalid` 不视为已配置）；`storage`（`artifactVolume`/`temporaryVolume` 各含 `available`、`usableBytes`、`totalBytes`，只读探测 `delivery.artifact-directory` 与系统临时目录所在卷，不创建目录、不返回路径，读取失败为 `available=false` 与 0）；`backup`（阶段 7.8：`available`、`lastBackupAt`、`ageSeconds`、`maxAgeSeconds`、`overdue`，只读解析 `operations.backup.status-file` 指向的 UTC 时间戳状态文件，不创建/修改文件、不返回路径；文件缺失、不可读、非法、符号链接/目录、超长或时间晚于当前时刻时 `available=false`、`lastBackupAt`/`ageSeconds=null`、`overdue=true`，不伪造备份时间）；`latestCleanup`（最近一次 `cleanup_run` 的 `runId`、`mode`、`triggerType`、`startedAt`、`finishedAt`、`totalCandidates`、`totalAffected`、`failures`，尚无运行时为 `null`）。响应不含邮箱、正文、令牌、SMTP 主机/用户名/密码/发件地址、Feed URL、错误明细或存储路径；不公开 Actuator 详细端点/指标。
- `GET /api/v1/operations/delivery-safety`：读取自动投递安全门控状态与当前会话用户投递批次计数。返回 200 `{ "autoDeliveryPaused", "pauseReason", "pausedAt", "updatedAt", "lastResumedAt", "batchCounts": { "planned", "building", "ready", "sending", "sent", "partial", "failed", "uncertain", "cancelled" } }`。门控（`autoDeliveryPaused`/`pauseReason`/`pausedAt`/`updatedAt`/`lastResumedAt`）为实例级持久状态；`pauseReason` 为 `INITIAL_SAFE_DEFAULT`/`BACKUP_RESTORE_SUSPECTED`/`MANUAL_PAUSE` 或 `null`（已恢复时），`pausedAt` 在恢复后为 `null`；`batchCounts` 仅统计当前用户的批次按状态计数（缺失状态为 0），不返回批次内容或其他用户数据。该端点为只读，不改变任何状态。
- `POST /api/v1/operations/delivery-safety/pause`：请求体为空；将实例级门控持久置为暂停（`pauseReason=MANUAL_PAUSE`），写入 `MANUAL_PAUSE` 审计事件及当时全局 `UNCERTAIN`/`SENDING` 批次数量快照，返回 200 同一状态结构。已暂停时幂等返回当前状态，不覆盖既有暂停原因、不追加审计事件。暂停只阻断自动计划扫描、自动构建与自动发送；手动批次创建、下载与 `/send` 等显式手动端点不受影响。
- `POST /api/v1/operations/delivery-safety/resume`：请求体可为空或 JSON `{ "confirmBacklogReviewed": boolean }`；必须显式提交 `confirmBacklogReviewed=true`，否则（缺失请求体、`false`、`null`）返回 409 `DELIVERY_SAFETY_CONFIRMATION_REQUIRED` 且状态不变。仍存在任一 `SENDING` 批次时（即使已确认）返回 409 `DELIVERY_SAFETY_SENDING_IN_PROGRESS` 且状态不变，需等待发送完成或先运行恢复扫描将其保守核对。满足条件时在同一事务内锁门控行，更新为恢复状态（`autoDeliveryPaused=false`、`pauseReason=null`、`pausedAt=null`，写入 `lastResumedAt` 与当前操作者 `last_resumed_by_user_id`），追加 `MANUAL_RESUME` 审计事件与全局 `UNCERTAIN`/`SENDING` 数量快照，返回 200 状态结构。已恢复且确认满足时幂等返回当前状态，不追加事件。恢复不会自动重发任何 `UNCERTAIN` 批次，也不代表积压已处理完毕。`confirmBacklogReviewed` 类型错误或畸形 JSON 返回 400 `INVALID_REQUEST`。
- `POST /api/v1/operations/recovery/run`：请求体为空；立即执行一次恢复扫描并返回 200 `{ "runAt", "stalePollLeases", "staleContentLeases", "staleBuildLeases", "staleSendingLeases", "reconciledSendingBatches", "failures" }`。扫描统计过期或缺失租约的 `POLLING` 源、`FETCHING` 正文与 `BUILDING` 批次（仅报告，仍由各自领取查询回收），并对最多 `operations.recovery.batch-size` 个过期或缺失租约的 `SENDING` 批次逐个调用既有核对逻辑，将当前 `SENDING` 尝试置为 `UNKNOWN`（`SMTP_RESULT_UNKNOWN`）、批次置为 `UNCERTAIN` 并清除租约；不调用邮件发送、不自动重发 `UNCERTAIN` 或已发送批次。单个扫描/批次异常被隔离并计入 `failures`，不会阻断其余批次。
- `POST /api/v1/operations/cleanup/dry-run`：请求体为空；按 `operations.cleanup.*` 七类独立保留期统计可清理对象并列出受 `batch-size` 限制的候选 UUID，返回 200 `CleanupRunReport`（`runId`、`mode=DRY_RUN`、`triggerType=MANUAL`、`runAt`、`batchSize`、`loginTokens`/`sessions`/`pollRuns`/`articleContents`/`feedEntries`/`artifacts`/`tempFiles` 各含 `candidateCount`/`candidateIds`/`truncated`/`affectedCount`/`failedCount`、`totalCandidates`/`totalAffected`/`failures`）。`candidateCount` 为截止时间前符合条件对象总数，`candidateIds` 最多 `batchSize` 个，`truncated` 表示总数超过展示上限；其中 `tempFiles` 仅统计受控 artifact 批次目录 `.tmp-*.epub` 与实例标记同目录 `instance-token-*.tmp` 中修改时间早于截止时间的普通文件，候选 ID 为确定性派生不透明 UUID（非文件路径）；dry-run 不修改任何业务数据或文件，`affectedCount` 恒为 0，并写入一条 `DRY_RUN` 审计（`actor_user_id` 为当前用户，`failures` 统计检查异常数）。响应与审计不包含邮箱、token、正文、artifact 路径、临时文件名/路径。
- `POST /api/v1/operations/cleanup/apply`：请求体可为空或 JSON `{ "confirmApply": boolean }`；必须显式提交 `confirmApply=true`，否则（缺失请求体、`false`、`null`）返回 409 `CLEANUP_CONFIRMATION_REQUIRED` 且不修改数据/不写审计。确认后在保留期截止时间（`runAt - 各类保留期`，截断到微秒）下按固定顺序执行有界清理并逐类别隔离异常：过期登录令牌（`expires_at < cutoff`）与过期或已撤销会话删除；已完成轮询记录（`finished_at IS NOT NULL` 且早于 cutoff）删除，进行中记录保留；`READY`/`UNAVAILABLE` 且早于 cutoff 的正文在有载荷时清空载荷并置 `UNAVAILABLE`、`last_error_code=CONTENT_RETENTION_EXPIRED`、清 `feed_entry.content_hash`，但跳过任何收藏引用及处于 `PLANNED`/`BUILDING`/`READY`/`SENDING`/`UNCERTAIN` 批次的条目；早于 cutoff 且无收藏、无任何 `delivery_batch_item` 引用、无非终态正文的 Feed 条目在同一事务内先删正文再删条目；`SENT`/`PARTIAL`/`FAILED`/`CANCELLED` 且早于 cutoff 的批次归档文件在受控目录删除成功后才清空 `artifact_location` 并写 `artifact_purged_at`，受保护或非终态批次（`PLANNED`/`BUILDING`/`READY`/`SENDING`/`UNCERTAIN`）产物保留，文件本已不存在视为成功；早于 cutoff 的受控遗留写入临时文件（仅匹配上述两类命名）重新校验候选 ID、受控目录非符号链接、普通非符号链接文件与修改时间后逐个删除，缺失视为幂等成功，非匹配文件/目录/符号链接不触碰。返回 200 同一 `CleanupRunReport` 结构（`mode=APPLY`、`triggerType=MANUAL`），`affectedCount` 为实际删除/清空/标记数，单对象异常计入 `failures` 不中断其余对象；写入 `APPLY` 审计。重复执行按截断后的批次上限继续处理剩余候选，直至无候选。
- `GET /api/v1/operations/delivery-backlog`：只读跨窗口积压摘要（阶段 7.5，无 CSRF 要求、不修改任何状态）。返回 200 `DeliveryBacklogStatus`：`observedAt`（UTC）；`planConfigured`/`planEnabled`；`nextWindowStart`/`nextWindowEnd`（下一待处理原计划窗口，未配置、禁用或无游标时为 `null`）；`maxBacklogWindows`（配置允许自动追赶的最大到期窗口数）；`pendingWindows`（当前已到期未处理窗口数，计划未启用/无窗口时为 0）；`backlogHeld`（是否因积压超过阈值而挂起）；`backlogHoldSince`/`backlogReleasedThrough`（可空）；`lastReleasedAt`（当前用户最近一次人工释放时间，从未释放为 `null`）。只返回当前会话用户计划的状态、计数与时间，不含邮箱、正文或存储路径。
- `POST /api/v1/operations/delivery-backlog/release`：请求体可为空或 JSON `{ "confirmBacklogReviewed": boolean }`；必须显式提交 `confirmBacklogReviewed=true`，否则（缺失请求体、`false`、`null`）先返回 409 `DELIVERY_BACKLOG_CONFIRMATION_REQUIRED` 且不修改状态。未配置计划返回 404 `DELIVERY_PLAN_NOT_FOUND`。当前计划未处于积压挂起（含已释放且当前窗口仍被释放水位覆盖）时幂等返回 200 当前摘要且不写审计；实际释放时在事务内锁定当前用户计划，写入 `backlog_released_through=now`、清除 `backlog_hold_since`，向 `delivery_backlog_release` 追加审计（计划版本、释放水位、当时到期窗口数、当前操作者用户 ID 与时间），返回 200 `DeliveryBacklogStatus`（`backlogHeld=false`、`backlogReleasedThrough` 与 `lastReleasedAt` 为释放时刻）。释放仅解除该计划的积压挂起，不解除实例级自动投递安全门控、不发送或重发任何批次；后续自动调度仍按原计划窗口逐轮逐窗口补处理。`confirmBacklogReviewed` 类型错误或畸形 JSON 返回 400 `INVALID_REQUEST`。
- `GET /api/v1/operations/privacy/deletion-preview`：只读隐私删除预检（阶段 7.6，无需 CSRF、不修改任何数据或文件）。返回 200 `PrivacyDeletionPreview`：`observedAt`（UTC）以及当前会话用户将被删除的 `loginTokens`、`sessions`、`subscriptions`、`feedGroups`、`filterRules`、`favorites`、`deliveryPlans`、`deliveryBatches`、`deliveryBatchItems`、`deliveryAttempts`、`deliveryScheduleRuns`、`deliveryBacklogReleases`、`deliveryResendLinksToUnlink`（其他用户批次指向当前用户批次、将被解除的重发关联数量）与 `artifactFiles` 计数。仅返回计数，不含邮箱、姓名、正文、令牌、路径或其他用户数据；共享 FeedSource/FeedEntry/正文不在此列。
- `POST /api/v1/operations/privacy/delete`：删除当前会话用户的个人数据并匿名停用账号（阶段 7.6，受会话与 `X-CSRF-Token` 保护）。请求体为 `{ "confirmDelete": boolean }`，必须显式 `confirmDelete=true`，否则（缺失请求体、`false`、`null`）返回 409 `PRIVACY_DELETION_CONFIRMATION_REQUIRED` 且不修改任何数据。存在当前用户 `BUILDING` 或 `SENDING` 批次时返回 409 `PRIVACY_DELETION_IN_PROGRESS`；任一受控 EPUB artifact 无法安全删除（如符号链接、越界路径、目录或 I/O 检查失败）时在修改数据库前返回 409 `PRIVACY_DELETION_ARTIFACT_FAILED` 且不改数据或文件。成功后在同一事务内按过滤规则→收藏→订阅→订阅分组→投递数据→登录令牌→会话顺序清理本人数据，解除其他用户批次指向本人批次的重发关联（`resent_from_batch_id` 置空并计数），删除本人 `delivery_schedule_run`（本人或引用本人批次）与 `delivery_backlog_release`（`user_id` 或 `actor_user_id` 为本人），受控删除本人 EPUB artifact，将 `app_user` 匿名停用为墓碑（清空展示名、邮箱改为 `deleted+<uuid>@deleted.invalid`、状态 `DISABLED`、保留 UUID 行维持实例级审计 NO ACTION 外键），并写入仅含计数的 `privacy_deletion_audit`；共享 FeedSource/FeedEntry/正文与其他用户数据不变。返回 200 `PrivacyDeletionReport`：`deletedAt`、`accountAnonymized`（恒为 true）与上述各类别实际删除/解除数量。当前会话随会话删除失效，后续请求返回 401；原邮箱再次请求 magic link 仍返回统一 202，不会恢复旧账号（若部署者仍将原邮箱列入允许列表，则按既有允许邮箱语义创建全新账号）。同一用户并发删除由计划/批次及 `ACTIVE` 用户行悲观锁串行化，重复/已停用账号返回 401 `UNAUTHENTICATED`。若 artifact 只读预检通过后在极端文件删除 I/O 失败，数据库事务回滚但已删除文件不会恢复（保守故障语义，响应 409 `PRIVACY_DELETION_ARTIFACT_FAILED`）。响应与日志仅含计数，不含邮箱、姓名、正文、令牌或路径。
- 错误码汇总（阶段 7.2–7.7 增量）：401 `UNAUTHENTICATED`；403 `CSRF_FAILED`；400 `INVALID_REQUEST`；409 `DELIVERY_SAFETY_CONFIRMATION_REQUIRED`/`DELIVERY_SAFETY_SENDING_IN_PROGRESS`，阶段 7.3 的 `CLEANUP_CONFIRMATION_REQUIRED`，阶段 7.5 的 `DELIVERY_BACKLOG_CONFIRMATION_REQUIRED`，以及阶段 7.6 的 `PRIVACY_DELETION_CONFIRMATION_REQUIRED`/`PRIVACY_DELETION_IN_PROGRESS`/`PRIVACY_DELETION_ARTIFACT_FAILED`（404 `DELIVERY_PLAN_NOT_FOUND` 复用既有错误码）。安全门控为实例级开关，任意已认证用户均可读取/暂停/确认恢复（个人部署以允许登录邮箱为信任边界，无管理员角色）；批次计数、积压摘要/释放与隐私删除预览/删除均仅针对当前会话用户并与其他用户隔离。运维端点（含 `GET /operations/status`、`GET /operations/delivery-backlog` 与 `GET /operations/privacy/deletion-preview`）不因 OpenAPI 启用而匿名开放，仍受全局认证与写操作 CSRF 保护；不做自动重试或真实恢复演练的替代声明；阶段 7.8 状态摘要仅展示外部备份流程写入的时间戳文件与是否过期，不代表备份可用或恢复演练已通过。

## 8. 安全要求

- Cookie 会话默认 SameSite=Lax、Secure（HTTPS）、HttpOnly；CSRF 对 cookie-auth 写请求启用 token 或同源策略保护。
- CORS 默认同源；开发代理单独配置。
- 所有资源 ID 读写都在查询中加入当前 user_id/授权关系，不能先读取再依赖前端判断。
- URL、邮箱、过滤表达式、分页和批量大小全部服务端验证。
- 登录和发送接口限流；返回值避免枚举账户。
- 遇到跨模块契约变更，更新本文和 OpenAPI schema，并在状态文件记录。

## 9. OpenAPI 3 描述与 Swagger UI

已实现（2026-12-27，跨阶段待办任务）：后端使用 `org.springdoc:springdoc-openapi-starter-webmvc-ui:2.10.3` 由 Spring MVC 控制器、参数和 DTO 生成 OpenAPI 3.1.0 描述，并提供 Swagger UI。未新增数据库迁移、微服务或对外基础设施；前端不变。按用户要求，显式启用后查看 Swagger/OpenAPI 文档不需要登录，但业务 API 仍受会话与 CSRF 保护。

- **默认关闭**：`OPENAPI_ENABLED=false`（`openapi.enabled`）为默认值。关闭时 OpenAPI 描述、Swagger 配置、Swagger UI 入口/资源以及 Spring Boot 默认静态资源路径（`/v3/api-docs`、`/swagger-ui.html`、`/swagger-ui/**`、`/webjars/swagger-ui/**`）全部不挂载并返回 404，默认不暴露文档入口。
- **显式启用后的匿名只读入口（无需登录）**：
  - `GET /api/v1/openapi`：OpenAPI 3.1.0 JSON 文档。
  - `GET /api/v1/openapi.yaml`：OpenAPI YAML 文档。
  - `GET /api/v1/openapi/swagger-config`：Swagger UI 配置（`url` 指向 `/api/v1/openapi`）。
  - `GET /api/v1/swagger-ui.html`：302 重定向到 `/api/v1/swagger-ui/index.html`。
  - `GET /api/v1/swagger-ui/**`：Swagger UI 页面与静态资源。
  仅当 `OPENAPI_ENABLED=true` 时，上述文档与 UI 只读路径才从全局 `AuthInterceptor` 排除，可匿名访问；默认关闭时它们不存在（404）。`/api/v1/auth/magic-link`、`/api/v1/auth/verify`、`/api/v1/auth/logout` 仍按既有公开端点规则处理，其余业务端点（以及未列入只读排除的 `/api/v1/**` 路径）仍要求有效 `okr_session` 会话，未认证返回 401 `UNAUTHENTICATED`。文档/UI 响应沿用 `/api/**` 的 `Cache-Control: no-store` 与安全响应头。Swagger UI 仅展示文档，不自动派生 CSRF 令牌；通过 UI 调用写接口仍需有效会话并手工提供 `X-CSRF-Token`，实际业务端点校验规则不变。
- **路径配置与校验**：`OPENAPI_API_DOCS_PATH`（`openapi.api-docs-path`，默认 `/api/v1/openapi`）与 `OPENAPI_SWAGGER_UI_PATH`（`openapi.swagger-ui-path`，默认 `/api/v1/swagger-ui.html`）可调整；两路径必须不同、位于 `/api/v1/` 下、由 `[A-Za-z0-9._-]` 安全路径段组成且不含空白/查询串/`..` 遍历段，否则启动失败。`springdoc.api-docs.*`/`springdoc.swagger-ui.*` 在默认配置中仅引用 `openapi.*`；应用启动时校验两者开关与路径一致，拒绝通过独立 `SPRINGDOC_*` 开关或路径绕过默认关闭/受控路径约束，否则启动失败。匿名只读排除路径由配置的 `api-docs-path`、派生的 `.yaml`/`swagger-config` 与 `swagger-ui-path` 及其同目录 `swagger-ui/**` 推导，不开放任意 `/api/v1/**` 路径。
- **默认公开静态入口关闭**：`spring.web.resources.add-mappings: false` 关闭 Spring Boot 默认静态资源映射，使 `/webjars/swagger-ui/**` 等默认 webjars 路径返回 404，不能绕过 `/api/v1/` 受控命名空间；Springdoc 自身映射在 `/api/v1/swagger-ui/**` 下的只读资源仅在显式启用后可用。
- **控制器与模型注解**：全部 8 个业务控制器使用 `@Tag` 分组（认证、来源目录、订阅管理、条目、收藏、过滤规则、投递与 EPUB、运维与恢复），每个操作使用 `@Operation` 声明稳定唯一 `operationId`、中文摘要与说明；查询/路径/幂等键参数使用 `@Parameter` 说明；所有 API 请求/响应模型及字段使用 `@Schema` 说明（含枚举取值、格式与安全可选示例）。重名请求模型通过 `@Schema(name=...)` 使用稳定独立名称：`FilterRuleCreateRequest`、`FilterRuleUpdateRequest`、`FilterRulePreviewRequest`、`SubscriptionCreateRequest`、`SubscriptionUpdateRequest`、`DeliveryPreviewRequest`；过滤规则 PATCH 的内部 `subscriptionIdPresent` 标记不出现在契约中。阶段 7.2 新增 `OperationsController` 与 `DeliverySafetyStatus`/`DeliveryBatchCounts`/`RecoveryReport`/`ResumeDeliveryAutomationRequest` schema；阶段 7.3 新增 `CleanupRunReport`/`CleanupCategoryResult`/`CleanupApplyRequest`；阶段 7.4 新增 `OperationsStatus`/`SchedulerStatus`/`AutomationFlags`/`FeedSourceStatusSummary`/`ArticleContentStatusSummary`/`MailConfigurationStatus`/`StorageStatusSummary`/`StorageVolumeStatus`/`CleanupRunSummary`；阶段 7.5 新增 `DeliveryBacklogStatus`/`ReleaseDeliveryBacklogRequest`；阶段 7.6 新增 `PrivacyDeletionPreview`/`PrivacyDeletionReport`/`DeleteMyPersonalDataRequest`。
- **契约内容**：标题 `Open Kindle RSS API`、版本 `v1`、相对站点根路径 server `/`；安全方案 `cookieSession`（`apiKey`、`in: cookie`、`name: okr_session`）。除 `POST /api/v1/auth/magic-link`、`POST /api/v1/auth/verify`、`POST /api/v1/auth/logout` 外，所有操作声明 `cookieSession` 安全要求；受保护写操作（`POST`/`PUT`/`PATCH`/`DELETE`）声明必填 `X-CSRF-Token` 请求头，`POST /api/v1/auth/logout` 声明可选（携带会话 Cookie 时必填），公开 `magic-link`/`verify` 不声明 CSRF 头。内部参数解析类型 `AuthenticatedSession` 不作为查询参数暴露，`AuthenticatedSession`/`UserAccount` 内部 schema 不进入公开契约；Actuator 端点不进入文档；契约仅含公开字段结构及说明，不包含完整邮箱/secret 样例值。
- **版本化快照与维护**：`docs/openapi/open-kindle-rss-v1.json` 纳入版本控制（`.gitignore` 显式放行），由 `OpenApiIntegrationTest` 比较运行时生成文档与快照，并断言每个操作具备标签、唯一 `operationId`、摘要、说明与参数说明，每个公开 schema 及其字段具备说明，且契约不含 `password`/`secret`/示例邮箱或测试会话值；当前包含 37 个路径、44 个操作、78 个 schema。API 契约有意变更时先更新本文，再在 `open-kindle-rss-backend` 执行 `JAVA_HOME=<jdk25> ./mvnw -B -Dtest=OpenApiIntegrationTest -Dopenapi.updateSnapshot=true test` 显式更新快照并审查差异；未显式更新时快照不一致会使 `verify` 失败。测试证据见 docs/14、docs/17。
