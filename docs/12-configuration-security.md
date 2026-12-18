# 12 — 配置与安全

## 1. 配置来源和优先级

配置由应用默认值、环境变量、容器 secret 文件组合。secret 文件路径由受控环境变量 `_FILE` 指定；应用启动时按白名单读取内容并注入对应配置，不自动加载 `.env`。secret 内容不得写入日志或错误信息；错误只指出变量名。数据库存放用户业务设置，但不存 SMTP 主密码、外部服务 secret 或 magic link 明文 token。

当前 `_FILE` 白名单包含 `SPRING_DATASOURCE_PASSWORD`（`SPRING_DATASOURCE_PASSWORD_FILE`）和 `SMTP_PASSWORD`（`SMTP_PASSWORD_FILE`）：每个变量与对应的直接变量只能配置一个；文件必须是 UTF-8 普通文件、内容非空且不超过 64 KiB；仅移除末尾 CR/LF，保留其他字符；拒绝示例占位值 `change-me`。其他 secret 在对应模块实现时再纳入白名单，当前不会读取。

建议配置项：

| 配置 | 用途 | 是否 secret |
|---|---|---|
| APP_PUBLIC_BASE_URL | 登录链接和 API 基础 URL | 否，必须正确 |
| APP_TIMEZONE | 系统默认时区；用户计划仍存 IANA 区 | 否 |
| APP_ALLOWED_LOGIN_EMAILS | 初始个人实例允许登录列表（逗号分隔） | 隐私敏感配置 |
| SPRING_DATASOURCE_URL / USERNAME | 数据库连接 | 否 |
| SPRING_DATASOURCE_PASSWORD_FILE 或 SPRING_DATASOURCE_PASSWORD | PostgreSQL 凭据；二选一 | 是 |
| SMTP_HOST / PORT / USERNAME / AUTH / STARTTLS | SMTP 连接；默认端口 587、`AUTH=false`、`STARTTLS=true` | 用户名可能敏感 |
| SMTP_PASSWORD_FILE 或 SMTP_PASSWORD | SMTP 凭据；二选一，支持 `_FILE` | 是 |
| SMTP_FROM_ADDRESS | 合法发件地址；默认 `no-reply@example.invalid` | 可能敏感 |
| SMTP_CONNECTION_TIMEOUT_MS / SMTP_TIMEOUT_MS / SMTP_WRITE_TIMEOUT_MS | SMTP 连接/读取/写入超时；默认 5000ms | 否 |
| FETCH_CONNECT_TIMEOUT / READ_TIMEOUT | 抓取超时 | 否 |
| FETCH_MAX_RESPONSE_BYTES / MAX_REDIRECTS | 抓取上限 | 否 |
| FETCH_MAX_CONCURRENCY / PER_HOST_DELAY | 抓取并发 | 否 |
| CONTENT_MAX_BYTES / CONTENT_RETRY_LIMIT | 正文上限和重试 | 否 |
| DELIVERY_MAX_EPUB_BYTES / MAX_ITEMS | 投递上限 | 否 |
| APP_LOGIN_TOKEN_TTL / APP_SESSION_TTL | 登录令牌有效期默认 15m；会话有效期默认 30d | 否 |
| RATE_LIMIT_LOGIN_PER_IP / PER_EMAIL / GLOBAL / WINDOW | magic link 请求固定窗口限流；默认每 15 分钟单 IP 10、单邮箱 3、全局 100 次，窗口 1s–24h | 否 |
| DATA_RETENTION_DAYS | 数据清理策略 | 否 |

所有数值默认必须有边界校验。未列出具体默认值的项在阶段 0 定下合理保守值并说明依据。secret 不允许通过公开 API、异常堆栈或配置 dump 暴露。

## 2. 登录安全

