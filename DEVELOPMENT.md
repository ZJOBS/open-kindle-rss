# 本地开发说明

本文件描述当前代码骨架的构建方式。产品与架构约束以 `AGENTS.md` 和 `docs/` 为准；本文件只记录实际可执行的开发命令。

## 当前范围

阶段 0.2 与阶段 1 已建立 PostgreSQL 17 + Flyway + Spring Data JPA 数据层、无密码登录和受保护 SPA 骨架；阶段 2 后端已完成 Feed 目录、手动 URL 安全发现与订阅管理，阶段 3 后端已完成 Quartz 调度轮询、条件请求、条目标准化入库与手动刷新（阶段 2–7 页面已由单页 SPA 接入，见下方前端条目）：

- 后端：Spring Boot 3.5、Java 25、Actuator 健康端点；数据源由环境变量配置，Flyway 在 `app` schema 执行版本迁移，JPA `ddl-auto=validate` 只校验映射；已映射 `app_user`、`login_token`、`user_session`、`feed_source`、`subscription` 的实体与 Spring Data 仓库；已实现统一 API 错误包络与 `X-Request-Id` 请求关联 ID；`POST /api/v1/auth/magic-link` 登录链接请求（允许列表、哈希 token 存储、TTL、IP/邮箱/全局限流）、`POST /api/v1/auth/verify` 一次性 token 校验与会话 Cookie（默认 30 天，只存令牌哈希）、`GET /api/v1/auth/me` 会话校验、`POST /api/v1/auth/logout` 撤销当前会话并清除 Cookie；`/api/v1/**` 默认受 `AuthInterceptor` 保护，写请求对携带会话 Cookie 的请求校验 `X-CSRF-Token`（CSRF 令牌由会话令牌派生，只在 `/auth/verify` 与 `/auth/me` 响应体中返回），响应附加基础安全头；以及 SMTP 适配器/GreenMail 测试 sink。
- 阶段 2 后端 API：`GET /api/v1/catalog/feeds`（游标分页、搜索、按当前用户返回已订阅标记）；`POST /api/v1/catalog/discover`（手动 URL 的 SSRF 校验、受限重定向/超时/大小抓取、Rome RSS/RDF/Atom 解析、HTML 替代 feed 探测，仅 upsert 共享 `FeedSource`，不自动创建订阅）；`GET/POST /api/v1/subscriptions`、`PATCH/DELETE /api/v1/subscriptions/{id}`、`POST /api/v1/subscriptions/bulk`（逐项独立事务、部分成功回执）、`GET /api/v1/subscriptions/{id}/status`（轮询信息与共享源条目数）。所有订阅读写按会话用户隔离，他人资源返回 404。
- 阶段 3 后端：新增 `V3__quartz_schema.sql`（独立 `quartz` schema 的 Quartz JDBC 表与中文注释）与 Spring Quartz JDBC 配置（`initialize-schema=never`、`tablePrefix=quartz.qrtz_`、单实例非集群）；`SourcePollJob` 固定间隔调用 `FeedPollService.pollDueSources()`，按条件更新租约领取到期 `ACTIVE` 源、在事务外执行受限条件请求、写入 `feed_entry` 与 `poll_run`、单源失败隔离并指数退避加抖动、永久错误标记源 `INVALID`、回收过期租约。`RomeFeedParser` 解析条目字段，`FeedEntryNormalizer` 生成带 `v1:` 前缀的去重键并以 `(feed_source_id, dedupe_key)` 幂等入库。实现 `POST /api/v1/subscriptions/{id}/refresh`：按当前用户校验订阅归属后同步执行一次受限轮询并返回结果摘要；源非 `ACTIVE` 409 `FEED_SOURCE_UNAVAILABLE`，租约占用 409 `FEED_POLL_IN_PROGRESS`。`polling.enabled=false` 可关闭自动任务而保留手动刷新。
- 测试：仓库集成测试通过 Zonky `embedded-postgres` 启动临时 PostgreSQL 17.12.0，实例进程无需本机 Docker 或已安装的 PostgreSQL；登录邮件测试使用 GreenMail 2.1.18 动态端口本地 SMTP sink；阶段 2/3 集成测试使用假抓取器/DNS 解析器避免外网依赖；`QuartzSchedulingIntegrationTest` 使用独立嵌入式 PostgreSQL 实例验证启用自动轮询时的 Quartz 表持久化，并断言默认关闭自动投递时不注册其作业；`DeliveryQuartzSchedulingIntegrationTest` 使用独立嵌入式 PostgreSQL 实例验证显式启用自动投递时的持久化注册；`DeliveryAutomation*IntegrationTest` 覆盖自动窗口游标、misfire 补跑、可选自动发送（默认关闭，发送测试使用 mock `MailSender`）与暂停门控；`DeliverySafety*IntegrationTest`/`RecoveryIntegrationTest` 覆盖安全门控 API、独立嵌入式 PostgreSQL 的标记初始化/疑似备份恢复检测与恢复扫描（不调用外部 SMTP）；前端使用 Vitest + Testing Library + jsdom。
- 阶段 4.1/4.2 后端：`GET /api/v1/entries/{id}` 返回条目元数据、收藏标记、正文状态与 `READY` 净化正文；`POST /api/v1/entries/{id}/content/retry` 异步重置正文重试；`GET /api/v1/entries` 按当前用户订阅来源分页（`limit` + opaque cursor），支持 `feedSourceId`、`from`/`to`、`favorite`、`query`（标题/作者/摘要/`READY` 正文纯文本，参数化 `ILIKE` 并转义通配符）；`PUT/DELETE /api/v1/entries/{id}/favorite` 幂等收藏/取消收藏；`GET /api/v1/favorites` 按收藏时间倒序分页。条目详情/重试/收藏写入均按用户可见性（订阅或已有收藏）授权，未知或不可见统一 404 `ENTRY_NOT_FOUND`。阶段 4.3 新增 `GET/POST /api/v1/filter-rules`、`PATCH/DELETE /api/v1/filter-rules/{id}` 与 `POST /api/v1/filter-rules/preview`：规则读写按当前用户隔离，字段支持 `TITLE`/`AUTHOR`/`SUMMARY`/`BODY`，操作符仅开放 `CONTAINS`/`NOT_CONTAINS`/`EQUALS`（大小写不敏感，`REGEX` 明确拒绝）；支持可选订阅作用域、启停、position 排序与显式清除作用域；预览按生效时间取近期订阅可见条目并只读取 `READY` 正文纯文本，不落库；删除订阅时由 Java 业务层在同一事务内通过 `SubscriptionDeletionHandler` 清理限定到该订阅的规则后再删除订阅，不使用数据库外键级联删除（无新增迁移）。
- 阶段 5.1 后端：`GET/PUT /api/v1/delivery-plan` 保存/读取每用户唯一投递计划（Kindle 邮箱、IANA 时区、本地时间、白名单 `scheduleConfig.windowPolicy=DAILY_V1`、启停），每次保存递增 `plan_version`，API 只返回脱敏邮箱；`POST /api/v1/delivery/preview` 按版本化每日窗口规则 `DAILY_V1` 只读计算窗口候选，只取当前用户启用订阅来源条目，复用过滤规则评估排除并返回 `FULL_TEXT`/`SUMMARY` 内容来源、字符数、UTF-8 字节估算与截断/超限汇总，不写库、不发送邮件。新增 `delivery.*` 配置项与启动范围校验。
- 阶段 5.2 后端：`POST /api/v1/delivery/batches`（`Idempotency-Key` UUID 手动幂等，201/200）、`GET /api/v1/delivery/batches`（`(created_at DESC, id DESC)` opaque 游标分页）、`GET /api/v1/delivery/batches/{id}`、`POST /api/v1/delivery/batches/{id}/cancel`；批次与不可变 `delivery_batch_item` 快照同事务写入，候选/规则/内容来源复用 5.1 预览语义，迁移 `V4` 增加 `content_source`；自动批次按 `(user_id, window_start, window_end, plan_version)` 唯一；构建租约领取/续租/完成/失败与取消使用条件更新、行锁/`SKIP LOCKED`，无数据库级联删除；新增 `delivery.batch-page-size-default/max` 与 `delivery.build-lease-duration` 配置校验。仍不发送邮件、不生成 EPUB。
- 阶段 5.3 后端：新增 `epub` 模块以 JDK `java.util.zip` + StAX 自行生成确定性 EPUB 3（`mimetype` 首项 STORED、`META-INF/container.xml`、EPUB 3.0 OPF、nav、CSS、确定性 PNG 封面（模板 `v5` 起 1200x1600，模板 `v6` 修复列表直接子元素结构）、封面 XHTML 与按快照 `ordinal` 排版的章节；`FULL_TEXT` 再按 allowlist 净化、`SUMMARY` 安全纯文本回退、空标题回退、分章与 ZIP/大小限制错误码）；`DeliveryBatchBuildService.buildNext` 在租约内生成、续租、原子写入受控 artifact 目录并条件 `markReady` 记录文件名/SHA-256/大小/生成器版本/模板版本/相对存储位置，失败/取消/租约丢失清理本次产物并记录稳定错误码；`GET /api/v1/delivery/batches/{id}/download` 按当前用户授权并校验 artifact 大小与 SHA-256（404/409/410 语义、`application/epub+zip`、`Cache-Control: private, no-store`、安全 `Content-Disposition`）；迁移 `V5` 增加 `epub_size_bytes`/`epub_generator_version`/`epub_template_version`；新增 `delivery.artifact-directory`、`epub.max-chapter-chars`、`epub.max-zip-entries` 配置；EPUBCheck `5.4.0` 仅作为 test/验收依赖。仍不发送邮件，尚无公开构建端点或自动构建任务。
- 阶段 6 后端：`POST /api/v1/delivery/batches/{id}/send`（当前用户有效会话 + CSRF，可选 `{"confirmResend":true}`）仅对 `READY` 批次直接发送：事务内登记 `delivery_attempt`（`CREATED→SENDING`、`attempt_no` 递增、`recipient_hash` 为规范化 Kindle 邮箱 UTF-8 的 SHA-256）并写入发送租约（复用 `delivery_batch.lease_owner`/`lease_until`，`delivery.send-lease-duration` 默认 2m、10s–1h，不新增迁移）；事务外复核 EPUB 元数据/大小/SHA-256，缺失或篡改记 `DELIVERY_EPUB_UNAVAILABLE` 且不调用 `MailSender`；使用 UTF-8 纯文本正文与 `application/epub+zip` MIME 附件调用 `SmtpMailSender`，成功记 `ACCEPTED`/`SENT`/`sent_at` 与可选 Message-ID，明确失败记 `REJECTED`/`FAILED`，超时/断连/未知异常记 `UNKNOWN`/`UNCERTAIN` 并返回 200 批次详情；活跃 `SENDING` 租约 409、过期/缺失租约核对为 `UNCERTAIN`（`SMTP_RESULT_UNKNOWN`）且不自动重发；`SENT`/`FAILED`/`UNCERTAIN` 必须 `confirmResend=true` 克隆原不可变快照创建带 `resent_from_batch_id` 的新 `MANUAL`/`PLANNED` 批次（201）并同步构建/发送，原批次状态不变；`SmtpMailSender` 拒绝头字段 CR/LF/控制字符、附件安全文件名/MIME 校验、异常仅保留稳定错误码且 API/错误/日志不泄露完整邮箱、正文、附件字节、artifact 路径或 SMTP secret。测试使用 mock `MailSender` 与动态端口本地 GreenMail SMTP sink，不访问外部 SMTP/Kindle；Quartz 自动调度/自动发送、自动重试与真实设备验收留待阶段 7/实机。
- 阶段 7.1 后端（自动投递计划调度薄片，默认关闭）：新增 `delivery.automation.*`（`DELIVERY_AUTOMATION_ENABLED` 默认 `false`，`DELIVERY_AUTOMATION_AUTO_SEND_ENABLED` 默认 `false` 且要求调度启用；间隔 10s–24h、初始延迟 0–1h、计划/构建/发送批量上限）与启动校验；迁移 `V6` 为 `delivery_plan` 增加 `next_window_start`/`next_window_end` 游标、CHECK、部分索引并新建 `delivery_schedule_run`（`BATCH_CREATED`/`BATCH_EXISTING`/`WINDOW_EMPTY`、唯一键、NO ACTION 外键、中文注释）；`DeliveryScheduleConfiguration` 仅在显式启用时注册 Quartz 作业 `delivery/delivery-plan-job` 与触发器（misfire `NEXT_WITH_REMAINING_COUNT`），`DeliveryPlanJob` 仅调用 `DeliveryAutomationService.runDue()`；服务按持久游标在事务内每计划每轮推进一个窗口，保留原窗口补处理 misfire/关机窗口（空窗口显式记录），按有界批量调用既有构建并在显式开启自动发送时仅发送计划启用的 `SCHEDULED/READY` 批次，`UNCERTAIN`/终态不自动重发、暂停计划不发送；不新增公开 API/数据库级联删除，日志不含邮箱/正文/artifact 路径/secret。测试使用嵌入式 PostgreSQL 17.12.0 与 mock `MailSender`，不访问外部 SMTP。
- 阶段 7.2 后端（恢复作业与备份恢复安全门控）：新增 `delivery.safety.instance-marker-file`（`DELIVERY_SAFETY_INSTANCE_MARKER_FILE`，默认 `data/runtime/instance-token`，Compose 位于 `app_data` 卷 `/var/lib/open-kindle-rss/runtime/instance-token`）与 `operations.recovery.*`（`OPERATIONS_RECOVERY_ENABLED` 默认 `true`，间隔默认 `5m` 10s–24h、首次延迟 `30s` 0–1h、批量上限 `100` 1–1000）及启动校验；迁移 `V7` 创建 `runtime_instance_state`（随机实例令牌）、`delivery_safety_state`（默认暂停 `INITIAL_SAFE_DEFAULT`）与 `delivery_safety_event`（初始 `INITIAL_PAUSED`、`BACKUP_RESTORE_DETECTED`、`MANUAL_PAUSE`、`MANUAL_RESUME` 及积压计数快照，CHECK、NO ACTION 外键、索引与中文注释）；`DeliverySafetyService.verifyInstanceMarker()` 启动时比对数据库令牌与本地标记文件，缺失/损坏/不一致判定疑似备份恢复并暂停/轮换/重写，日志不输出令牌；`RecoveryStartupRunner` 启动时先核对标记再执行一次恢复扫描（异常隔离）；`RecoveryScheduleConfiguration` 默认注册 Quartz 持久化 `operations/recovery-job`/`recovery-trigger`（`NEXT_WITH_REMAINING_COUNT`，`@DisallowConcurrentExecution`），`RecoveryService` 报告过期 `POLLING`/`FETCHING`/`BUILDING` 租约并将有界过期/缺失 `SENDING` 批次保守核对为 `UNCERTAIN`（不调用 `MailSender`、不自动重发）；持久门控暂停时自动计划扫描/构建/发送跳过，手动端点不受影响；`OperationsController` 暴露受认证/CSRF 保护的 `GET /api/v1/operations/delivery-safety`、`POST /api/v1/operations/delivery-safety/pause`、`POST /api/v1/operations/delivery-safety/resume`（必须 `confirmBacklogReviewed=true` 且无 `SENDING` 批次）与 `POST /api/v1/operations/recovery/run`；OpenAPI 快照更新为 8 标签/30 路径/37 操作/61 schema。测试使用嵌入式 PostgreSQL 17.12.0 与独立临时标记文件，不访问外部 SMTP。
- 阶段 7.3 后端（数据与 EPUB artifact 清理 dry-run / 保留策略，OPS-03）：新增 `operations.cleanup.*`（`OPERATIONS_CLEANUP_ENABLED` 默认 `false`、`SCHEDULE_INTERVAL` 默认 `24h` 范围 1h–7d、`INITIAL_DELAY` 默认 `1m` 范围 0–1h、`BATCH_SIZE` 默认 `100` 范围 1–1000，独立保留期 `RETENTION_LOGIN_TOKENS`/`SESSIONS`/`POLL_RUNS` 默认 `30d`、`ARTICLE_CONTENTS` 默认 `180d`、`FEED_ENTRIES` 默认 `365d`、`ARTIFACTS` 默认 `90d`，范围均 1h–3650d）及启动校验；迁移 `V8` 为 `delivery_batch` 增加可空 `artifact_purged_at` 与 CHECK（仅终态且 `artifact_location IS NULL`），新建 `cleanup_run` 审计表（模式/触发/可空操作者 NO ACTION 外键/批量/起止/六类候选与受影响计数/失败数，CHECK 保证 dry-run 受影响为 0、受影响不超过候选、操作者与触发一致、周期仅 dry-run，带索引与中文注释）；`OperationsCleanupService` 按登录令牌→会话→已完成轮询→正文载荷→Feed 条目→终态 artifact 顺序通过各模块 application 端口有界清理并隔离异常；正文仅清空超期 `READY`/`UNAVAILABLE` 载荷并置 `UNAVAILABLE`/`CONTENT_RETENTION_EXPIRED`、清 `content_hash`，跳过收藏与 `PLANNED`/`BUILDING`/`READY`/`SENDING`/`UNCERTAIN` 批次引用；条目跳过收藏、任何 `delivery_batch_item` 引用与非终态正文，并在同一事务先删正文再删条目；artifact 仅处理终态批次，调用 `EpubArtifactStore.deleteIfPresent` 幂等安全删除受控目录普通文件（拒绝越界/符号链接/目录/I/O 失败），成功后才 `markArtifactPurged` 清 `artifact_location` 并写 `artifact_purged_at`；`CleanupJob`（`@DisallowConcurrentExecution`）仅在 `operations.cleanup.enabled=true` 时注册持久化 `operations/cleanup-job`/`cleanup-trigger`（组 `operations`，`NEXT_WITH_REMAINING_COUNT`），且只做 dry-run 并写审计；`OperationsController` 新增受认证/CSRF 保护的 `POST /api/v1/operations/cleanup/dry-run`（列出六类候选总数/最多 `batch-size` 个 UUID/截断标志，不改数据）与 `POST /api/v1/operations/cleanup/apply`（必须显式 `{"confirmApply":true}`，否则 409 `CLEANUP_CONFIRMATION_REQUIRED`）；响应/审计/日志不含邮箱、token、正文或 artifact 路径；OpenAPI 契约快照更新为 8 标签/32 路径/39 操作/64 schema。测试使用嵌入式 PostgreSQL 17.12.0、临时 artifact 目录与 MockMvc，不访问外部 SMTP。
- 阶段 7.4 后端（运维状态与指标摘要）：受会话保护的只读 `GET /api/v1/operations/status`，由 `OperationsStatusService` 聚合 `QuartzSchedulerStatusReader` 的调度器运行/作业与触发器计数/最早下一触发时间、自动轮询/正文抓取/自动投递/自动发送/恢复/清理配置开关、`FeedSourcePollStore.statusSummary`（来源/轮询状态/失败来源/过期轮询租约计数）、`ArticleContentStore.statusSummary`（正文各状态/过期抓取租约计数）、`DeliverySafetyService.statusForUser`（门控与当前会话用户批次计数）、`SmtpMailConfigurationStatusProvider`（主机与非占位发件地址布尔值，不连接/不返回值）、`FileStoreStorageStatusReader`（artifact/系统临时目录所在卷可用与总字节，不创建目录/不返回路径）以及 `JdbcCleanupAuditStore.findLatest()`（最近一次 `cleanup_run` 摘要）；只返回计数/枚举/时间/布尔，不含邮箱、正文、令牌、凭据、Feed URL 或路径；调度器与容量探测异常安全降级；无新配置/迁移；OpenAPI 与快照更新为 8 标签/33 路径/40 操作/73 schema。测试使用嵌入式 PostgreSQL 17.12.0、MockMvc 与单元测试，不访问外部 SMTP。
- 阶段 7.5 后端（跨窗口积压限速与人工释放，AC-11/OPS-02/AC-08/SEC-01/SEC-04）：新增 `delivery.automation.max-backlog-windows`（`DELIVERY_AUTOMATION_MAX_BACKLOG_WINDOWS`，默认 `3`，范围 `1`–`365`，启动校验）；`DeliveryWindowPolicy.countDueWindows` 按计划时区统计到期未处理窗口；`DeliveryAutomationService` 在到期窗口数超过阈值且当前窗口终点未被 `backlog_released_through` 覆盖时调用 `DeliveryPlanStore.markBacklogHold` 挂起计划并保留原窗口（不创建批次/不写 `delivery_schedule_run`/不跳过/不占后续扫描，日志 `decision=BACKLOG_HOLD`），`findDueSchedules` 排除已挂起计划，`DeliveryAutomationRunResult` 增加 `heldBacklogPlans`（保留旧 8 参兼容构造器）；迁移 `V9` 为 `delivery_plan` 增加可空 `backlog_hold_since`/`backlog_released_through` 与 CHECK（启用且有游标时才可设置），新建 `delivery_backlog_release` 审计表（7 列、`plan_version > 0`/`pending_windows > 0` CHECK、两个用户外键 NO ACTION、索引 `(user_id, released_at DESC)`、中文注释）；仅改邮箱等非调度字段保留积压状态，禁用/重新启用/规则变更清空，`advanceSchedule` 推进越过释放水位时清除该水位；`DeliveryBacklogService` 提供只读状态与事务内锁计划的释放（未确认 409 `DELIVERY_BACKLOG_CONFIRMATION_REQUIRED`，未配置计划 404 `DELIVERY_PLAN_NOT_FOUND`，未挂起幂等不写审计，实际释放写水位/清挂起/追加 `DeliveryBacklogRelease` 审计）；`OperationsController` 新增受会话保护的 `GET /api/v1/operations/delivery-backlog` 与受会话+CSRF 保护的 `POST /api/v1/operations/delivery-backlog/release`（`{"confirmBacklogReviewed":true}`），释放不解除实例级安全门控、不发送/重发批次；OpenAPI 与快照更新为 8 标签/35 路径/42 操作/75 schema。测试使用嵌入式 PostgreSQL 17.12.0、MockMvc 与 mock `MailSender`，不访问外部 SMTP。
- 阶段 7.7 后端（受控遗留临时文件清理，OPS-03/AC-12/SEC-01/SEC-04）：新增 `operations.cleanup.retention.temp-files`（`OPERATIONS_CLEANUP_RETENTION_TEMP_FILES`，默认 `1d`，范围 `1h`–`3650d`，启动校验），按代码实现修正范围为受控 artifact 根下 UUID 批次目录 `.tmp-*.epub` 与实例标记同目录 `instance-token-*.tmp`（现有抓取在内存处理、无抓取临时目录）；新增 `delivery.application.TempFileCleanupStore`/`TempFileCleanupCandidate` 与 `delivery.adapter.storage.FilesystemTempFileCleanupStore`，仅识别受控非符号链接目录中匹配命名的普通非符号链接文件且 mtime 早于 cutoff，不递归、不跟随符号链接、不删除目录/非匹配文件，候选 ID 由受控相对位置确定性派生为不透明 UUID、`toString()` 脱敏；`OperationsCleanupService` 在终态 artifact 后追加 `tempFiles` 类别（dry-run 只读统计/列候选、apply 逐项重校验删除、缺失幂等成功、单项异常计入 `failures`），`CleanupRunReport` 增加 `tempFiles`，`JdbcCleanupAuditStore` 读写 22 列并汇总新两列；迁移 `V11__cleanup_temp_file_audit.sql` 为 `cleanup_run` 增加 `temp_file_candidates`/`temp_file_affected`（先 `DEFAULT 0` 后移除、重建非负/受影响不超过候选/dry-run 零受影响三个 CHECK、中文注释）；响应/审计/日志不输出路径或文件名；`OperationsController` Swagger 描述与 OpenAPI 快照同步（8 标签/37 路径/44 操作/78 schema）；前端按用户要求未修改。
- 阶段 7.6 后端（用户隐私删除，OPS-02/OPS-03/AC-11/SEC-01/SEC-04）：`OperationsController` 新增受会话保护的只读 `GET /api/v1/operations/privacy/deletion-preview`（无需 CSRF，仅返回当前用户登录令牌/会话/订阅与分组/过滤规则/收藏/投递计划/批次/条目快照/尝试/自动调度记录/积压释放审计、将解除的跨用户重发关联与 artifact 文件计数，不含邮箱/姓名/正文/令牌/路径，不修改数据或文件）与受会话+CSRF 保护的 `POST /api/v1/operations/privacy/delete`（必须显式 `{"confirmDelete":true}`，否则 409 `PRIVACY_DELETION_CONFIRMATION_REQUIRED`）；`UserPrivacyDeletionService` 在单事务内先按计划→批次行锁并核对无 `BUILDING`/`SENDING` 批次（否则 409 `PRIVACY_DELETION_IN_PROGRESS`），再悲观锁定 `ACTIVE` 用户行，先对全部受控 artifact 位置调用 `EpubArtifactStore.isDeletable` 只读预检（任一不安全返回 409 `PRIVACY_DELETION_ARTIFACT_FAILED` 且不改数据/文件），全部通过后删除文件并按过滤规则→收藏→订阅→分组→投递数据→登录令牌→会话顺序显式删除（不使用数据库级联删除）；其中解除他人批次指向本人批次的 `resent_from_batch_id` 并记录计数，删除 `delivery_schedule_run`（本人或引用本人批次）与 `delivery_backlog_release`（`user_id` 或 `actor_user_id` 为本人）；`app_user` 不物理删除而是不可逆匿名停用墓碑（清空展示名、邮箱改为 `deleted+<uuid>@deleted.invalid`、状态 `DISABLED`、保留 UUID 行维持实例级审计 NO ACTION 外键）；共享 FeedSource/FeedEntry/正文与他人数据不变，当前会话失效，原邮箱再次 magic link 统一 202 不恢复旧账号；迁移 `V10__privacy_deletion_audit.sql` 新建 `privacy_deletion_audit`（17 列：id/user_id 唯一/deleted_at + 14 项非负计数含 `delivery_resend_links_unlinked`，NO ACTION 外键、CHECK、`deleted_at DESC` 索引、中文注释），响应/日志/审计仅含计数；若 artifact 只读预检通过后在极端删除 I/O 失败，数据库回滚但已删文件不自动恢复；OpenAPI 与快照更新为 8 标签/37 路径/44 操作/78 schema。测试使用嵌入式 PostgreSQL 17.12.0、临时 artifact 目录与 MockMvc，不访问外部 SMTP。
- 跨阶段任务 OpenAPI 3/Swagger UI（2026-12-27）：`springdoc-openapi-starter-webmvc-ui 2.10.3` 从控制器/DTO 生成 OpenAPI 3.1.0 描述；默认 `OPENAPI_ENABLED=false` 不挂载，显式启用后文档/配置/UI 重定向/资源位于 `/api/v1/` 下且允许匿名只读查看（默认 `GET /api/v1/openapi`、`GET /api/v1/openapi.yaml`、`GET /api/v1/openapi/swagger-config`、`GET /api/v1/swagger-ui.html`、`/api/v1/swagger-ui/**`；按用户要求查看文档无需登录），业务 API 仍由 `AuthInterceptor`/CSRF 保护；用 `spring.web.resources.add-mappings=false` 关闭 `/webjars/**`、`/swagger-ui/**`、`/v3/api-docs` 等默认公开路径；`openapi.api-docs-path`/`openapi.swagger-ui-path` 启动校验安全路径，且 `springdoc.*` 必须与 `openapi.*` 开关/路径一致，拒绝独立 `SPRINGDOC_*` 绕过。契约安全方案为 `okr_session` Cookie (`cookieSession`)，业务受保护操作声明会话要求，受保护写操作与 `logout` 声明 `X-CSRF-Token` 头（`logout` 可选），公开 `magic-link`/`verify` 不声明；内部 `session` 参数与 `AuthenticatedSession`/`UserAccount` schema 不进入契约。全部控制器使用 `@Tag`/`@Operation`/`@Parameter` 标注中文分组、唯一 `operationId`、摘要、说明与参数说明，全部 API 请求/响应模型及字段使用 `@Schema` 描述并拆分重名请求模型 schema（`FilterRule*`、`Subscription*`、`DeliveryPreviewRequest`）。版本化快照 `docs/openapi/open-kindle-rss-v1.json` 由 `OpenApiIntegrationTest` 比对并断言操作/模型说明完整，`OpenApiCustomPathIntegrationTest`/`OpenApiDisabledIntegrationTest`/`OpenApiPropertiesTest`/`OpenApiSpringdocAlignmentConfigurationTest` 覆盖自定义路径、默认关闭、路径校验和启动一致性；无数据库迁移，前端不变。
- 阶段 7.8 后端（最近备份时间/过期可见性，OPS-04/SEC-04）：新增 `operations.backup.*`（`OPERATIONS_BACKUP_STATUS_FILE` 默认 `data/runtime/last-backup-at`，Compose 为 `app_data` 卷内 `/var/lib/open-kindle-rss/runtime/last-backup-at`；`OPERATIONS_BACKUP_MAX_AGE` 默认 `7d`，范围 `1h`–`365d`，启动校验路径与范围）；应用不执行备份，`operations.adapter.storage.FileBackupStatusReader` 实现 `operations.application.BackupStatusReader`，仅只读解析外部备份流程原子写入的单行 UTC ISO-8601 时间戳状态文件（`NOFOLLOW_LINKS` 普通文件、UTF-8 1–64 字节、无多行、不晚于当前时刻），缺失/不可读/目录/符号链接/非法/超长/未来时间降级为不可用且过期，不伪造时间、不创建或修改文件、不返回路径，异常日志只记异常类名；`OperationsStatusService` 新增 `backup` 摘要（`BackupStatusSummary`：`available`/`lastBackupAt`/`ageSeconds`/`maxAgeSeconds`/`overdue`），`OperationsStatus`/`OperationsController` Swagger 与 OpenAPI 快照同步为 8 标签/37 路径/44 操作/79 schema；新增 `OperationsBackupPropertiesTest`（3 项）、`FileBackupStatusReaderTest`（4 项）并扩展 `OperationsStatusIntegrationTest`（共 3 项）与测试基类独立临时状态文件；无新迁移/API 路径/错误码，前端按用户要求未修改，全量 316 项测试通过。
- 阶段 7.9 后端（脱敏运维诊断摘要，OPS-04/AC-11/SEC-04）：`OperationsController` 新增受会话保护、只读的 `GET /api/v1/operations/diagnostics`，由 `OperationsDiagnosticsService` 聚合 `BuildApplicationInfoProvider`（`spring-boot-maven-plugin` `build-info` 生成 `BuildProperties`，回退 JAR manifest 版本，否则 `unknown`）、`JdbcDatabaseStatusReader`（仅 JDBC metadata 产品名/版本）、`FlywayMigrationStatusReader`（仅版本化迁移当前版本/已应用数/待应用数/是否最新）、`ActuatorHealthStatusReader`（仅 liveness/readiness 探针状态码，不读取聚合健康）及既有 `OperationsStatusService`；各观测点独立隔离异常并安全降级，日志仅记异常类名，不返回邮箱/正文/token/凭据/连接串/路径/异常消息，不触发抓取/邮件/清理或状态写入；无新迁移/配置/错误码，OpenAPI 快照同步为 8 标签/38 路径/45 操作/84 schema；新增 `JdbcDatabaseStatusReaderTest`（2 项）、`FlywayMigrationStatusReaderTest`（2 项）、`ActuatorHealthStatusReaderTest`（2 项）、`OperationsDiagnosticsServiceTest`（1 项）、`OperationsDiagnosticsIntegrationTest`（1 项）并扩展 `OpenApiIntegrationTest`；全量 324 项测试通过。当前仅交付摘要 API，ZIP 诊断包下载、错误码样例与配置存在性布尔导出未实现。
- 正文图片与批次图片快照（2027-01-01 后端扩展，本项目候选，非原版事实）：迁移 `V12__article_and_batch_images.sql` 新增 `article_image`（条目内去重 URL、JPEG/PNG、SHA-256、宽高/字节/载荷 CHECK、NO ACTION 外键、中文注释）与 `delivery_batch_item_image`（批次条目不可变图片快照、NO ACTION 外键、中文注释）；`ContentFetchProperties` 增加 `content.fetch.images-enabled`（默认 `true`）与 `max-images-per-article`（8，1–50）、`max-image-bytes`（2 MiB，1024–2097152）、`max-total-image-bytes-per-article`（6 MiB，≥单图且≤64 MiB）、`max-image-pixels`（16,000,000，1–100,000,000）并启动校验；`ArticleContentService`（`processor_version=v2`）从净化 HTML 按序提取绝对 HTTP(S) `<img src>`，逐张调用 `SafeArticleImageFetcher` 委托 `FeedFetcher`/`SafeFeedFetcher` 复用 SSRF/DNS/重定向/TLS/超时/响应体限制，仅接受 `image/jpeg`/`image/png` 且实际格式相符，先读宽高拒绝超像素再内存重编码去元数据，按重编码字节 SHA-256 命名，单张/单篇上限截断且单张失败不影响文章 `READY`；`JdbcArticleContentStore.markReady` 同事务替换写入图片，手动重试/正文清理/条目删除同步删图；批次创建仅复制 `FULL_TEXT` 条目图片快照、重发克隆快照、隐私删除先删本人批次图片并保留共享 `article_image`；`DefaultEpubGenerator` 模板版本提升为 `v7`，只读快照按哈希去重写入 `EPUB/images/<hash>.<jpg|png>` 并登记 manifest，`EpubHtmlRenderer` 按原始 URL 精确映射本地路径、缺失/失败输出占位，`EpubValidator` 拒绝远程/越界/未登记或哈希/MIME 冲突引用，生成保持确定性字节，旧 `v1`–`v6` 产物不自动重建；新增单元与集成测试并更新全部测试清理顺序与迁移版本断言；全量 337 项测试通过（2027-01-01T11:36:18+08:00，`BUILD SUCCESS`）；真实公网图片抓取、真实 `v7` 含图片批次生成与真实 SMTP 发送已执行，2027-01-01 用户目标 Kindle 实机确认图片正常加载、清晰度可以、排版正常。
- 前端：Vite + React + TypeScript + Ant Design 单页 SPA（「纸张与墨绿」设计系统，不另建管理应用）；`/login` 请求 magic link，`/auth/verify` 校验一次性 token 并立即从地址栏清除参数，受保护路由含 `/` 文章库、`/subscriptions` 订阅管理、`/delivery` 投递与批次、`/rules` 过滤规则、`/settings` 系统设置；写操作沿用会话 Cookie 与 `X-CSRF-Token`，保留 401 跳登录、`Retry-After` 与会话过期事件；顶栏显示用户邮箱并提供登出。页面组件测试全部 mock `fetch`，真实浏览器 E2E、真实后端联调与容器验证未执行。
- Compose 基线：仓库根目录 `compose.yaml`、`open-kindle-rss-backend/Dockerfile`、`open-kindle-rss-frontend/Dockerfile` 与 `nginx.conf` 已提供 `web + app + db` 三容器结构和非 root 运行配置，`app` 注入 `DELIVERY_ARTIFACT_DIR=/var/lib/open-kindle-rss/epubs` 并使用 `app_data` 卷；本机无 Docker，尚未实际构建或启动验证。
- 尚未实现或未验证：前端真实浏览器 E2E 与真实后端联调、自动重试策略与真实备份副本过期策略、真实 NAS 部署验证；其他领域模块的 JPA 映射；2026-12-31 已用真实 `https://www.tmtpost.com/rss.xml` 验证 19 篇抓取/正文/EPUB 与真实外部 SMTP 接受（并修复响应 `charset` 丢失与模板 `v6` 列表结构缺陷），2027-01-01 已加入正文图片内嵌（模板 `v7`、迁移 `V12`），真实 `v7` 含图片批次已发送并由用户目标 Kindle 实机确认图片正常加载、清晰度可以、排版正常，但真实 19 篇 `v5`/`v6` 的 Kindle 设备确认、真实条件请求、真实进程重启/Quartz misfire 故障注入、真实备份恢复演练尚未执行；本机无 Docker 导致容器/Compose 验证阻塞；原版 V-01 至 V-10 仍 TBD。

