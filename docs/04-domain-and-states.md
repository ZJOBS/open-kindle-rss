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

阶段 5.1 已实现语义（本项目候选）：DeliveryPlan 每用户至多一条，保存启用状态、规范化 Kindle 收件邮箱、IANA 时区、本地时间、白名单 `schedule_config`（当前仅 `{"windowPolicy":"DAILY_V1"}`）、窗口规则版本与计划版本；`rule_version` 同时标识窗口策略版本。每次保存递增 `plan_version` 并保留同一行主键，旧批次保存各自 `plan_version`/窗口。窗口规则 `DAILY_V1` 定义相邻本地日边界 `[start, end)`，DST 重叠取较早偏移、跳空向后顺延；预览候选只包含当前用户启用订阅关系覆盖的来源条目，并复用启用过滤规则评估结果。预览不持久化任何状态、不发送邮件。SMTP 凭据和发件地址属于实例部署配置，不进入 DeliveryPlan 或用户 API。

阶段 5.2 已实现语义（本项目后端候选）：批次创建时在同一事务内写入 `delivery_batch` 与不可变 `delivery_batch_item` 快照（含标题/作者/来源标题/URL/发布时间与内容快照、`content_source`），状态为 `PLANNED`（快照已登记，EPUB 尚未构建）；此时尚不生成 EPUB，也不进入 `READY`。手动批次以 `Idempotency-Key`（UUID）映射 `trigger_request_id`，相同用户重复请求返回既有批次且不重算/改写快照，命中数据库部分唯一键 `(user_id, trigger_request_id) WHERE trigger_type='MANUAL'`；自动批次按 `(user_id, window_start, window_end, plan_version) WHERE trigger_type='SCHEDULED'` 唯一，并发触发只落一个批次。候选选择复用预览相同的 `DeliveryCandidateSelector`、`EntryWindowQueryStore`、`FilterRuleService.evaluate` 与 `DeliverySelectedContent`：只取当前用户启用订阅来源、`COALESCE(published_at, first_seen_at) ∈ [windowStart, windowEnd)`、规则排除后按时间倒序取前 `max-items` 条；内容 `READY` 且净化 HTML 非空白为 `FULL_TEXT`，否则安全摘要 `SUMMARY`。构建任务以 `FOR UPDATE SKIP LOCKED` 领取 `PLANNED` 或租约过期的 `BUILDING` 批次并写入租约，续租/完成/失败均按当前 `lease_owner` 条件更新；阶段 5.2 仅提供状态转换原语，生产路径不伪造 `READY`，EPUB 生成后由后续阶段调用。取消命令由当前用户发起，`PLANNED`/`BUILDING`/`READY`/`PARTIAL`/`FAILED` 可转为 `CANCELLED` 并清除租约，`SENDING`/`SENT`/`UNCERTAIN` 拒绝取消，已 `CANCELLED` 幂等返回。删除批次/用户清理仍由 Java 业务层处理，不依赖数据库级联删除。

阶段 5.3 已实现语义（本项目后端候选）：`DeliveryBatchBuildService.buildNext(owner, now)` 在构建租约内读取不可变 `delivery_batch_item` 快照，转换为 `EpubBook` 后调用 `EpubGenerator` 生成确定性 EPUB 3（ZIP `mimetype` 首项 STORED、`META-INF/container.xml`、EPUB 3.0 OPF、nav、CSS、纯净 SVG 封面、封面与按 `ordinal` 排序的章节，ZIP 时间与 `dcterms:modified` 稳定），生成后执行内存结构校验。续租成功后写入受控 artifact 目录，再以条件 `markReady` 记录 `epub_filename`/`epub_sha256`/`epub_size_bytes`/`epub_generator_version`/`epub_template_version`/`artifact_location` 并转为 `READY`；生成或存储失败仅由当前租约持有者记录稳定 `last_error_code`（`EPUB_EMPTY_BATCH`/`EPUB_LIMIT_EXCEEDED`/`EPUB_TOO_LARGE`/`EPUB_GENERATION_FAILED`/`EPUB_STORAGE_FAILED`）并转 `FAILED`；租约丢失或批次被取消时不覆盖状态并清理本次写入的 artifact。`READY` 批次可被当前用户通过受保护下载端点读取，读取时重新校验大小与 SHA-256；下载不代表发送，阶段 5.3 不进入 `SENDING` 且不调用邮件发送。尚无 Quartz 自动构建任务；无数据库级联删除。

