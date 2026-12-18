# 06 — HTTP API 契约基线

## 1. 通用约定

- 根路径 `/api/v1`；JSON；UTF-8；时间戳 ISO-8601 UTC；分页采用 limit + opaque cursor，默认和最大值由配置限定。
- 后端授权每个用户资源；user_id 从会话解析，客户端不得指定覆盖。
- 写操作的幂等性通过资源唯一约束或 Idempotency-Key 支持；外部副作用必须可查状态。
- 错误格式：`{ "error": { "code": "...", "message": "...", "requestId": "...", "retryable": false } }`。message 可展示，内部细节只写脱敏日志。
- 未认证 401；无权限 403 或为防枚举返回 404；字段验证 400/422；限流 429；冲突 409；服务器错误 500。
- 当前已实现统一错误处理骨架（`common.web`）：每个响应携带服务端生成的 UUID `X-Request-Id`，错误体 `requestId` 与响应头一致并写入日志 MDC；字段验证返回 400 `VALIDATION_ERROR`，格式错误/畸形 JSON 返回 400 `INVALID_REQUEST`，未知路径 404 `NOT_FOUND`，方法不允许 405 `METHOD_NOT_ALLOWED`，媒体类型不支持 415 `UNSUPPORTED_MEDIA_TYPE`，不可接受 406 `NOT_ACCEPTABLE`；声明式 `ApiException` 返回指定状态/错误码/可重试性（如 401 `INVALID_OR_EXPIRED_TOKEN`/`UNAUTHENTICATED`、409 `CONFLICT`、429 `RATE_LIMITED`）；未预期异常只返回通用 500 `INTERNAL_ERROR`，日志仅记录 `requestId` 与异常类型，不输出异常消息或堆栈到响应。403/422/503 等业务状态码随对应模块实现接入同一格式。
- 以下是资源和行为契约基线，不意味着已经有实现。具体 DTO、OpenAPI 文档在阶段实现时同步生成并纳入版本控制。

## 2. 身份

| 方法 | 路径 | 用途 |
|---|---|---|
| POST | /auth/magic-link | 请求登录邮件；返回统一确认，防邮箱枚举 |
| POST | /auth/verify | 提交一次性 token，创建 HttpOnly 会话 Cookie |
| GET | /auth/me | 当前用户和非敏感配置摘要 |
| POST | /auth/logout | 撤销当前会话、清除 Cookie |

魔法链接 token 不应通过 Referer 泄漏；验证页面要从 URL 中尽快清除 token。邮件发送和请求频率受限。注册/allowlist 策略详见 docs/12。

已实现（阶段 1.2）：`POST /api/v1/auth/magic-link` 请求体 `{ "email": "..." }`，成功或未允许/无效/禁用邮箱统一返回 202 `{ "message": "If the address is allowed, a sign-in link has been sent." }`；空白/超长邮箱返回 400 错误包络。允许列表来自 `APP_ALLOWED_LOGIN_EMAILS`；允许邮箱首次请求创建 `ACTIVE` 用户；token 只存 SHA-256 哈希，默认 15 分钟过期；邮件链接固定为 `APP_PUBLIC_BASE_URL` + `/auth/verify?token=...`，不使用请求 Host 头。

已实现（阶段 1.3）：`POST /api/v1/auth/verify` 请求体 `{ "token": "..." }`；有效 token 被原子消费并创建会话，返回 200 `{ "user": { "id": "uuid", "email": "规范化邮箱" } }`，同时通过 `Set-Cookie` 设置 `okr_session`（HttpOnly、SameSite=Lax、Path=/；`APP_PUBLIC_BASE_URL` 为 https 时加 Secure；默认 `Max-Age` 30 天，由 `APP_SESSION_TTL` 配置）。数据库只保存会话令牌的 SHA-256 哈希。无效、过期、已消费 token 或禁用用户统一返回 401 错误包络 `{ "error": { "code": "INVALID_OR_EXPIRED_TOKEN", ... } }`，不设置 Cookie；空白 token 返回 400 验证错误。