## 环境要求

- JDK 25（构建与运行基线；`.java-version` 已声明，`pom.xml` 使用 `--release 25`）
- Node.js 22+（当前开发机使用 Node 26 验证）
- npm 10+
- 仅运行应用时需要可访问的 PostgreSQL 17；`./mvnw test` 使用嵌入式 PostgreSQL 17
- 后端构建使用仓库内 Maven Wrapper，不要求全局 Maven

macOS 上如安装了多个 JDK，构建前显式指定：

```bash
export JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home
```

嵌入式 PostgreSQL 测试二进制通过 Maven profile 按平台选择，当前覆盖 Linux x86_64/ARM64 与 macOS x86_64/ARM64。

## 后端

```bash
cd open-kindle-rss-backend
./mvnw test
./mvnw verify
```

启动应用前需准备 PostgreSQL 17 数据库和用户。默认连接：

```text
SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:5432/open_kindle_rss
SPRING_DATASOURCE_USERNAME=open_kindle_rss
SPRING_DATASOURCE_PASSWORD=
```

可通过环境变量覆盖 URL、用户名、密码及连接池上限/空闲数（`DB_POOL_MAX_SIZE`、`DB_POOL_MIN_IDLE`）。不得把真实 secret 写入仓库。

```bash
./mvnw spring-boot:run
```

