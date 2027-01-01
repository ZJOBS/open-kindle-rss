# 02 — 功能与业务规则

本文把已知需求与候选实现区分开。标为“基线”的内容来自用户明确的产品范围；标为“建议”的内容是待实现规则；标为“TBD”的内容须根据原版实测或用户决定确认。

## 1. 身份与账户

- **基线：** 邮件无密码登录；用户通过邮箱收取登录链接。
- 不保存传统密码；“忘记密码”由用户重新请求一条登录链接处理，不设置另一套密码重置流程。
- 用户以规范化邮箱标识。令牌只允许消费一次，成功后创建/续用会话。退出使当前会话失效。
- 建议：注册默认受管理员允许列表约束，防止个人部署被公开注册滥用；首次管理员通过部署环境变量或一次性初始化命令创建。
- 本项目候选实现（2026-12-17，非原版事实）：`APP_ALLOWED_LOGIN_EMAILS` 逗号分隔允许邮箱；邮箱仅 trim 与域名小写（保留本地部分的点与 `+`）。允许邮箱首次请求 magic link 时创建 `ACTIVE` 用户，离线/禁用用户不发送；允许列表为空时默认无人可请求登录，未开放匿名注册。token 为 32 字节安全随机数，数据库只保存 SHA-256 哈希；默认 15 分钟有效，一次性消费；邮件链接只使用固定 `APP_PUBLIC_BASE_URL`。请求接口对所有未允许/无效/禁用邮箱返回相同确认，不透露账户状态。验证成功后创建默认 30 天有效（`APP_SESSION_TTL`）的会话，Cookie 只保存 32 字节随机会话令牌，数据库只保存其 SHA-256 哈希。后续请求按 Cookie 令牌哈希校验未撤销、未过期且用户未禁用的会话，成功时更新最近活跃时间；退出只撤销当前会话并清除 Cookie，不影响其他设备会话。magic link 请求在允许列表判断前按来源 IP、邮箱和全局做固定窗口限流（默认每 15 分钟单 IP 10 次、单邮箱 3 次、全局 100 次，本项目候选值），超限返回 429 且不创建 token、不发邮件；限流响应不因邮箱是否允许而不同。
- 本项目候选实现（2026-12-18，阶段 1 收尾）：`/api/v1/**` 默认要求有效会话，仅 magic link 请求、verify 与幂等 logout 公开；其他未匹配端点也不会在未认证时访问业务逻辑。登录成功后由服务端用原始会话令牌派生同步器 CSRF 令牌（HMAC-SHA256，随会话变化），仅通过 `/auth/verify` 与 `/auth/me` 的 JSON 响应返回给同源前端；携带 `okr_session` Cookie 的 POST/PUT/PATCH/DELETE 请求必须带匹配的 `X-CSRF-Token`，否则 403 `CSRF_FAILED`。前端提供 `/login`、`/auth/verify` 与受保护首页；验证页读取 token 后立即清理地址栏，Referrer-Policy 固定为 `no-referrer`。
- 管理员/允许列表语义（阶段 1 收尾确认）：`APP_ALLOWED_LOGIN_EMAILS` 是部署管理员维护的登录允许列表，首版没有独立管理员账户、管理员角色或管理 UI；允许邮箱首次请求自动创建 `ACTIVE` 用户，不开放匿名注册。把邮箱从允许列表移除只阻止其发起新的登录，不会立即撤销已存在的活跃会话；需要立即撤销时应将 `app.app_user.status` 设为 `DISABLED`（当前需数据库管理员手工执行并审计），或等待会话过期/用户主动登出。此语义属于本项目候选实现，原版行为仍为 TBD。
- TBD：原版是否开放任意邮箱注册；魔法链接有效期、设备记住时长、并发会话策略、邮件模板和恢复体验。

## 2. Feed 发现、订阅与分组