阶段 6 已实现语义（本项目后端候选）：仅 `READY` 批次可在原批次上直接发送。`DeliveryBatchSendService.send` 按当前用户读取批次；`READY` 时事务内行锁批次，登记新的 `delivery_attempt`（`CREATED→SENDING`、自增 `attempt_no`、写入计划规范化 Kindle 邮箱 UTF-8 的 SHA-256 `recipient_hash`），批次条件转 `SENDING` 并写入 `lease_owner`/`lease_until`（复用批次既有租约列，时长取 `delivery.send-lease-duration`，默认 2m、10s–1h），事务提交后再校验 artifact 元数据与文件大小/SHA-256、构造邮件并调用 `MailSender`。发送成功仅当 SMTP 适配器返回成功（可同时记录 Message-ID）才将尝试写 `ACCEPTED`、批次写 `SENT` 并写 `sent_at`；明确拒绝/认证失败/未配置/邮件准备失败写尝试 `REJECTED`、批次 `FAILED` 与稳定错误码（`MAIL_SEND_REJECTED`/`MAIL_NOT_CONFIGURED`/`MAIL_SEND_FAILED`）；超时、断连、未知运行时异常或未归类 `MailDeliveryException` 写尝试 `UNKNOWN`、批次 `UNCERTAIN` 与稳定错误码（`MAIL_SEND_UNCERTAIN`/`SMTP_RESULT_UNKNOWN`），不自动重发。artifact 缺失、元数据非法、大小不符或 SHA-256 不符时写尝试 `REJECTED`、批次 `FAILED`（`DELIVERY_EPUB_UNAVAILABLE`）且不调用 `MailSender`。所有结果以持有者 + `SENDING` 条件回写并清租约；租约过期或缺失的遗留 `SENDING` 批次在下次发送/核对时保守将当前 `SENDING` 尝试转 `UNKNOWN`（`SMTP_RESULT_UNKNOWN`）、批次转 `UNCERTAIN` 并清租约，不自动重发。`SENT`/`FAILED`/`UNCERTAIN` 批次不允许隐式重发，必须显式 `confirmResend=true`：先确认计划仍存在，再克隆原不可变条目快照创建新的 `MANUAL`/`PLANNED` 批次（新 `trigger_request_id`、`resent_from_batch_id` 指向原批次，保留原窗口/时区/计划版本），同步构建后尝试发送，成功时返回 201 新批次详情，构建失败时返回 201 且新批次 `FAILED`（无 attempt），原批次状态不变。尚无自动重试或阶段 7 自动调度；SMTP `ACCEPTED` 不等同于 Kindle 设备端成功。