启动时 Flyway 执行 `src/main/resources/db/migration` 下的版本迁移，Hibernate 只校验实体与表结构是否一致，不自动建表或改表。默认监听 `http://127.0.0.1:8080`。健康端点：

- `GET /actuator/health/liveness`：进程存活状态
- `GET /actuator/health/readiness`：包含 `readinessState` 与数据库连接检查 `db`
- `/actuator/health` 不返回组件细节，其他 Actuator 端点不暴露
- 数据库不可用或迁移失败时应用不会启动，readiness 也不会返回 `UP`

## 前端

```bash
cd open-kindle-rss-frontend
npm install
npm run dev
```

默认监听 `http://127.0.0.1:5173`，并把 `/api` 与 `/actuator` 代理到 `http://127.0.0.1:8080`。后端地址可通过 `BACKEND_URL` 覆盖：

```bash
BACKEND_URL=http://127.0.0.1:8080 npm run dev
```

构建、静态检查与测试：

```bash
npm run lint
npm run test
npm run build
```

前端路由：`/login`（请求登录邮件）、`/auth/verify?token=...`（校验后立即清除地址栏 token 并跳转 `/`）、`/`（受保护的 readiness/当前会话页面；未登录或收到 401 时跳转 `/login`）。开发模式通过 Vite 代理访问后端并附加 `Referrer-Policy: no-referrer` 等基础安全头；生产静态托管使用 `nginx.conf` 同源代理 `/api` 与健康端点，并附加 CSP 等安全头。浏览器端 CSRF 令牌保存在 `AuthProvider` 内存中，写请求由 `apiRequest` 自动附带 `X-CSRF-Token`。