- 手动输入 URL 后，系统先校验 URL 安全、尝试直接解析 feed，再按有限策略发现替代 feed 地址；用户确认前不得自动创建订阅。
- FeedSource 表示规范来源；Subscription 表示用户关系。取消订阅不删除其他用户的关系，也不删除共享 FeedSource。
- 支持订阅启停和批量操作。分组作用域与分组是否支持嵌套为 TBD；建议首版仅用户私有、单层分组。
- 目录浏览需显示标题、站点、简介、最近可见内容时间和已订阅状态；没有可验证的目录来源时显示空目录和添加入口，不能伪造推荐源。
- 本项目候选实现（2026-12-18，阶段 2 后端，非原版事实）：`POST /api/v1/catalog/discover` 先对输入 URL 做语法规范化和 SSRF 地址校验，再以受限 HTTP 客户端抓取（默认最长 URL 2048 字符、响应体 2 MiB、最多 3 次重定向、连接 5 秒、读取 10 秒；每次重定向重新校验目标并禁止 HTTPS→HTTP 降级，连接时 DNS 解析再次校验公网地址）。响应为有效 RSS 2.x、RDF/RSS 1.0 或 Atom 时 upsert 共享 `FeedSource`（重复发现更新元数据并返回 `created=false`），不自动创建订阅；非 HTML 且解析失败返回 422 `FEED_PARSE_FAILED`；HTML 页面最多探测 5 个 `<link rel="alternate">` 候选，均无有效 Feed 时返回 422 `FEED_NOT_FOUND`。当前目录只包含已发现的 `ACTIVE` 来源，尚无类别/来源出处字段、种子目录、推荐排序或审核流程（V-02 仍 TBD）。
- 本项目候选实现（2026-12-18，阶段 2 后端，非原版事实）：`GET /api/v1/catalog/feeds` 返回 `ACTIVE` 共享源及当前用户的 `subscribed`/`subscriptionId` 标记，支持 `query` 对标题、站点 URL、Feed URL 做大小写不敏感子串匹配（转义 `%`/`_`/`\`），分页使用 `limit` + opaque cursor（排序键 `updated_at DESC, id DESC`，默认 20、最大 100）。
- 本项目候选实现（2026-12-18，阶段 2 后端，非原版事实）：订阅以 `feed_source_id` 创建且只允许 `ACTIVE` 源；同一用户重复订阅同一源幂等返回已有订阅（首次 201 `created=true`，已存在 200 `created=false`）；`PATCH` 可启停或修改显示名称（`displayName` 去首尾空白、空串视为清除、最长 200 字符），空更新返回 400 `NO_CHANGES`；`DELETE` 只删除个人订阅，不删除共享 `FeedSource`；分组字段 `group_id` 暂不开放创建，首版保持空（V-03 仍 TBD）。`POST /subscriptions/bulk` 默认最多 50 项（可配置 1–500），每项独立事务，返回逐项 `index`/`status`/`subscriptionId`/`created`/`errorCode`/`message`/`retryable`，允许部分成功；`GET /subscriptions/{id}/status` 返回源轮询信息与共享源已入库条目数。所有订阅读写都按会话用户 ID 过滤，他人资源统一 404。`POST /subscriptions/{id}/refresh` 与自动轮询留待阶段 3。
- TBD：同一源多个用户是否共享条目、发现目录初始数据、来源审核及排序。

## 3. RSS 更新与重复识别

- Rome 解析 RSS/Atom；单一来源失败不能阻断其他来源。
- 每个条目优先以稳定 GUID/Atom ID 去重；缺少时使用规范化链接，再退化到来源 ID + 标题 + 发布时间的哈希。退化键需记录策略版本。
- 如果同一 GUID 的标题、摘要或链接更新，更新条目元数据但不创建新条目。正文快照是否覆盖由抓取策略版本控制，保留 last-fetched 和错误信息。
- 依据 ETag/Last-Modified 条件请求；遵守合理请求频率与来源错误退避。robots.txt 与特定站点策略的细节为 TBD，必须避免绕过访问限制。
- TBD：轮询频率、首次回溯窗口、历史回填深度、删除源后内容保留期。

## 4. 正文抓取和可读性

- Feed 链接为首选原文 URL；抓取失败仍可展示 feed 标题、摘要、来源和原文链接。
- Jsoup 解析，Readability4J 提取正文；移除脚本、表单、事件属性、危险 URL、嵌入框等主动内容。将图片重写/内嵌策略独立配置。
- ArticleContent 保存可读正文及处理版本。正文不可用是合法终态，不得伪装成功。
- 单来源可配置启用/禁用正文抓取。默认候选实现启用，但只能访问公网 HTTP(S)，禁止访问私网、回环、链路本地和云元数据地址。
- 本项目候选实现（2026-12-19，阶段 4.1 后端，非原版事实）：正文抓取复用阶段 2/3 的 `FeedFetcher` 公网地址策略、连接时 DNS 二次校验、逐跳重定向校验、HTTPS→HTTP 降级拒绝、超时与 2 MiB 响应体上限，仅接受 `text/html` 与 `application/xhtml+xml`（其他类型/无原文 URL/提取为空/达到最大尝试次数标记 `UNAVAILABLE`，保留 feed 摘要与原文链接）。提取使用 Readability4J + Jsoup，净化采用 allowlist（仅保留标题、段落、列表、引用、表格、代码、强调、链接、图片等语义元素；移除 script/style/form/iframe/object/embed/svg/math/base 等，拒绝事件属性、内联样式与 `javascript:`/`data:` 协议，链接转为绝对 HTTP(S) 并加 `rel="nofollow noopener noreferrer"`）。默认最短纯文本 200 字符、DOM 节点上限 50,000、净化 HTML 最大 500,000 字符、纯文本最大 500,000 字符（超出 HTML 大小/DOM 限制标记 `ARTICLE_TOO_LARGE`，超长纯文本截断保存）。`article_content` 状态按 `PENDING → FETCHING → READY/UNAVAILABLE/RETRY_WAIT` 流转，租约过期自动回收；可重试网络/HTTP 错误最多尝试 3 次（指数退避 5m 起、1h 封顶、0.2 抖动），永久错误不重试；手动重试将正文重置为 `PENDING`。当前未实现单来源独立开关、站点级选择器或 robots.txt 策略。
- TBD：付费墙判定、文章正文完整度标准、原版图片嵌入/压缩/长图等语义、站点级选择器、附件和评论处理。

## 5. 过滤和收藏

- 规则按用户和可选订阅范围生效；支持规则启停和优先级。初始建议提供标题、作者、正文关键词的包含/排除匹配。
- 建议文本比较默认大小写不敏感；语言分词、正则支持、规则组合 AND/OR、空字段语义和冲突优先级均 TBD，应在 API/UI 明确显示。
- 收藏是用户对条目的关系，不改变 FeedEntry 全局属性，也不等价于推送规则。
- 本项目候选实现（2026-12-21，阶段 4.2 后端，非原版事实）：`PUT/DELETE /api/v1/entries/{id}/favorite` 幂等设置/取消当前用户收藏，`GET /api/v1/favorites` 按 `favorite.created_at DESC, feed_entry_id DESC` 游标分页返回当前用户收藏的条目。写入收藏或取消收藏前要求条目对当前用户可见（当前订阅关系或已有收藏），不存在或不可见统一返回 404 `ENTRY_NOT_FOUND`；收藏写入使用复合主键与 `ON CONFLICT DO NOTHING` 幂等。收藏独立于订阅：取消订阅后已收藏条目仍保留在收藏列表并可通过详情访问，但不再出现在仅按订阅关系计算的 `/entries` 列表。所有收藏读写按会话用户 ID 隔离。
- 本项目候选实现（2026-12-21，阶段 4.3 后端，非原版事实）：`GET/POST /api/v1/filter-rules`、`PATCH/DELETE /api/v1/filter-rules/{id}`、`POST /api/v1/filter-rules/preview` 提供当前用户过滤规则 CRUD 与只读预览。规则字段支持 `TITLE`/`AUTHOR`/`SUMMARY`/`BODY`，操作符首版仅支持 `CONTAINS`/`NOT_CONTAINS`/`EQUALS`（大小写不敏感，`Locale.ROOT` 规范化），`REGEX` 明确拒绝返回 400 `UNSUPPORTED_FILTER_OPERATOR`，不静默降级为文本匹配。`subscriptionId` 可空：空为用户级全局规则，非空必须属于当前用户（未知或他人订阅返回 404 `SUBSCRIPTION_NOT_FOUND`），禁用订阅仍可作为作用域；规则按 `position ASC, created_at ASC, id ASC` 排序，创建时 position 追加到当前用户末尾，PATCH 可显式提交 `subscriptionId: null` 清除作用域。启用规则按顺序独立匹配，任意一条命中即排除该条目（当前候选组合为规则间 OR，不支持 AND/OR 表达式）；空或 null 字段按空字符串处理，`BODY` 仅匹配 `article_content.status=READY` 的 `plain_text`，不回退到摘要或原始 HTML。预览对当前用户订阅可见的近期条目按 `COALESCE(published_at, first_seen_at) DESC, id DESC` 取 `limit` 条（默认 `library.page-size-default=20`，最大 `library.page-size-max=100`）评估已保存的启用规则，不持久化任何规则或条目变更；返回每条是否排除、命中规则 ID 与汇总统计。删除订阅时由 Java 业务层在同一事务内先删除当前用户限定到该订阅的规则、再删除订阅记录，用户级规则保留；不使用数据库外键级联删除（V1 外键保持默认 NO ACTION）。`library.filter-value-max` 默认 500 字符限制匹配值长度。原版过滤规则语义与投递时生效范围仍属 V-04 TBD；规则配置改变后对旧条目的回算范围为 TBD，建议仅对之后新进入投递窗口的内容生效。
- 本项目候选实现（2027-01-01，正文图片抓取与 EPUB 内嵌，非原版事实）：正文进入 `READY` 前按净化后 HTML 中的 `<img src>` 顺序提取去重绝对 HTTP(S) 图片地址，受 `content.fetch.images-enabled`（默认 `true`）、`max-images-per-article`（默认 8，1–50）、`max-image-bytes`（默认 2 MiB，1024–2097152）、`max-total-image-bytes-per-article`（默认 6 MiB，不小于单图上限且不超过 64 MiB）、`max-image-pixels`（默认 16,000,000，1–100,000,000）约束。图片下载复用 `FeedFetcher`/`SafeFeedFetcher` 的 SSRF、连接时 DNS 校验、逐跳重定向、TLS、超时与响应体限制；仅接受 `image/jpeg`/`image/png`，实际编码格式须与声明 MIME 一致，先读宽高拒绝超像素图片再在内存中重编码以去除原始元数据，并以重编码字节的 SHA-256 作为素材名。单张失败、超限、格式不支持、SSRF 拦截或解码失败只跳过该图并保留原 `<img>`（EPUB 回退占位文本），不影响文章进入 `READY`；单篇总字节超限时按顺序跳过后续图片。图片与正文在同一 `READY` 事务写入 `article_image`，手动重试/正文清理/条目删除同步清除；批次创建时仅把 `FULL_TEXT` 条目的图片复制为 `delivery_batch_item_image` 不可变快照，重发克隆快照，EPUB 生成只读快照、不访问网络；隐私删除仅清理本人批次图片快照，不删除共享 `article_image`。2027-01-01 用户目标 Kindle 实机确认真实 `v7` 批次图片能正常加载、清晰度可以、排版正常；原版图片行为仍 TBD（docs/17）。


## 6. 搜索与阅读

- 支持查询标题、作者、摘要与正文可用文本，并按订阅/来源、时间范围、收藏状态过滤。
- 初版可以使用 PostgreSQL 全文检索；语言配置需以实测决定。返回分页、稳定排序，并明确无正文条目只可按其元数据命中。
- 本项目候选实现（2026-12-21，阶段 4.2 后端，非原版事实）：`GET /api/v1/entries` 对当前用户订阅关系覆盖的条目分页（当前包含禁用订阅关系，待产品确认），稳定排序键为 `(COALESCE(published_at, first_seen_at), id)` 倒序，使用 `limit` + opaque cursor（默认 20、最大 100，可配置 `library.page-size-default/max`）。过滤参数 `feedSourceId`、`from`（含）/`to`（不含，作用于 `COALESCE(published_at, first_seen_at)`）、`favorite`、`query` 均服务端校验；`query` 最长 200 字符，去首尾空白后对标题、作者、摘要与 `article_content.status=READY` 的 `plain_text` 做参数化 `ILIKE` 大小写不敏感子串匹配（转义 `%`/`_`/`\`），不搜索原始 HTML 或不可用正文，无正文条目仍可按元数据命中。当前未使用 PostgreSQL `tsvector`/GIN 全文索引，搜索相关度与默认排序语义 V-05 仍 TBD。
- 用户可查看文章处理状态和原文链接；原始 HTML 不直接注入页面。
- TBD：搜索相关度权重、默认排序、精确匹配及阅读已读状态是否属于原版核心范围。

## 7. 投递与 Kindle

- 用户配置 Kindle 收件邮箱、发件 SMTP 和时区；Kindle 邮箱与 SMTP 发件邮箱是两个不同字段。
- 一个计划窗口按用户时区计算候选条目，套用启用的订阅和规则，生成一个 DeliveryBatch 和 EPUB 附件，再发送邮件。
- 用户可预览候选项并手动触发。真实邮件为外部副作用，首次上线默认不启用自动投递。
- 建议每个窗口最多一个自动批次；批次创建具唯一键。部分发送结果和不确定 SMTP 结果必须显示，禁止无记录重试。
- TBD：每天投递的具体时刻、当天定义及延迟到达处理、无内容时是否发送、收藏/过滤内容是否强制包含、每批最大篇数与大小、主题与文件名、自动重试/人工重发的原版规则。
- 本项目候选实现（2026-12-21，阶段 5.1 后端，非原版事实）：实现每用户一条 `delivery_plan` 的读取/保存与只读候选预览。`PUT /api/v1/delivery-plan` 服务端校验 Kindle 收件邮箱（去首尾空白、域名小写、ASCII 本地部分与多标签域名、总长 ≤ 320）、IANA 时区（仅接受 JDK 可用 IANA ID，拒绝固定偏移）、ISO 本地时间（整秒，响应统一 `HH:mm:ss`）与白名单 `scheduleConfig`（首版仅允许 `windowPolicy=DAILY_V1`，不接受任意 cron）；`enabled` 缺省为 false。首次保存 `plan_version=1`，之后每次保存递增并保留同一主键；`rule_version` 由服务端按窗口策略写入（`DAILY_V1` 为 1）。API 只返回脱敏邮箱（首字符 + `***@domain`，单字符本地部分为 `***@domain`），错误和 `DeliveryPlan.toString()` 不包含原始邮箱。窗口策略 `DAILY_V1` 以计划时区本地 `localTime` 为日界，窗口是相邻两个本地日边界的半开区间 `[start, end)`；夏令时重叠取较早一次出现时间，跳过的本地时间按缺口顺延（JDK `ZonedDateTime.ofLocal` 语义），切换日可为 23 或 25 小时；给定时刻早于当天边界时结束于当天，否则取次日。`POST /api/v1/delivery/preview` 只读计算指定时刻（可选带偏移 ISO-8601）或当前时刻对应窗口的候选：只取当前用户 `enabled=true` 订阅关系覆盖的来源条目，窗口归属按 `COALESCE(published_at, first_seen_at) ∈ [windowStart, windowEnd)`，复用阶段 4.3 `FilterRuleService.evaluate`/`FilterRuleEvaluator` 对启用规则（用户级与订阅作用域、规则间 OR）排除；在按生效时间倒序并受 `max-candidates` 扫描上限的候选中过滤后取前 `max-items` 条。正文来源优先 `article_content.status=READY` 的净化 HTML（`FULL_TEXT`），否则以安全摘要回退（`SUMMARY`），不读取原始抓取 HTML；返回每篇内容来源、字符数、UTF-8 粗估字节与是否被规则排除的汇总、截断/扫描截断标志和是否超过 `max-epub-bytes`。预览不写入计划、批次、规则或正文，不发送邮件。当前候选语义与 `/filter-rules/preview` 的可见范围差异：规则预览包含禁用订阅关系，投递候选只包含启用订阅；过滤规则与匹配语义共用同一评估实现。原版窗口/执行时刻/空包/迟到内容语义 V-06 与每批容量/主题 V-08 仍 TBD。

- 本项目候选实现（2027-01-01，正文图片内嵌与批次图片快照，非原版事实）：迁移 `V12` 新增 `app.article_image`（按 `(feed_entry_id, image_ordinal)` 保存重编码后的 JPEG/PNG、内容哈希、宽高、字节数与原始 `source_url`，外键 NO ACTION）与 `app.delivery_batch_item_image`（按批次条目保存不可变图片快照，外键引用 `delivery_batch_item`，NO ACTION）。批次创建事务在复制条目的同时仅复制 `FULL_TEXT` 条目的图片快照（`SUMMARY` 不允许携带图片）；快照创建后源 `article_image` 重试或清理不影响已建批次；显式重发克隆图片快照并归属新批次；批次取消不删除快照，仅随条目/隐私删除或条目保留期清理一并清理。EPUB 生成器模板提升为 `v7`，按内容哈希写出去重图片资源 `EPUB/images/<hash>.jpg|png` 并登记 OPF manifest；章节渲染按原始图片 URL 精确匹配快照映射为相对路径，未匹配（图片当时下载失败/被跳过/旧批次无快照）显示可读占位文本。默认 `images-enabled=true` 为本项目候选默认值；2027-01-01 用户目标 Kindle 实机确认真实 `v7` 批次图片正常加载、清晰度可以、排版正常。

- 本项目候选实现（2026-12-21，阶段 5.2 后端，非原版事实）：实现投递批次的登记、不可变条目快照、查询与取消。手动 `POST /api/v1/delivery/batches` 要求 `Idempotency-Key`（UUID，映射 `trigger_request_id`），可带 `at`（带偏移 ISO-8601，缺省用服务端时钟）；未配置计划 404，无合格条目 409 `DELIVERY_BATCH_EMPTY`；候选语义与只读预览完全一致（启用订阅、`COALESCE(published_at, first_seen_at)` 窗口、启用规则排除、时间倒序、`max-candidates`/`max-items` 截断），同一事务写入 `PLANNED` 批次与不可变快照（标题/作者/来源标题/URL/发布时间 + `FULL_TEXT` READY 净化 HTML 或 `SUMMARY` 安全摘要，迁移 `V4` 增加 `content_source`）。相同用户重复幂等键返回 200 既有批次且不重算旧快照；首次创建 201。自动批次按 `(user_id, window_start, window_end, plan_version)` 部分唯一键幂等，阶段 5.2 仅提供应用服务原语，尚未接入 Quartz 自动调度。批次列表按 `(created_at DESC, id DESC)` 调用 opaque 游标分页（默认 20、最大 100）；详情与取消按当前用户隔离，未知/他人批次统一 404；取消允许 `PLANNED`/`BUILDING`/`READY`/`PARTIAL`/`FAILED` 转为 `CANCELLED` 并清除租约，已取消幂等，`SENDING`/`SENT`/`UNCERTAIN` 返回 409；取消不代表撤回已发邮件。构建租约原语允许 `PLANNED` 或过期 `BUILDING` 被领取，续租/完成/失败需匹配当前持有者；阶段 5.2 不生成 EPUB、不伪造 `READY`、不发送邮件，实际 EPUB 3 生成与 EPUBCheck 留待 5.3，真实投递与重发语义 V-10 留待阶段 6 及验证。无数据库级联删除，所有状态更新与归属检查在 Java/条件 SQL 中完成。

- 本项目候选实现（2026-12-22，阶段 5.3 后端，非原版事实）：在构建租约内从不可变快照生成确定性 EPUB 3 并持久化受控 artifact（迁移 `V5` 记录 `epub_size_bytes`/`epub_generator_version`/`epub_template_version`）。生成器由 JDK `java.util.zip` 自行打包：ZIP 第一项为 STORED `mimetype`，随后 `META-INF/container.xml`、`EPUB/package.opf`（EPUB 3.0、批次 UUID identifier、`dcterms:modified`、`nav`、`cover-image`、候选默认语言 `zh-CN`；模板 `v3` 起不再使用 `und` 以改善 Kindle 重排转换）、`EPUB/nav.xhtml`、CSS、纯净 PNG 封面（模板 `v4` 起替换 SVG，避免 Kindle E016 固定版式回退；模板 `v5` 提升为 1200x1600 并补充 EPUB 2 兼容 `<meta name="cover" content="cover-image"/>` 与 nav landmarks 以改善封面识别；模板 `v6` 起 `ul`/`ol` 仅输出 `li` 直接子元素，将非法直接子元素归并入 `li` 以修复真实 EPUB 的 EPUBCheck `RSC-005`）、封面 XHTML 与按快照 `ordinal` 排序的章节；ZIP 时间戳归一，同一快照重跑字节与 SHA-256 一致。`FULL_TEXT` 重新按 allowlist 净化并输出有效 XHTML（仅语义元素与安全 http/https 链接，移除脚本/事件属性/内联样式/嵌入内容和远程资源，`<img>` 改为可读占位文本）；`SUMMARY` 以安全纯文本段落输出并标注“摘要（正文未取得）”；空标题回退“无标题”，缺失作者不捏造。单章超过 `epub.max-chapter-chars` 按块拆分，超 `epub.max-zip-entries` 或 `delivery.max-epub-bytes` 明确失败（`EPUB_EMPTY_BATCH`/`EPUB_LIMIT_EXCEEDED`/`EPUB_TOO_LARGE`/`EPUB_GENERATION_FAILED`/`EPUB_STORAGE_FAILED`），不生成空书或静默截断。artifact 写入受控目录 `<batchId>/<随机尝试>.epub`（原子写、越界/符号链接防护、读取校验大小与 SHA-256）；构建成功转 `READY` 并记录元数据，租约丢失或完成前被取消时不覆盖状态并清理本次产物。`GET /api/v1/delivery/batches/{id}/download` 仅允许当前用户下载已完整就绪的 EPUB（未知/他人 404，未就绪 409 `DELIVERY_EPUB_NOT_READY`，产物缺失/损坏 410 `DELIVERY_EPUB_UNAVAILABLE`），返回 `application/epub+zip`、`Cache-Control: private, no-store` 与安全 `Content-Disposition`，不暴露存储路径。生成产物已由固定版本 EPUBCheck `5.4.0` 实际校验通过（模板 `v6` 修复真实 19 篇 `v5` EPUB 的列表结构错误后待重新生成复检）；尚无公开构建端点或 Quartz 自动构建，不发送邮件；正文图片内嵌、主题/容量原版语义 V-07/V-08 与真实 Kindle 设备阅读仍 TBD/未验证（阶段 5.3 生成器已供后续真实批次生成，设备确认见 docs/17）。

- 本项目候选实现（2026-12-24，阶段 6 后端，非原版事实）：实现手动 SMTP 发送与显式重发审计。`POST /api/v1/delivery/batches/{id}/send` 要求有效会话与 `X-CSRF-Token`，按当前用户隔离；仅 `READY` 批次可在原批次上直接发送：事务内登记新的 `delivery_attempt`（`CREATED→SENDING`）、批次条件转为 `SENDING` 并写入 `lease_owner`/`lease_until`（发送租约复用批次既有租约列，新增独立配置 `delivery.send-lease-duration`，默认 2m、10s–1h；不新增数据库迁移），事务外校验 artifact 大小与 SHA-256、构造 UTF-8 纯文本邮件与 EPUB 附件（主题/正文只含窗口结束时刻在计划时区的本地投递日、批次 ID、条目数与时区/帮助提示，不包含条目标题或正文；附件文件名来自批次安全文件名、MIME `application/epub+zip`），再按持有者条件回写尝试 `ACCEPTED`/`REJECTED`/`UNKNOWN` 与批次 `SENT`/`FAILED`/`UNCERTAIN`；仅 `ACCEPTED` 写 `sent_at`。SMTP 明确拒绝/认证失败/发件未配置/准备失败归为尝试 `REJECTED`、批次 `FAILED`（`MAIL_SEND_REJECTED`/`MAIL_NOT_CONFIGURED`/`MAIL_SEND_FAILED`）；超时、断连或未知运行时异常保守归为 `UNKNOWN`（`MAIL_SEND_UNCERTAIN`/`SMTP_RESULT_UNKNOWN`）、批次 `UNCERTAIN`；artifact 缺失/大小或哈希不符/附件元数据非法时尝试 `REJECTED`、批次 `FAILED`（`DELIVERY_EPUB_UNAVAILABLE`）且不调用 SMTP。`/send` 对已执行发送的明确失败/不确定结果返回 200 批次详情以显式呈现状态与错误码，不伪装 `SENT`；`PLANNED`/`BUILDING`/`CANCELLED`/`PARTIAL` 或 `READY` 以外不可发送状态 409 `DELIVERY_BATCH_NOT_SENDABLE`；有效发送租约的 `SENDING` 409 `DELIVERY_BATCH_SEND_IN_PROGRESS`；租约已过期/缺失的 `SENDING` 保守核对为尝试 `UNKNOWN`（`SMTP_RESULT_UNKNOWN`）+ 批次 `UNCERTAIN` 并返回 409 `DELIVERY_BATCH_SEND_UNCERTAIN`，不自动重发；`SENT`/`FAILED`/`UNCERTAIN` 请求必须显式 `{"confirmResend": true}`（否则 409 `DELIVERY_BATCH_RESEND_CONFIRMATION_REQUIRED`），确认后克隆原不可变条目快照创建新的 `MANUAL`/`PLANNED` 批次（新 `trigger_request_id`、`resent_from_batch_id` 指向原批次，保留原窗口/时区/计划版本），同步构建并尝试发送，成功返回 201 新批次详情，原批次状态不变；`confirmResend` 不要求 `Idempotency-Key`，每次确认调用均新建审计批次。`delivery_attempt.recipient_hash` 写入计划规范化 Kindle 邮箱的 SHA-256，`smtp_message_id` 记录服务器 Message-ID；API/日志/错误不返回完整收件邮箱、`recipient_hash`、正文、附件字节、artifact 路径或 SMTP secret。SMTP 适配器发送前拒绝发件/收件/主题中的 CR/LF/控制字符，异常消息仅保留稳定错误码；自动化测试使用本地 GreenMail sink 与 mock `MailSender`；2026-12-31 真实外部 SMTP 已接受多封测试 EPUB 与 19 篇真实 RSS 批次，v1–v4 设备接收/可重排及 v5 封面已有用户反馈，但 19 篇真实批次与修复后的 v6 设备确认、长期兼容性与原版 V-10 重发语义仍 TBD/未验证；尚未实现自动重试；自动计划调度薄片见下一条（默认关闭）。
- 本项目候选实现（2026-12-27，阶段 7.1 后端，非原版事实）：实现默认关闭、可暂停的自动投递计划调度薄片。新增 `delivery.automation.*`（`DELIVERY_AUTOMATION_ENABLED`/`DELIVERY_AUTOMATION_AUTO_SEND_ENABLED` 默认均 `false`；`auto-send-enabled=true` 要求调度启用；扫描间隔 10s–24h、初始延迟 0–1h、计划/构建/发送批量上限启动校验），关闭时不注册 Quartz 作业且手动端点不受影响。启用时注册持久化作业 `delivery/delivery-plan-job` 与固定间隔触发器（misfire `NEXT_WITH_REMAINING_COUNT`，`@DisallowConcurrentExecution`），仅调用 `DeliveryAutomationService`。`delivery_plan` 迁移 `V6` 持久化下一待处理窗口游标（`next_window_start`/`next_window_end`）：首次启用/重新启用/时区/本地时间/策略变化从保存时刻后下一个本地日边界计算，已启用计划其他编辑保留游标，禁用清空游标；保存仍递增 `plan_version`。每次扫描按计划行锁逐计划推进，每用户每轮最多处理一个原计划窗口（misfire/关机补跑不把窗口改成当前日，也不静默跳过），新建或命中既有自动批次（相同用户/窗口/计划版本唯一键），并在 `delivery_schedule_run` 显式记录 `BATCH_CREATED`/`BATCH_EXISTING`/`WINDOW_EMPTY`（唯一键 `(user_id, plan_version, window_start, window_end)`，无数据库级联删除）。窗口后按 `build-batch-size` 有界调用既有构建服务；仅显式开启自动发送时按 `send-batch-size` 查询并发送计划仍启用的 `SCHEDULED/READY` 批次，暂停计划的遗留批次不发送，`UNCERTAIN`/`SENT`/`FAILED` 不自动重发或重试。自动计划与自动发送默认关闭；`DAILY_V1` 的“当天”归属、迟到内容、空窗口是否发送与自动计划/重试原版语义（V-06/V-07/V-08/V-10）仍 TBD，当前保留原窗口与空窗口记录 `WINDOW_EMPTY` 为本项目候选默认值。

## 8. 删除与保留

- 取消订阅只删除个人 Subscription；是否保留用户收藏和文章副本依据数据关系及产品决策实现。
- 用户注销/删除数据需清除个人配置和关系；共享源和其他用户数据保持不变。
- TBD：feed 条目和正文保留周期、失败记录保留、删除邮件历史是否同步删除附件。
- 推荐默认：数据库保留条目元数据和正文，提供管理员可配置的清理天数；必须先有备份和明确删除说明。
- 本项目候选实现（2026-12-28，阶段 7.3 后端，非原版事实）：新增 `operations.cleanup.*` 六类独立保留期（登录令牌/会话/轮询记录默认 30d、正文 180d、Feed 条目 365d、归档 EPUB artifact 90d；范围 1h–3650d）与默认关闭的周期 dry-run 作业（即使启用也只统计并写 `app.cleanup_run` 审计，不删除）。受认证/CSRF 保护的 `POST /api/v1/operations/cleanup/dry-run` 列出将清理的各类候选总数、候选 UUID 与截断标志；`POST /api/v1/operations/cleanup/apply` 必须显式 `confirmApply=true` 才执行。正文仅对 `READY`/`UNAVAILABLE` 且超期的载荷清空并转 `UNAVAILABLE`/`CONTENT_RETENTION_EXPIRED`（同步删除 `article_image`），跳过任何收藏引用与处于 `PLANNED`/`BUILDING`/`READY`/`SENDING`/`UNCERTAIN` 批次的 `delivery_batch_item` 引用；Feed 条目仅当超期且无收藏、无任何批次快照引用、无 `PENDING`/`FETCHING`/`RETRY_WAIT` 正文时在同一事务先删 `article_image` 与正文再删条目；artifact 仅清理 `SENT`/`PARTIAL`/`FAILED`/`CANCELLED` 终态且超期批次，在受控目录删除普通文件（不存在视为成功）成功后才清空 `artifact_location` 并写 `artifact_purged_at`，不清理 `PLANNED`/`BUILDING`/`READY`/`SENDING`/`UNCERTAIN` 批次。响应、审计与日志不包含邮箱、令牌、正文或 artifact 路径；收藏/未完成/UNCERTAIN 默认不误删已由集成测试验证。原版保留周期与用户删除语义仍为 TBD（受控临时文件清理见阶段 7.7）。

- 本项目候选实现（2026-12-28，阶段 7.4 后端，非原版事实）：新增只读、受会话保护的运维状态摘要 `GET /api/v1/operations/status`，汇总 Quartz 调度器是否运行/作业与触发器数量/最早下次触发时间、自动作业及自动发送配置开关、Feed 源状态与连续失败/过期轮询租约计数、正文各状态与过期抓取租约计数、自动投递安全门控与当前会话用户批次计数、SMTP 配置存在性布尔值（不返回主机或发件地址）、artifact/临时目录所在卷可用/总字节（不返回路径）以及最近一次清理审计摘要。响应只含计数、枚举、时间和布尔标志，不含邮箱、正文、令牌、SMTP 配置值、Feed URL 或存储路径；状态读取不修改任何数据，不公开 Actuator 详细端点。未新增迁移；最近备份时间/是否过期的数据来源由阶段 7.8 补充，未单列临时文件容量（受控临时文件清理见阶段 7.7）。

- 本项目候选实现（2026-12-29，阶段 7.5 后端，非原版事实）：新增跨窗口积压限速与人工释放策略。`delivery.automation.max-backlog-windows`（`DELIVERY_AUTOMATION_MAX_BACKLOG_WINDOWS`，默认 3，范围 1–365）限制单个计划允许自动追赶的到期未处理窗口数；到期扫描发现 `pendingWindows > max-backlog-windows` 且当前窗口终点未被最近人工释放水位覆盖时，挂起该计划（`backlog_hold_since`）并保留原窗口游标，不创建批次、不写 `delivery_schedule_run`、不跳过窗口、不占后续扫描配额，后续扫描排除已挂起计划，日志记录 `decision=BACKLOG_HOLD` 与阈值/窗口数（不含邮箱或正文）。受会话保护的只读 `GET /api/v1/operations/delivery-backlog` 返回当前用户计划窗口、阈值、到期窗口数、挂起/释放状态与最近释放时间（不含邮箱、正文或路径）；`POST /api/v1/operations/delivery-backlog/release` 必须显式 `confirmBacklogReviewed=true` 否则 409 `DELIVERY_BACKLOG_CONFIRMATION_REQUIRED`，未配置计划 404 `DELIVERY_PLAN_NOT_FOUND`；未处于挂起时幂等 200 且不写审计；实际释放时在事务内锁计划、写入 `backlog_released_through=now`、清除挂起并在 `delivery_backlog_release` 追加审计（计划版本、水位、当时到期窗口数、操作者与时间）。释放后自动调度继续按原计划窗口逐轮逐窗口补处理且仅覆盖到释放水位的窗口，不解除实例级安全门控、不发送或重发任何批次（`UNCERTAIN` 保护不变）。仅修改收件邮箱等非调度字段保留积压挂起/释放状态，禁用、重新启用或修改时区/本地时间/策略会清空；游标推进越过释放水位后清除该水位。原版积压阈值与人工释放交互仍为 TBD，以上阈值/API/错误码为本项目候选默认值。

- 本项目候选实现（2026-12-29，阶段 7.6 后端，非原版事实）：为当前登录用户提供只读删除预检与显式确认删除本人数据。`GET /api/v1/operations/privacy/deletion-preview` 仅返回登录令牌、会话、订阅与分组、过滤规则、收藏、投递计划/批次/条目快照/尝试/自动调度记录/积压释放审计、将解除的跨用户重发关联与 EPUB artifact 文件数量，不含邮箱、姓名、正文、令牌或路径，不删除文件、不修改数据。`POST /api/v1/operations/privacy/delete` 必须显式提交 `confirmDelete=true`，否则返回 409 `PRIVACY_DELETION_CONFIRMATION_REQUIRED` 且不修改任何数据；存在 `BUILDING` 或 `SENDING` 批次返回 409 `PRIVACY_DELETION_IN_PROGRESS`；任一受控 EPUB artifact 无法安全删除（符号链接、越界路径、目录或其他 I/O 失败）时先只读预检全部位置并返回 409 `PRIVACY_DELETION_ARTIFACT_FAILED`，不改数据库或文件。确认后在同一事务按过滤规则→收藏→订阅→订阅分组→投递数据→登录令牌→会话顺序清理本人数据，先解除其他用户批次指向本人批次的重发关联（`resent_from_batch_id` 置空并计数）、清除本人批次间重发引用，再删除自动调度记录、积压释放审计、投递尝试、批次条目图片快照（`delivery_batch_item_image`）、条目快照、批次与计划，最后删除本人受控 artifact（共享 `article_image` 不随单用户删除）；`app_user` 不物理删除，而是不可逆匿名停用墓碑（清空展示名、规范化邮箱改为 `deleted+<uuid>@deleted.invalid`、状态 `DISABLED`，保留 UUID 行以维持实例级审计 NO ACTION 外键）。共享 `FeedSource`/`FeedEntry`/文章正文及其他用户数据保持不变，当前会话随删除失效，原邮箱再次请求 magic link 仍按既有统一 202 语义且不会恢复旧用户。删除先按计划/批次行锁再锁 `ACTIVE` 用户行以串行化同一用户并发删除并拒绝重复/已停用账号；同一事务写入仅含用户 UUID、删除时间与类别计数的 `privacy_deletion_audit` 审计（17 列，无敏感值）；响应与日志仅含计数；若 artifact 只读预检通过后在极端删除 I/O 失败，数据库事务回滚但已删除文件不会恢复（保守故障语义）。原版账户关闭与历史备份保留策略仍为 TBD，以上删除范围/API/错误码/墓碑化均为本项目候选默认值。

- 本项目候选实现（2026-12-29，阶段 7.7 后端，非原版事实）：新增 `operations.cleanup.retention.temp-files`（默认 1d，范围 1h–3650d）并把受控应用遗留写入临时文件纳入既有清理 dry-run/apply 与 `cleanup_run` 审计（迁移 `V11` 增加 `temp_file_candidates`/`temp_file_affected` 计数及 CHECK，审计共 22 列）。按当前代码证据，现有抓取在内存处理，无抓取临时目录或磁盘临时文件；实际仅两类由本应用创建的临时文件：EPUB artifact 根下 `<batchUuid>/.tmp-*.epub` 与实例标记文件同目录 `instance-token-*.tmp`（原文档“旧临时文件（抓取临时目录）”按实现修正）。清理仅识别受控目录中上述精确命名模式的普通文件且修改时间早于截止时间，不递归、不跟随符号链接、不删除目录或非匹配文件；候选 ID 为按受控相对位置确定性派生的不透明 UUID，响应/审计/日志不输出路径或文件名。dry-run 只统计/列出候选且不删除任何文件；apply 删除前重新校验目录非符号链接、目标为普通文件且非符号链接、修改时间早于截止时间，文件已不存在视为幂等成功，单项异常隔离计入 `failures`。`cleanup_run` 保持 `affected <= candidates`、dry-run 受影响恒为 0。原版临时文件保留期与清理语义仍为 TBD，以上配置/命名范围为本项目候选默认值。

- 本项目候选实现（2026-12-31，阶段 7.8 后端，非原版事实）：新增 `operations.backup.*`（`OPERATIONS_BACKUP_STATUS_FILE` 默认 `data/runtime/last-backup-at`，`OPERATIONS_BACKUP_MAX_AGE` 默认 7d，范围 1h–365d），应用不执行备份，只读解析外部备份流程在成功备份后以原子方式写入的单行 UTC ISO-8601 时间戳状态文件，并在 `GET /api/v1/operations/status` 增加 `backup` 摘要（`available`、`lastBackupAt`、`ageSeconds`、`maxAgeSeconds`、`overdue`）。仅接受非符号链接普通文件、UTF-8 内容不超过 64 字节且可解析为不晚于当前时刻的单行时间；状态文件缺失、不可读、非法、链接、目录、超长或时间晚于当前时刻时返回 `available=false` 且 `overdue=true`，不伪造备份时间、不创建或修改文件、不返回路径。该可见性不替代真实备份/恢复演练；原版备份状态来源与阈值仍为 TBD，以上路径与默认间隔为本项目候选默认值。

- 本项目候选实现（2026-12-31，阶段 7.9 后端，非原版事实）：新增受会话保护、只读的 `GET /api/v1/operations/diagnostics` 脱敏运维诊断摘要，汇总应用名称/构建版本/Java 运行时版本、数据库可达性与产品名称/版本、Flyway 当前迁移版本/已应用数/待应用数/是否最新、liveness 与 readiness 探针状态码，以及按当前用户隔离的既有运维状态摘要。响应仅含版本、状态码、计数、布尔与既有脱敏状态，不包含邮箱、正文、令牌、凭据、完整 URL 查询参数、JDBC 连接串/用户名/密码/主机、存储或迁移路径及异常消息；各观测点独立隔离异常并安全降级，日志仅记录异常类名；不读取包含邮件健康检查的聚合健康，不修改任何状态。当前仅提供摘要 API，不生成或下载 ZIP 诊断包，不提供错误码样例，也不导出配置是否存在布尔值；无新迁移、配置项或错误码。原版诊断包格式/导出范围仍为 TBD，以上端点与降级默认值为本项目候选实现。

## 9. 错误呈现

每个失败要有用户可理解摘要、后台分类码、可重试性和关联 ID。不能把数据库异常、SMTP 凭据或抓取响应里的敏感信息原样展示。单源失败、单篇正文失败和整个投递失败要区分。

## 10. 待验证清单（不得臆造）

| ID | 问题 | 影响面 | 验证方法 | 暂定处理 |
|---|---|---|---|---|
| V-01 | 原版如何开放注册/处理登录链接 | 身份/UI | 体验完整登录流程并记录邮件与期限 | 邮件允许名单、magic link |
| V-02 | 发现页目录从何处来、如何排序 | 来源目录 | 记录页面数据及来源 | 空目录 + 可配置种子数据 |
| V-03 | 分组、批量订阅操作的具体语义 | Subscription/UI | 建立多个源试操作 | 私有单层分组 |
| V-04 | 过滤规则字段、组合、优先级、何时生效 | FilterRule/投递 | 对照多条文章逐项验证 | 标题/作者/关键词包含排除 |
| V-05 | 搜索字段、排序、分页及收藏语义 | API/索引 | 用已知数据验证 | 元数据+正文，收藏关系 |
| V-06 | “当天”窗口、执行时刻、空包和迟到内容处理 | Quartz/批次 | 跨午夜、时区、夏令时试验 | 配置时区、窗口规则版本化 |
| V-07 | EPUB 样式、目录、封面和图片行为 | EPUB | 目标 Kindle 实机阅读 | 自定义 EPUB 3 基础样式 |
| V-08 | Kindle 邮件主题、支持格式、容量限制 | SMTP/运营 | 在用户账户设置允许发件人并实发 | EPUB 附件、容量配置待测 |
| V-09 | 取消订阅/删除用户的数据保留语义 | 数据库 | UI 实测及隐私需求确认 | 关系删除，保留期可配置 |
| V-10 | 阅读状态、手动重发、自动重试语义 | 状态机 | 触发失败及重复动作 | 明确批次与投递状态，避免盲重发 |

验证证据记录到 docs/17-implementation-status.md 或新增 ADR。每项决策应写明日期、证据、取舍和受影响文件。