阶段 7.1 已实现语义（本项目候选）：DeliveryPlan 新增持久化的下一待处理窗口游标 `next_window_start`/`next_window_end`（UTC，可同时为空或同时存在）；首次启用、重新启用或时区/本地时间/窗口策略变化时从保存时刻之后的下一个本地日边界计算游标，已启用计划的其他编辑保留既有游标，禁用时清空游标；每次保存仍递增 `plan_version`。`DeliveryScheduleRun` 显式记录每个已处理窗口（用户、计划版本、窗口起止、结果 `BATCH_CREATED`/`BATCH_EXISTING`/`WINDOW_EMPTY`、关联批次与处理时间），唯一键 `(user_id, plan_version, window_start, window_end)`，无数据库级联删除。自动调度按持久游标处理到期窗口：misfire/关机补跑仍处理原计划窗口，不改成当前日；每用户每轮最多推进一个待处理窗口，随后有界构建、仅在显式开启自动发送时对 `SCHEDULED/READY` 且计划仍启用的批次调用既有发送服务，`UNCERTAIN`/终态不自动重发；空窗口记录 `WINDOW_EMPTY` 后推进游标。`DeliveryBatchService.createScheduled` 等既有手动/批次语义保持不变；默认关闭自动计划与自动发送。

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
| DeliveryPlan | UUID、user_id、enabled、kindle_email、timezone、local_time、schedule_config、rule_version、plan_version、updated_at、next_window_start/end nullable | 用户投递设置；当前窗口策略 `DAILY_V1`，每次保存递增 plan_version；游标记录下一待处理自动窗口，禁用时清空 |
| DeliveryBatch | UUID、user_id、trigger_type/request_id、window_start/end、timezone、plan_version、status、epub_filename/sha256/size/vendor version、artifact_location、lease_owner/until、resent_from_batch_id、created_at | 固定窗口与条目快照的投递批次；状态机、构建/发送租约（共用 `lease_owner`/`lease_until`）、EPUB 产物元数据与显式重发审计关联 |
| BatchItem | batch_id、feed_entry_id、ordinal、title_snapshot、author_snapshot、source_title_snapshot、url_snapshot、published_at_snapshot、sanitized_content_snapshot、content_source | 批次中不可变的文章快照序列；`content_source` 为 `FULL_TEXT` 或 `SUMMARY`，显式重发克隆原快照而非重算 |
| DeliveryAttempt | batch_id、attempt_no、status、started_at、finished_at、smtp_message_id、recipient_hash、error_code、sanitized_detail | 每次发送结果与脱敏诊断；`recipient_hash` 为完整规范化 Kindle 邮箱的 SHA-256，保留不确定状态且不存 SMTP secret/完整邮箱 |
| DeliveryScheduleRun | id、user_id、plan_version、window_start/end、outcome、batch_id nullable、processed_at | 自动投递窗口处理记录；结果 `BATCH_CREATED`/`BATCH_EXISTING`/`WINDOW_EMPTY`，唯一键 `(user_id, plan_version, window_start, window_end)`，不级联删除 |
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
PLANNED / BUILDING / READY / PARTIAL / FAILED → CANCELLED
CANCELLED → CANCELLED（取消命令幂等）
~~~

- PLANNED：窗口、计划版本与不可变条目快照已登记（含 `content_source`），尚未开始 EPUB 构建。
- BUILDING：已领取构建租约并正在生成 EPUB；租约过期后可由新持有者回收并保持 `BUILDING`，`build_started_at` 保留首次开始时间。
- READY：EPUB 与条目快照已持久记录/可重新生成，尚未投递；未持有构建租约。
- SENDING：已领取发送租约、`delivery_attempt` 处于 `SENDING`，邮件调用进行中，不允许取消；租约过期/缺失后核对为 `UNCERTAIN` 而非自动失败或重发。
- SENT：SMTP 接受了邮件；不表示 Kindle 已实际送达或下载，不允许取消。
- PARTIAL：多封/多收件项场景下仅部分成功；首版单收件时通常不使用。
- FAILED：明确失败且可判定没有被 SMTP 接受或 EPUB 构建明确失败，保留稳定 `last_error_code`。
- UNCERTAIN：请求可能已被 SMTP 接受，但确认结果缺失；需要人工核对或采用显式重发策略，不允许取消。
- CANCELLED：用户显式取消，不代表已撤回已发邮件；取消会清除构建租约，之后不可再次被构建任务领取。

阶段 5.2 已实现状态转换（本项目后端候选）：`claimNextBuildable` 通过 `FOR UPDATE SKIP LOCKED` 领取 `PLANNED` 或 `lease_until <= now` 的 `BUILDING`，写入 `lease_owner`（非空且不超过 128 字符）/`lease_until`，租约时长取 `delivery.build-lease-duration`（默认 2m，10s–1h）；`renewLease`、`markReady`、`markFailed` 必须匹配 `status='BUILDING'`、当前 `lease_owner` 且 `lease_until > now`，失败或完成清除租约；过期持有者无法续租或回写。`markReady` 记录 `ready_at`、`epub_filename`、`epub_sha256`、`artifact_location`；`markFailed` 记录 `last_error_code`。阶段 5.2 未实现实际 EPUB 构建器与 Quartz 自动调度，生产代码不伪造 `READY`。`cancelOwned` 行锁当前用户批次后按可取消状态条件更新并清除租约；`SENDING`/`SENT`/`UNCERTAIN` 返回不可取消。