已实现（阶段 1.4）：`GET /api/v1/auth/me` 读取 `okr_session` Cookie 并按令牌哈希校验会话；有效时返回 200 `{ "user": { "id", "email" }, "session": { "expiresAt": "ISO-8601 UTC" } }` 并更新 `last_seen_at`；缺少 Cookie、未知令牌、已撤销、已过期或所属用户禁用统一返回 401 `UNAUTHENTICATED`（message `Authentication is required.`），不设置 Cookie。`POST /api/v1/auth/logout` 撤销当前 Cookie 对应的有效会话并返回 204，同时以 `Max-Age=0` 清除 `okr_session`（保留 HttpOnly、SameSite=Lax、Path=/，HTTPS 公开地址带 Secure）；重复调用、无 Cookie 或无效 Cookie 同样返回 204 并清除 Cookie（幂等），不影响其他会话。

已实现（阶段 1.5）：`POST /api/v1/auth/magic-link` 在允许列表判断前按来源 IP、邮箱和全局做固定窗口限流（默认 15 分钟单 IP 10 次、单邮箱 3 次、全局 100 次，可通过 `RATE_LIMIT_LOGIN_*` 调整）。超限返回 429 错误包络 `{ "error": { "code": "RATE_LIMITED", "message": "Too many requests", "retryable": true, ... } }`，并带 `Retry-After` 秒数响应头；被限流请求不创建用户/token、不发邮件，且无论邮箱是否在允许列表都同样处理，避免枚举。计数只保存在当前进程，应用重启后清空，适用于单实例部署。CSRF 校验和前端登录页面尚未实现。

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

## 5. 规则

| 方法 | 路径 | 用途 |
|---|---|---|
| GET | /filter-rules | 列出当前用户规则 |
| POST | /filter-rules | 创建规则，服务端验证 field/operator/value |
| PATCH | /filter-rules/{id} | 修改规则 |
| DELETE | /filter-rules/{id} | 删除规则 |
| POST | /filter-rules/preview | 对一组近期条目预览匹配结果，不持久化 |

API 必须把规则应用范围、比较语义、错误正则策略明确化；首版如未支持 REGEX，必须拒绝，不可静默解释成普通文本。

## 6. 投递

| 方法 | 路径 | 用途 |
|---|---|---|
| GET | /delivery-plan | 当前用户安全配置，不返回 SMTP secret |
| PUT | /delivery-plan | 保存 Kindle 地址、时区、时间、过滤/计划参数 |
| POST | /delivery/preview | 返回候选条目数、清单、估算体积；不发送邮件 |
| POST | /delivery/batches | 手动创建/构建批次，Idempotency-Key 映射到 trigger_request_id |
| GET | /delivery/batches | 列出当前用户批次 |
| GET | /delivery/batches/{id} | 状态、窗口、项目、尝试记录（脱敏） |
| GET | /delivery/batches/{id}/download | 下载 EPUB；授权且有时效，文件名安全化 |
| POST | /delivery/batches/{id}/send | 显式发送 READY 批次；重发策略需限制并审计 |
| POST | /delivery/batches/{id}/cancel | 取消未发送/可取消批次 |

自动调度不通过公开 API 暴露任意 cron。SMTP 配置是实例级部署设置，通过运维环境配置，不从普通用户 API 接收密码。

## 7. 运维与健康

`GET /actuator/health/liveness` 仅检查进程存活；`GET /actuator/health/readiness` 检查 DB 和关键依赖。管理细节端点应只绑定内部网络或关闭。应用版本、迁移版本和不敏感配置状态可以受保护的页面展示。

## 8. 安全要求

- Cookie 会话默认 SameSite=Lax、Secure（HTTPS）、HttpOnly；CSRF 对 cookie-auth 写请求启用 token 或同源策略保护。
- CORS 默认同源；开发代理单独配置。
- 所有资源 ID 读写都在查询中加入当前 user_id/授权关系，不能先读取再依赖前端判断。
- URL、邮箱、过滤表达式、分页和批量大小全部服务端验证。
- 登录和发送接口限流；返回值避免枚举账户。
- 遇到跨模块契约变更，更新本文和 OpenAPI schema，并在状态文件记录。