## 目录与模块边界

```text
open-kindle-rss-backend/src/main/java/com/openkindlerss/
  <module>/domain/      # 纯领域对象与枚举；不得依赖 Spring/ORM/抓取库
  <module>/application/ # 应用服务与跨模块协作接口
  <module>/adapter/     # web、persistence、job 等适配器
  identity/domain/      # EmailAddress、UserAccount、UserStatus、LoginTokenDeliveryStatus
  identity/application/ # MagicLinkService、LoginTokenVerificationService、SessionAuthenticationService、LoginRateLimiter 等
  identity/adapter/persistence/ # 当前 JPA 实体 AppUser/LoginToken/UserSession 与 Spring Data 仓库
  identity/adapter/web/ # AuthController、SessionCookies、AuthInterceptor、CsrfInterceptor/CsrfTokens、IdentityWebConfiguration 等
  catalog/domain/       # FeedSource、FeedSourceStatus、PollStatus、FeedFormat
  catalog/application/  # CatalogService、FeedDiscoveryService、FeedUrlPolicy、PublicAddressPolicy、FeedSourceInfo 等
  catalog/adapter/fetch/ # SafeFeedFetcher、ValidatingDnsResolver、SystemHostResolver
  catalog/adapter/feed/ # RomeFeedParser、JsoupAlternateFeedDiscoverer
  catalog/adapter/persistence/ # FeedSourceEntity、FeedSourceRepository、JpaFeedSourceStore
  catalog/adapter/web/  # CatalogController（目录列表、手动发现）
  subscription/domain/  # Subscription 快照
  subscription/application/ # SubscriptionService、SubscriptionBulkService、SubscriptionStore、视图模型
  subscription/adapter/persistence/ # SubscriptionEntity、SubscriptionRepository、JpaSubscriptionStore
  subscription/adapter/web/ # SubscriptionController
  mail/application/     # MailSender 端口与 MailMessage
  mail/adapter/smtp/    # SmtpMailSender（Spring Mail）
  common/web/           # 统一 API 错误响应、请求关联 ID 过滤器、安全响应头过滤器
  config/               # 跨模块基础配置（AppProperties、RateLimitProperties、FeedFetchProperties、CatalogProperties、OpenApiProperties、Clock、secret 文件注入）
open-kindle-rss-backend/src/main/resources/
  application.yml       # 数据源、JPA、Flyway、Actuator 运行配置
  db/migration/         # 纯 SQL Flyway 版本迁移
open-kindle-rss-frontend/src/
  api/                  # HTTP 访问封装与统一错误解析/CSRF 头
  auth/                 # AuthProvider、RequireAuth 与认证上下文
  components/           # 跨页面展示组件（布局与登出）
  pages/                # 路由页面（登录、验证、受保护状态页、404）
  test/                 # Vitest/jsdom 测试环境准备
```

