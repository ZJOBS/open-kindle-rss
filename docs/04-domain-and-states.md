# 04 — 领域模型与状态

## 1. 领域关系

~~~text
User 1──N Subscription N──1 FeedSource 1──N FeedEntry 1──0..1 ArticleContent
  │             │                           │                    │
  ├──N Favorite ────────────────────────────┘                    │
  ├──N FilterRule (可选作用域到 Subscription)                    │
  └──1 DeliveryPlan ──N DeliveryBatch ──N BatchItem ─────────────┘
                                            └──N DeliveryAttempt
~~~

FeedSource 是目录实体；Subscription 承载用户级设置。FeedEntry 可由多个用户订阅的来源共享，因此收藏、过滤、送入批次均通过 user_id 关系计算，不在 FeedEntry 上保存单用户字段。若首版确认采用严格单用户，仍保持用户外键以免未来迁移困难。

阶段 4.2 已实现语义（本项目候选）：Favorite 是 `(user_id, feed_entry_id)` 关系，幂等创建/删除不改变 FeedEntry 或共享 FeedSource，也不等价于订阅或推送规则。条目详情与正文重试的可见性来源为当前用户订阅关系（当前包含禁用订阅，待确认）或已有收藏；收藏/取消收藏写入前按同一可见性校验，不存在或不可见统一 404。条目列表仅按当前用户订阅关系计算，收藏列表仅按当前用户收藏关系计算；因此取消订阅后已收藏条目仍保留在收藏列表与详情访问中，但不再出现在 `/entries` 列表。条目列表按 `(COALESCE(published_at, first_seen_at), id)` 倒序，收藏列表按 `(favorite.created_at, feed_entry_id)` 倒序，均使用 opaque 游标分页。

阶段 4.3 已实现语义（本项目候选）：FilterRule 归属于用户，可按可选订阅限定作用域；用户级规则（`subscription_id=null`）对所有订阅来源生效，订阅级规则仅作用于该订阅对应的 `feed_source_id`。规则按 `position ASC, created_at ASC, id ASC` 稳定排序，创建时追加到末尾；启用规则独立匹配、任意一条命中即排除条目，字段为空按空字符串处理，`BODY` 仅使用 `READY` 正文纯文本。`REGEX` 由 API 拒绝。预览只读取当前用户订阅可见的近期条目，不改变任何持久化状态。删除订阅时由业务层在同一事务内通过 `SubscriptionDeletionHandler` 端口清理限定到该订阅的规则，再删除订阅记录，用户级规则保留；不使用数据库外键级联删除。

阶段 5.1 已实现语义（本项目候选）：DeliveryPlan 每用户至多一条，保存启用状态、规范化 Kindle 收件邮箱、IANA 时区、本地时间、白名单 `schedule_config`（当前仅 `{"windowPolicy":"DAILY_V1"}`）、窗口规则版本与计划版本；`rule_version` 同时标识窗口策略版本。每次保存递增 `plan_version` 并保留同一行主键，旧批次将保存各自 `plan_version`/窗口；当前尚未创建批次。窗口规则 `DAILY_V1` 定义相邻本地日边界 `[start, end)`，DST 重叠取较早偏移、跳空向后顺延；预览候选只包含当前用户启用订阅关系覆盖的来源条目，并复用启用过滤规则评估结果。预览不持久化任何状态、不发送邮件。SMTP 凭据和发件地址属于实例部署配置，不进入 DeliveryPlan 或用户 API。

## 2. 核心实体