- 登录 token 用安全随机数生成，足够熵；数据库只保留加盐或不可逆哈希；一次性、短时有效、不可重放。
- 请求 magic link 对存在/不存在邮箱返回相同文案与近似响应，避免枚举；按 IP、邮箱和全局限制频率；错误响应不泄露账户状态。
- 当前实现（阶段 1.2）：`APP_ALLOWED_LOGIN_EMAILS` 控制允许邮箱（空列表默认无人可登录）；允许邮箱首次请求创建 `ACTIVE` 用户；原始 token 不落库，只存 SHA-256 哈希；默认 15 分钟 TTL；请求 IP 仅以 SHA-256 哈希存 `request_ip_hash`；固定使用 `APP_PUBLIC_BASE_URL` 生成链接。频率限制尚未实现，下一任务补齐后才能视为满足 SEC-05。
- 当前实现（阶段 1.3）：`POST /api/v1/auth/verify` 通过数据库条件更新原子消费一次性 token（仅未消费且未过期时写入 `consumed_at`），并在同一事务中创建会话；原始会话令牌为 32 字节安全随机数，只写入 HttpOnly、SameSite=Lax、Path=/ 的 `okr_session` Cookie，数据库只存 SHA-256 哈希。`APP_PUBLIC_BASE_URL` 为 `https://` 时 Cookie 自动带 Secure，本地 `http://` 开发地址不带 Secure，生产必须使用 HTTPS。会话默认 30 天（`APP_SESSION_TTL`，本项目候选值）；同一 token 重放、过期 token、未知 token 和禁用用户均返回统一 401，且不创建会话。
- 当前实现（阶段 1.4）：`GET /api/v1/auth/me` 与后续受保护端点通过 `SessionAuthenticationService` 按 Cookie 令牌的 SHA-256 哈希查询会话，校验未撤销、未过期且所属用户未禁用，成功时更新 `last_seen_at`；任何失败原因统一返回 401 `UNAUTHENTICATED`，不区分未知/过期/撤销/禁用。`POST /api/v1/auth/logout` 仅撤销当前有效会话（条件更新 `revoked_at`），清除 Cookie 并幂等返回 204，不影响其他会话。当前尚未实现全局认证过滤器或受保护路由声明，后续业务控制器必须显式调用会话校验服务；CSRF 校验尚未实现，SEC-05 仍未完全满足。
- 当前实现（阶段 1.5）：`POST /api/v1/auth/magic-link` 在允许列表判断前按来源 IP、邮箱和全局固定窗口限流；默认 15 分钟单 IP 10 次、单邮箱 3 次、全局 100 次（本项目候选值，`RATE_LIMIT_LOGIN_*` 可调，窗口 1s–24h）。超限返回 429 `RATE_LIMITED` 与 `Retry-After`，不创建用户/token、不发邮件；限流对所有邮箱一致，避免通过 429 推断允许列表。计数器为进程内 Guava Cache，键只保存 IP/邮箱的 SHA-256 哈希，最多跟踪 10,000 个键，应用重启后清空；单实例个人部署可接受，多实例部署需替换为共享限流器。
- 登录 token 仅承载一次认证，不用作长期会话。验证成功后创建新会话，存储其哈希，设置 Secure/HttpOnly/SameSite Cookie，并校验 CSRF。
- 邮件链接使用固定配置的 APP_PUBLIC_BASE_URL，不基于不可信 Host header 拼接。
- 禁止将 magic link token 放在外部分析/追踪系统；页面加载后清除 URL token，并设置严格 Referrer-Policy。
- 账户允许列表由部署方维护；首版默认不开匿名公开注册。用户增加/撤销需有管理员文档。

## 3. SSRF 与抓取边界

对 feed URL、条目链接、重定向和图片 URL 执行 docs/07 的 DNS/IP 校验、协议限制、超时、大小及并发限制；校验发生在每次连接/重定向。拒绝私网、回环、链路本地、云元数据、IPv6 本地和绕过编码地址。容器可增加出站网络规则作为第二道防线。

不能允许抓取响应自动访问任意 CSS、脚本、iframe 或外部字体。不要使用浏览器自动化加载内容页。请求头不转发用户 cookie、Authorization 或本机内部凭据。

## 4. 内容安全与数据保护

- HTML 按 allowlist 清理；页面 CSP 限制脚本和远程源；EPUB 内容不带可执行脚本。
- 使用参数化 SQL/ORM；分页和排序字段白名单化；过滤规则正则默认禁用，避免 ReDoS。
- 文件名清理路径遍历；ZIP 解压功能（如导入时实现）限制路径、文件数和展开大小。
- 对用户邮箱、SMTP 主机、源 URL、异常文本在日志中脱敏；全文和 SMTP payload 不记日志。
- TLS 用于浏览器和反向代理；DB 内部网络访问。用户自管 NAS 磁盘加密由部署环境决定，文档需说明备份文件可能含正文和邮箱。
- 依赖按发布锁版本，定期升级安全修复；容器以非 root 用户运行，只挂载必需目录。

## 5. 邮件安全

SMTP secret 通过 Docker secret/文件挂载优先；使用 TLS 和证书验证；禁用开放 relay；校验 Header CR/LF。邮件只发送用户明确配置的 Kindle 目标，避免滥发，并限制每日批次数/尝试数。

## 6. 网络和部署安全

- PostgreSQL 无 host port；应用管理端点不公开；生产 HTTPS 配置和可信代理 header 白名单明确。
- 不信任任意 X-Forwarded-*；由部署指定的反向代理地址提供转发头。
- 默认关闭调试模式、SQL 参数日志、Swagger 公开入口和堆栈返回。
- CORS 默认同源；若外部域名分离，明确配置精确 origin，禁止 wildcard + credentials。
- 安全更新、备份和暴露面检查频率由用户按环境管理；具体运维流程记录在 docs/13。

## 7. 安全事件处理

若 SMTP 凭据/登录 token 泄漏，撤销凭据/会话、停止投递、检查审计记录并轮换。若应用暴露公网且发现异常抓取或登录请求，暂时限制入口并检查 SSRF/日志。事件记录只保留必要证据，避免复制敏感内容。个人部署的事件联络方式由拥有者维护，不在仓库写真实地址。

## 8. 配置示例的规则

仓库只提交 `.env.example`，字段值使用 `change-me`/example 域名等无效占位，启动时拒绝明显默认 secret（当前数据库密码和 SMTP 密码均拒绝 `change-me`）。实际 `.env`、`.env.*`（`.env.example` 除外）和 `secrets/` 已加入 `.gitignore`；后续生成的 EPUB 和备份路径也须在实现时加入。`.env` 不自动加载，需由 shell 或 Compose 显式注入。环境变量命名在 Java 配置、Compose 和本文保持一致。