后端保持一个 Maven 模块，模块之间只通过 `application` 应用服务接口协作；模块仅使用 `domain`、`application`、`adapter` 分层包，依赖方向为 `adapter → application → domain`。`ModuleArchitectureTest`（ArchUnit）已固化这些规则并随 `./mvnw test` 运行：禁止跨模块循环、禁止跨模块访问 `domain`/`adapter`、禁止 `domain` 依赖框架或 ORM、`config`/`common` 不得反向依赖业务模块，顶层业务包只允许文档定义的模块。跨模块不做 JPA 关联遍历；并发敏感的租约/`SKIP LOCKED`/批量更新使用 `JdbcTemplate` 显式 SQL。前端不直接访问数据库或第三方 feed，所有授权由后端执行。

## 配置与 secret

仓库只提交示例配置。实际 `.env`、`.env.*`（`.env.example` 除外）、`secrets/`、抓取产物和构建输出不得提交；secret 只从环境变量或 `_FILE` 挂载读取，具体规则见 `docs/12-configuration-security.md`。

数据库密码二选一：

```bash
# 直接环境变量（不要把真实值写入仓库）
SPRING_DATASOURCE_PASSWORD='...'

# 或 secret 文件，应用启动时按白名单读取
SPRING_DATASOURCE_PASSWORD_FILE=/run/secrets/db_password
```