阶段 5.3 扩展状态转换（本项目后端候选）：上述 `markReady` 同时记录迁移 `V5` 新增的 `epub_size_bytes`/`epub_generator_version`/`epub_template_version`；`buildNext` 在生成成功后先 `renewLease`，再存储 artifact 并条件 `markReady`，任一步失去租约或批次被取消时返回空且不覆盖状态、清理本次 artifact。下载端点不改变批次状态；实时构建仍仅由内部/测试调用的 `buildNext` 触发，Quartz 自动构建和 `SENDING` 及后续状态留待阶段 6/7。

阶段 6 扩展状态转换（本项目后端候选）：`READY → SENDING` 由 `claimReadyForSend` 在行锁下同时插入 `delivery_attempt` `CREATED→SENDING`、写入发送租约（`lease_owner` 为 `send-` 前缀随机持有者、`lease_until = now + delivery.send-lease-duration`）与 `SENDING` 状态；`SENDING` 不可取消，活跃租约期间重复 `/send` 返回 409 `DELIVERY_BATCH_SEND_IN_PROGRESS`。`SENDING` 的终态回写必须匹配当前 `lease_owner` 且 attempt 仍为 `SENDING`：SMTP 接受写 attempt `ACCEPTED`、批次 `SENT`、`sent_at` 并清 `last_error_code`/租约；明确拒绝/未配置/准备失败/artifact 校验失败写 attempt `REJECTED`、批次 `FAILED` 与稳定 `last_error_code`；结果不确定写 attempt `UNKNOWN`、批次 `UNCERTAIN` 与稳定 `last_error_code`。租约已过期或缺失的 `SENDING` 通过 `reconcileStaleSending` 行锁核对：当前 `SENDING` attempt 转 `UNKNOWN`（`SMTP_RESULT_UNKNOWN`）、批次转 `UNCERTAIN` 并清租约，不自动重发。`SENT`/`FAILED`/`UNCERTAIN` 批次只能通过显式 `confirmResend=true` 创建新 `MANUAL`/`PLANNED` 批次（`resent_from_batch_id` 指向原批次）并同步构建/发送；原批次保持原状态，`FAILED` 新批次的构建失败不生成 attempt。

### DeliveryAttempt.status

~~~text
CREATED → SENDING → ACCEPTED / REJECTED / UNKNOWN
~~~

仅 `ACCEPTED` 对应批次 `SENT`；SMTP 明确拒绝、未配置、准备失败或发送前 artifact 校验失败为 `REJECTED`，连接超时、断连、未知运行时异常或无法归类结果为 `UNKNOWN`。`UNKNOWN` 升级批次 `UNCERTAIN`，不自动重发。SMTP 的 `ACCEPTED` 不等同于 Kindle 设备端成功。阶段 6 还记录 `recipient_hash`（完整规范化 Kindle 邮箱 UTF-8 的 32 字节 SHA-256）、可选 `smtp_message_id`、稳定 `error_code` 与固定脱敏 `sanitized_detail`，不写完整收件邮箱、SMTP secret、邮件正文或附件字节。

## 4. 状态转换要求

- 使用 compare-and-set 更新和事务内唯一约束，防止多个 worker 同时领取同一项。
- 每个重试保留 attempt_count、next_attempt_at、last_error_code、last_error_at。
- 超时/进程退出后，恢复作业先检查租约和数据库状态，再决定重试；不得把 SENDING 直接认定失败。
- 状态变化附带 changed_at 和 request/job correlation id。旧错误正文应脱敏。
- API 不接受任意状态字段写入，只暴露“启用订阅”“重试抓取”“取消批次”等命令。
- 阶段 5.2 批次的 `status` 由应用服务与条件 SQL 控制：手动/自动创建固定写 `PLANNED`；取消端点只能触发 `CANCELLED`；构建租约原语按持有者条件写 `BUILDING`/`READY`/`FAILED`，请求不能直接指定任意状态或租约字段。
- 阶段 6 发送由显式命令触发：`READY → SENDING` 经行锁与条件更新领取并写发送租约，只有持有者且 `SENDING` 时才能回写 `SENT`/`FAILED`/`UNCERTAIN`；过期租约核对只能转为 `UNCERTAIN`，不得自动改为 `FAILED` 或重发；显式重发通过创建新批次（`resent_from_batch_id`）保留原批次与审计链，请求不能直接写批次状态或 `trigger_request_id`。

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