| 实体 | 标识及关键字段 | 说明 |
|---|---|---|
| User | UUID、email_normalized、status、created_at | 用户身份；个人部署初始只开放管理员邮箱 |
| LoginToken | token_hash、user_id、expires_at、consumed_at | 只保存令牌哈希，不存明文 magic link token |
| Session | session_hash、user_id、expires_at、revoked_at | 浏览器会话，Cookie 只存高熵随机值 |
| FeedSource | UUID、feed_url、site_url、title、status、etag、last_modified | 规范化订阅源和最近轮询信息 |
| Subscription | UUID、user_id、feed_source_id、enabled、group_id、created_at | 用户对源的关系及个性化轮询/展示设置 |
| FeedEntry | UUID、feed_source_id、external_id、canonical_url、title、published_at、content_hash | 规范化 feed 条目；以 source + dedupe key 唯一 |
| ArticleContent | feed_entry_id、status、text/html sanitized、processor_version、attempt_count | 可读正文及其处理状态 |
| FilterRule | UUID、user_id、subscription_id nullable、name、field、operator、value、enabled、position | 用户的规则；字段/操作符经 API 验证，REGEX 明确拒绝 |
| Favorite | user_id、feed_entry_id、created_at | 用户收藏关系，复合唯一键 |
| DeliveryPlan | UUID、user_id、enabled、kindle_email、timezone、local_time、schedule_config、rule_version、plan_version、updated_at | 用户投递设置；当前窗口策略 `DAILY_V1`，每次保存递增 plan_version |
| DeliveryBatch | UUID、user_id、window_start/end、status、epub_hash、created_at | 固定内容快照的投递批次 |
| BatchItem | batch_id、feed_entry_id、ordinal、title_snapshot、url_snapshot | 批次中不可变的文章序列/快照 |
| DeliveryAttempt | batch_id、attempt_no、status、started_at、finished_at、smtp_message_id、error_code | 每次发送结果；保留不确定状态 |
| PollRun | feed_source_id、started_at、finished_at、status、http_status、error_code | 每次轮询的诊断记录 |

## 3. 状态机

### FeedSource.poll_status

~~~text
FeedSource.status: ACTIVE ↔ DISABLED; INVALID 表示来源配置无效
FeedSource.poll_status: IDLE → POLLING → IDLE
                                  └→ RETRY_WAIT → POLLING
~~~

来源可用状态与轮询状态分字段，防止一次暂时性错误把订阅关系删除；对应 feed_source 表的 status 和 poll_status 字段见 docs/05。

阶段 3 已实现语义（本项目候选）：领取轮询租约时 `poll_status` 置为 `POLLING` 并写入 `lease_owner`/`lease_until`；成功或 304 后回到 `IDLE` 并清空失败计数与错误码；可重试抓取失败进入 `RETRY_WAIT`，清除租约并按 `next_poll_at` 指数退避加抖动；不可重试错误（当前为非重试 `FEED_HTTP_ERROR`、`FEED_PARSE_FAILED`、`FEED_TOO_LARGE`、`FEED_URL_BLOCKED`、`FEED_REDIRECT_INVALID`、`FEED_REDIRECT_LIMIT`）将源 `status` 置为 `INVALID`、`poll_status` 回到 `IDLE`，保留既有订阅关系供后续处理。进程崩溃后 `POLLING` 且租约过期的源可被下一次自动任务重新领取；手动刷新忽略 `next_poll_at`，但仍受租约与 `ACTIVE` 状态约束。自动禁用 401/403/404/410 等 4xx 源是当前候选行为，原版 410 处理仍为 TBD。

### PollRun.status

~~~text
FAILED（start 占位或最终失败）/ SUCCESS / NOT_MODIFIED
~~~

`PollRun` 在抓取前先以 `FAILED` 占位写入，完成时回写最终状态、HTTP 状态（仅 200/304 或解析失败时的实际响应状态，抓取异常为 null）、`entries_seen`、`entries_inserted`、`duration_ms`、`error_code`、响应 validators 与 `finished_at`。进程中断时占位记录保持 `FAILED`，便于运维观察未完成轮询。无 GUID/URL/标题的无效条目计入 `entries_seen` 但不写入 `feed_entry`。

### ArticleContent.status

~~~text
PENDING → FETCHING → READY
                   ├→ UNAVAILABLE
                   └→ RETRY_WAIT → FETCHING
~~~

READY 表示已保存经过净化的可读内容；UNAVAILABLE 表示本轮策略已确认无法提取或到达最大尝试次数，可仍使用 FeedEntry 摘要/原文链接。临时超时用 RETRY_WAIT。过滤是对用户与 FeedEntry 的计算结果，不是正文状态。