`_FILE` 文件需为 UTF-8 普通文件，内容非空且不超过 64 KiB；仅移除末尾 CR/LF，其他空白保留；拒绝示例占位值 `change-me`。错误信息只指出变量名，不打印 secret 内容。当前 `_FILE` 白名单为数据库密码和 `SMTP_PASSWORD_FILE`；`.env` 不会自动加载，需要由 shell 或 Compose 显式注入。

登录与 SMTP 配置示例（详见 `.env.example`）：

```bash
APP_PUBLIC_BASE_URL=http://127.0.0.1:5173
APP_ALLOWED_LOGIN_EMAILS=admin@example.com
APP_LOGIN_TOKEN_TTL=15m
APP_SESSION_TTL=30d
RATE_LIMIT_LOGIN_PER_IP=10
RATE_LIMIT_LOGIN_PER_EMAIL=3
RATE_LIMIT_LOGIN_GLOBAL=100
RATE_LIMIT_LOGIN_WINDOW=15m
SMTP_HOST=127.0.0.1
SMTP_PORT=1025
SMTP_FROM_ADDRESS=no-reply@example.invalid
SMTP_AUTH=false
SMTP_STARTTLS=false
```

`APP_ALLOWED_LOGIN_EMAILS` 为空时不允许任何邮箱请求登录；允许邮箱首次请求会创建 `ACTIVE` 用户，首版没有管理员角色或匿名注册，移除邮箱只阻止新登录而不会立即撤销已有会话（立即撤销需将 `app.app_user.status` 置为 `DISABLED`，详见 docs/11、docs/12）。`SMTP_PASSWORD_FILE` 与 `SMTP_PASSWORD` 二选一，不得同时配置。SMTP 未配置时应用仍可启动，登录请求保持统一响应但 token 投递标记为 `FAILED`。`APP_SESSION_TTL` 控制会话 Cookie 有效期；`APP_PUBLIC_BASE_URL` 使用 `https://` 时 Cookie 自动带 `Secure`，本地 HTTP 开发地址不带（生产必须使用 HTTPS）。`RATE_LIMIT_LOGIN_*` 控制 magic link 请求限流，计数只保存在当前进程，重启后清空；超限返回 429 与 `Retry-After`。经 Compose nginx 代理时后端看到的是代理容器地址，单 IP 桶会共享；详见 docs/11。

阶段 2 发现与目录配置（默认值为本项目候选配置，均会校验范围）：

```bash
FEED_FETCH_MAX_URL_LENGTH=2048
FEED_FETCH_MAX_RESPONSE_BYTES=2097152
FEED_FETCH_MAX_REDIRECTS=3
FEED_FETCH_CONNECT_TIMEOUT=5s
FEED_FETCH_READ_TIMEOUT=10s
FEED_FETCH_MAX_ALTERNATE_FEEDS=5
FEED_FETCH_USER_AGENT=open-kindle-rss/0.1
CATALOG_PAGE_SIZE_DEFAULT=20
CATALOG_PAGE_SIZE_MAX=100
CATALOG_BULK_MAX=50
```

发现端点会解析 DNS 并在连接时再次校验公网地址，拒绝本机/私网/metadata 与 HTTPS→HTTP 重定向降级；错误响应不返回远端响应体。所有目录/订阅/刷新端点要求有效会话，写请求需要 `X-CSRF-Token`；阶段 2/3 未实现分组、目录类别/种子数据。

阶段 3 轮询与调度配置（默认值为本项目候选配置，启动时校验范围）：

```bash
POLLING_ENABLED=true
POLLING_SCHEDULE_INTERVAL=5m
POLLING_INITIAL_DELAY=30s
POLLING_BATCH_SIZE=10
POLLING_LEASE_DURATION=2m
POLLING_RETRY_BASE=5m
POLLING_RETRY_MAX=6h
POLLING_JITTER_RATIO=0.2
```

`POLLING_SCHEDULE_INTERVAL` 范围 10s–24h，`POLLING_INITIAL_DELAY` 0–1h，`POLLING_BATCH_SIZE` 1–500，`POLLING_LEASE_DURATION` 10s–1h，`POLLING_RETRY_MAX` 不小于 `POLLING_RETRY_BASE`，`POLLING_JITTER_RATIO` 0–0.5。Quartz 使用 JDBC JobStore 并依赖 `V3` 迁移后的 `quartz` schema；`POLLING_ENABLED=false` 时不登记自动任务，手动刷新端点仍可用。手动刷新当前为同步受限执行并返回 `{ "poll": ... }` 摘要，不是后台 202 排队。

阶段 4.1 正文抓取与净化配置（默认值为本项目候选配置，启动时校验范围；网络限制沿用 `FEED_FETCH_*`）：

```bash
CONTENT_FETCH_ENABLED=true
CONTENT_FETCH_SCHEDULE_INTERVAL=1m
CONTENT_FETCH_INITIAL_DELAY=30s
CONTENT_FETCH_BATCH_SIZE=5
CONTENT_FETCH_LEASE_DURATION=2m
CONTENT_FETCH_MAX_ATTEMPTS=3
CONTENT_FETCH_RETRY_BASE=5m
CONTENT_FETCH_RETRY_MAX=1h
CONTENT_FETCH_JITTER_RATIO=0.2
CONTENT_FETCH_MIN_TEXT_LENGTH=200
CONTENT_FETCH_MAX_DOM_NODES=50000
CONTENT_FETCH_MAX_SANITIZED_CHARS=500000
CONTENT_FETCH_MAX_PLAIN_TEXT_CHARS=500000
```