阶段 4.1 已实现语义（本项目候选）：无原文 URL 或 URL 非法时直接 `UNAVAILABLE`（`ENTRY_NO_URL`/`INVALID_ARTICLE_URL`）；抓取与提取在数据库事务外执行，单篇异常隔离；可重试错误（超时、DNS/TLS、网络失败、5xx/429、一般抓取异常）在未达 `content.fetch.max-attempts` 时进入 `RETRY_WAIT` 并按 `retry-base` 指数退避、`retry-max` 封顶、`jitter-ratio` 抖动；不可重试错误（不支持内容类型、永久 HTTP 错误、被 SSRF 策略阻断、重定向非法/超限、正文过大、提取为空或提取异常）及达到最大尝试次数进入 `UNAVAILABLE`。每次领取使用独立租约持有者 ID 与条件更新回写，过期 `FETCHING` 租约可被后续任务回收；手动重试重置为 `PENDING`、清空旧正文/错误/尝试次数并清除 `feed_entry.content_hash`，进行中的旧任务不能覆盖重置后的状态。当前无自动重处理历史 READY 正文的任务。

### DeliveryBatch.status

~~~text
PLANNED → BUILDING → READY → SENDING → SENT
             └→ FAILED       ├→ PARTIAL
                             ├→ FAILED
                             └→ UNCERTAIN
READY / FAILED / PARTIAL → CANCELLED 或按明确操作重新生成/重发
~~~

- PLANNED：候选窗口登记，尚未生成内容快照。
- BUILDING：选择条目并生成 EPUB；可由租约过期后恢复。
- READY：EPUB 和条目快照已持久记录/可重新生成，尚未投递。
- SENDING：邮件调用进行中。
- SENT：SMTP 接受了邮件；不表示 Kindle 已实际送达或下载。
- PARTIAL：多封/多收件项场景下仅部分成功；首版单收件时通常不使用。
- FAILED：明确失败且可判定没有被 SMTP 接受。
- UNCERTAIN：请求可能已被 SMTP 接受，但确认结果缺失；需要人工核对或采用显式重发策略。
- CANCELLED：用户显式取消，不代表已经撤回已发邮件。

### DeliveryAttempt.status

CREATED → SENDING → ACCEPTED / REJECTED / UNKNOWN。仅 ACCEPTED 对应批次 SENT；连接超时等不确定错误为 UNKNOWN，升级批次 UNCERTAIN。SMTP 的 ACCEPTED 不等同于 Kindle 设备端成功。

## 4. 状态转换要求

- 使用 compare-and-set 更新和事务内唯一约束，防止多个 worker 同时领取同一项。
- 每个重试保留 attempt_count、next_attempt_at、last_error_code、last_error_at。
- 超时/进程退出后，恢复作业先检查租约和数据库状态，再决定重试；不得把 SENDING 直接认定失败。
- 状态变化附带 changed_at 和 request/job correlation id。旧错误正文应脱敏。
- API 不接受任意状态字段写入，只暴露“启用订阅”“重试抓取”“取消批次”等命令。

## 5. 时间语义

- 数据库事件时间以 UTC timestamptz 存储。
- 计划采用用户 IANA timezone 解释本地日历窗口和 local_time。夏令时无效/重复时间点的处理需固定 Java 策略并覆盖测试。
- 批次保存实际 window_start、window_end、timezone、plan_version；重试沿用原窗口，不能重新计算成当前窗口。
- “当天”具体用发布时间还是首次发现时间作为归属，属于 TBD。数据模型同时保留 published_at、first_seen_at，批次规则版本决定取舍。阶段 5.1 候选实现以 `COALESCE(published_at, first_seen_at)` 归属窗口。
- 阶段 5.1 候选窗口策略 `DAILY_V1`（版本 1）：以计划时区本地 `local_time` 为日界，窗口为相邻两个本地日边界的半开区间 `[start, end)`；夏令时重叠取较早偏移，DST 跳空按缺口顺延（`ZonedDateTime.ofLocal(..., null)`）；给定时刻早于当天边界时窗口结束于当天，否则结束于次日，恰在边界时取下一日。单元测试覆盖普通日、跨午夜、DST 跳时/重叠与边界判定；真实设备与 Quartz 触发时刻仍未验证（V-06 TBD）。

## 6. 不变量

1. 一个用户不能访问另一用户的 Subscription、Favorite、FilterRule、DeliveryPlan 或批次。
2. FeedEntry 的外部身份去重作用域至少包含 FeedSource。
3. BatchItem 创建后属于内容快照；源标题或正文更新不能悄悄改写已生成 EPUB 的历史内容。
4. 自动批次唯一键为 user_id + window_start + window_end + plan_version；手动批次以请求幂等键防重，用户显式再次投递时生成新的请求键并留下审计记录。
5. 邮件结果不确定时保留 UNCERTAIN/UNKNOWN，不自动声称成功或失败。