`CONTENT_FETCH_SCHEDULE_INTERVAL` 范围 10s–24h，`INITIAL_DELAY` 0–1h，`BATCH_SIZE` 1–100，`LEASE_DURATION` 10s–1h，`MAX_ATTEMPTS` 1–10，`RETRY_MAX` 不小于 `RETRY_BASE`，`JITTER_RATIO` 0–0.5，`MIN_TEXT_LENGTH` 1–100000，`MAX_DOM_NODES` 100–1000000，`MAX_SANITIZED_CHARS`/`MAX_PLAIN_TEXT_CHARS` 1000–5000000。`CONTENT_FETCH_ENABLED=false` 时不登记自动正文抓取任务，手动重试端点仍可用；正文抓取仅接受 `text/html`/`application/xhtml+xml`，由 Readability4J + Jsoup allowlist 净化后写入 `article_content`。条目详情 `GET /api/v1/entries/{id}` 与正文重试 `POST /api/v1/entries/{id}/content/retry` 要求有效会话，写请求需要 `X-CSRF-Token`。

阶段 4.2/4.3 条目查询与规则配置（默认值为本项目候选配置，启动时校验范围）：

```bash
LIBRARY_PAGE_SIZE_DEFAULT=20
LIBRARY_PAGE_SIZE_MAX=100
LIBRARY_SEARCH_QUERY_MAX=200
LIBRARY_FILTER_VALUE_MAX=500
```

`LIBRARY_PAGE_SIZE_DEFAULT` 1–`LIBRARY_PAGE_SIZE_MAX`，`LIBRARY_SEARCH_QUERY_MAX`、`LIBRARY_FILTER_VALUE_MAX` 为正数；分页最大值同时用于 `/entries`、`/favorites` 和 `/filter-rules/preview`。过滤规则字段/操作符、作用域与预览语义详见 docs/06 和 docs/17。

阶段 5 投递与 EPUB 配置（默认值为本项目候选配置，启动时校验范围）：

```bash
DELIVERY_MAX_ITEMS=20
DELIVERY_MAX_CANDIDATES=500
DELIVERY_MAX_EPUB_BYTES=26214400
DELIVERY_BATCH_PAGE_SIZE_DEFAULT=20
DELIVERY_BATCH_PAGE_SIZE_MAX=100
DELIVERY_BUILD_LEASE_DURATION=2m
DELIVERY_SEND_LEASE_DURATION=2m
DELIVERY_ARTIFACT_DIR=data/epubs
EPUB_MAX_CHAPTER_CHARS=200000
EPUB_MAX_ZIP_ENTRIES=500
```

`DELIVERY_MAX_ITEMS` 1–100，`DELIVERY_MAX_CANDIDATES` 1–5000 且不小于 `DELIVERY_MAX_ITEMS`，`DELIVERY_MAX_EPUB_BYTES` 1024–104857600，`DELIVERY_BATCH_PAGE_SIZE_DEFAULT/MAX` 1–100 且默认不大于最大，`DELIVERY_BUILD_LEASE_DURATION`/`DELIVERY_SEND_LEASE_DURATION` 10s–1h，`DELIVERY_ARTIFACT_DIR` 非空，`EPUB_MAX_CHAPTER_CHARS` 4096–1000000，`EPUB_MAX_ZIP_ENTRIES` 20–10000。生成的 EPUB 写入 `DELIVERY_ARTIFACT_DIR/<batchId>/<随机>.epub`（本地默认 `open-kindle-rss-backend/data/epubs`，已忽略），内部路径不通过 API 返回；受保护下载端点要求有效会话。阶段 5.3 后端 `verify` 会实际运行 EPUBCheck `5.4.0` 校验生成与下载产物，阶段 6 `verify` 会运行 mock SMTP 发送状态机测试与本地动态端口 GreenMail SMTP sink 附件投递测试（不连接外部 SMTP 或真实 Kindle 邮箱）。

## OpenAPI 3 与 Swagger UI（默认关闭）

OpenAPI 3 描述与 Swagger UI 默认关闭，不挂载任何文档端点；显式启用后文档与 Swagger UI 只读入口允许匿名查看（无需登录），业务 API 仍要求有效登录会话与 CSRF：

```bash
OPENAPI_ENABLED=false
OPENAPI_API_DOCS_PATH=/api/v1/openapi
OPENAPI_SWAGGER_UI_PATH=/api/v1/swagger-ui.html
```

`OPENAPI_API_DOCS_PATH` 与 `OPENAPI_SWAGGER_UI_PATH` 必须不同、位于 `/api/v1/` 下、由安全路径段组成且不含空白/查询串/`..` 遍历，否则启动失败。`springdoc.api-docs.*`/`springdoc.swagger-ui.*` 仅由 `openapi.*` 派生；启动时校验二者一致，不能通过独立 `SPRINGDOC_*` 环境变量开启或改路径。`spring.web.resources.add-mappings=false` 关闭默认静态资源映射，`/webjars/swagger-ui/**`、`/swagger-ui/**`、`/v3/api-docs` 等返回 404。显式启用后无需登录即可访问 `http://127.0.0.1:8080/api/v1/swagger-ui.html`（经现有前端代理时同源 `/api/v1/swagger-ui.html`），`/api/v1/openapi` 可直接读取 JSON、`/api/v1/openapi.yaml` 读取 YAML；文档与 UI 只读路径根据 `openapi.*` 显式加入认证拦截排除，其他 `/api/v1/**` 业务端点仍需登录。通过 Swagger UI 调用受保护业务接口时，浏览器需已登录且写接口还需手工提供 `X-CSRF-Token`（Swagger UI 不自动派生令牌）。公开安装默认不启用该功能，若在个人部署中临时开启，使用完毕后请恢复 `OPENAPI_ENABLED=false`。

API 契约有意变更时，先更新 `docs/06-api.md`，再在 `open-kindle-rss-backend` 执行以下命令生成并人工审查 `docs/openapi/open-kindle-rss-v1.json` 差异（该快照由 `.gitignore` 显式放行并提交）：

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home \
  ./mvnw -B -Dtest=OpenApiIntegrationTest -Dopenapi.updateSnapshot=true test
```

未更新快照时 `OpenApiIntegrationTest` 会因运行时文档与版本化快照不一致而失败。配置/路径校验、默认关闭、启用后文档/UI 匿名只读与业务端点会话保护、自定义路径、Swagger 静态资源与契约内容由 `OpenApiPropertiesTest`、`OpenApiSpringdocAlignmentConfigurationTest`、`OpenApiDisabledIntegrationTest`、`OpenApiIntegrationTest`、`OpenApiCustomPathIntegrationTest` 覆盖，均随 `./mvnw -B verify` 执行。

## Compose 基线（未在本机验证）

仓库根目录 `compose.yaml` 定义 `web + app + db` 三服务：`web` 仅在 `127.0.0.1:8080` 暴露并托管 SPA/同源代理 `/api`，`app` 与 `db` 不映射主机端口，秘密通过 `secrets/db_password` 与 `secrets/smtp_password` 文件注入，数据保存在 `postgres_data` 与 `app_data` 卷。当前开发机无 Docker，尚未执行 `docker compose build`/`up` 或容器健康检查；使用前请按 docs/11 创建 secrets、准备 PostgreSQL 17 并固定基础镜像版本/digest。前端和后端 Dockerfile 均使用多阶段构建与非 root 运行用户，nginx 附加 CSP 与 `Referrer-Policy: no-referrer`。
