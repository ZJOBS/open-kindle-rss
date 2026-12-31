# 03 — 系统架构

## 1. 设计原则

- 一个可独立部署的 Spring Boot 模块化单体；模块以应用服务和领域接口协作，避免跨模块直接写表。
- PostgreSQL 是业务数据和持久化调度状态的唯一主存储。Quartz 使用同一 PostgreSQL，但独立 schema 或表前缀。
- 外部输入均不可信；抓取、邮件和文件生成都有边界、超时、大小上限及可观测结果。
- 外部副作用通过数据库状态和幂等键协调。关键业务事件可先在事务中记录；首版无需消息代理。
- 前端是独立构建的 React/TypeScript SPA，经反向代理与后端同源部署，减少 CORS 和公开端口。

## 2. 逻辑模块

| 模块 | 负责 | 主要依赖 |
|---|---|---|
| identity | 用户、允许登录策略、magic link 与会话 | mail outbound、数据库 |
| catalog | FeedSource 目录、手动 URL 发现与元数据 | feed fetch/解析 |
| subscription | 用户订阅、分组、批量管理 | catalog、feed polling |
| ingestion | Quartz 轮询、RSS/Atom 规范化、去重 | Rome、HTTP client、数据库 |
| content | HTML 抓取、Jsoup 清理、Readability4J 提取 | ingestion、网络安全策略 |
| library | 文章查询、全文搜索、收藏、规则匹配 | content、subscription |
| delivery | 投递计划、批次、候选内容快照 | library、subscription |
| epub | EPUB 3 生成、资源处理与结构校验（应用端口，不反向依赖 delivery） | JDK ZIP/StAX、Jsoup（仅净化输入） |
| mail | SMTP 发送、结果记录、错误分类 | identity、delivery |
| operations | 健康、清理、审计、运维状态摘要、恢复作业 | all modules read-only / explicit ports |

目录建议：各功能模块按 domain/application/adapter 分包；共享的基础类型只放在有限的 common 包中，不建立无边界的 shared/util 大包。模块依赖方向为 Web/Job/Adapter → Application → Domain；领域对象不依赖 Spring、Rome、Jsoup 或数据库 ORM。

当前由 `ModuleArchitectureTest`（ArchUnit）固化的包级规则：

- 业务模块包固定为 `identity`、`catalog`、`subscription`、`ingestion`、`content`、`library`、`delivery`、`epub`、`mail`、`operations`；每个模块的生产代码只能位于 `<module>.domain`、`<module>.application`、`<module>.adapter` 之下。
- 依赖方向为 `adapter → application → domain`。`domain` 只依赖 JDK 与受限的 `common`；`application` 不依赖本模块 `adapter`；跨模块只能依赖对方的 `application` 包，不能直接访问对方 `domain` 或 `adapter`；模块之间不得出现循环依赖。
- `config` 与 `common` 不得反向依赖业务模块；根包 `com.openkindlerss` 只放 Spring Boot 启动类。当前 `config` 用于跨模块基础配置（如 secret 文件注入、限流配置）；`common.web` 已建立，用于统一 API 错误响应、请求关联 ID 过滤（`RequestIdFilter`）与基础安全响应头（`SecurityHeadersFilter`），不得放入业务规则或演变为无边界工具包。
- 持久化适配器放在 `<module>.adapter.persistence`：当前 `identity` 的 JPA 实体 `AppUser`、`LoginToken`、`UserSession` 与 Spring Data 仓库位于 `com.openkindlerss.identity.adapter.persistence`；纯领域枚举位于 `identity.domain`。领域包不得引入 Spring、Jakarta Persistence、Hibernate、Jackson、Rome、Jsoup 等框架或基础设施依赖。
- 当前 `mail` 模块提供 `mail.application.MailSender`/`MailMessage`/`MailAttachment`/`MailDeliveryException` 端口和 `mail.adapter.smtp.SmtpMailSender` 适配器；`identity.application.MagicLinkService` 与 `delivery.application.DeliveryBatchSendService` 都只依赖 `mail.application`，具体 SMTP 实现留在适配器包。`MailMessage` 保留无附件四参构造并支持可选单个附件与发送后记录 Message-ID，适配器对头字段 CR/LF 校验、UTF-8 纯文本/MIME 附件打包与 SMTP 异常分类（`MAIL_NOT_CONFIGURED`/`MAIL_SEND_REJECTED`/`MAIL_SEND_FAILED`/`MAIL_SEND_UNCERTAIN`），异常消息与 `toString()` 不包含收件地址、正文、附件或 secret。阶段 7.4 新增 `mail.application.MailConfigurationStatus`/`MailConfigurationStatusProvider` 与 `SmtpMailConfigurationStatusProvider`：只读取主机是否非空、发件地址是否非默认占位值并返回布尔标志，不返回值、不发起 SMTP 连接。
- 当前 `identity.adapter.web` 除 `AuthController` 与 `SessionCookies` 外，还包含默认保护 `/api/v1/**` 的 `AuthInterceptor`、写请求 CSRF 校验 `CsrfInterceptor`、基于会话令牌的 `CsrfTokens`、当前会话参数解析 `CurrentSessionArgumentResolver` 以及注册拦截器和公开端点白名单的 `IdentityWebConfiguration`。业务模块新增受保护控制器时直接声明 `AuthenticatedSession` 参数即可，不应手工复制会话校验逻辑；公开端点必须显式加入白名单并说明理由。
- 当前 `catalog` 模块已实现：`domain` 保存 `FeedSource`、状态枚举和格式枚举；`application` 提供目录查询 `CatalogService`、手动发现 `FeedDiscoveryService`、URL/公网地址策略 `FeedUrlPolicy`/`PublicAddressPolicy`、抓取/解析端口及跨模块只读 DTO `FeedSourceInfo`；`adapter.fetch` 提供 Apache HttpClient 5 受限抓取器与连接时 DNS 校验，`adapter.feed` 提供 Rome 解析与 Jsoup HTML 替代 feed 探测，`adapter.persistence` 映射 `feed_source`，`adapter.web` 暴露目录与发现 API。
- 当前 `subscription` 模块已实现：`domain` 保存订阅快照；`application` 通过 `SubscriptionStore` 和 `FeedSourceStore` 的 application 接口协作，实现单个订阅管理、批量逐项事务和状态查询；`adapter.persistence` 映射 `subscription` 并以 `JdbcTemplate` 统计 `feed_entry` 条目数；`adapter.web` 暴露订阅 API。跨模块只传递 `identity.application.AuthenticatedSession` 和 `catalog.application.FeedSourceInfo`，不越界访问对方 `domain`/`adapter`。
- 当前 `delivery` 模块已实现阶段 5.1/5.2/5.3：`domain` 保存 `DeliveryPlan`、`DeliveryWindow`、版本化 `DeliveryWindowPolicy`（`DAILY_V1`）、`DeliveryBatch`/`DeliveryBatchStatus`/`DeliveryBatchTriggerType`、`DeliveryBatchItem`/`DeliveryItemContentSource` 与只读 `DeliveryAttempt`/`DeliveryAttemptStatus`；`application` 提供计划校验/脱敏与保存 `DeliveryPlanService`、只读候选预览 `DeliveryPreviewService`、共用候选选择 `DeliveryCandidateSelector`/`DeliverySelectedContent`、批次登记/快照/查询/取消 `DeliveryBatchService`、构建租约与 EPUB 构建编排 `DeliveryBatchBuildService`、受保护下载 `DeliveryBatchDownloadService`、`DeliveryBatchStore`/`EpubArtifactStore` 端口，跨模块只依赖 `library.application.FilterRuleService`/`EntryWindowQueryStore`/`EntrySummary`/`WindowEntryCandidate`/`FilterCandidate` 与 `epub.application.EpubGenerator`/`EpubBook`/`EpubArticle`/`EpubContentSource`/`EpubArtifact`/`EpubBuildException`；`adapter.persistence` 提供 `JdbcDeliveryPlanStore` 与 `JdbcDeliveryBatchStore`（`ON CONFLICT DO NOTHING` 部分唯一键幂等、`FOR UPDATE SKIP LOCKED` 租约领取、条件状态回写、无数据库级联删除），`adapter.storage` 提供 `FilesystemEpubArtifactStore`（受控目录原子写、路径/符号链接防护、大小与哈希读取校验），`adapter.web` 暴露计划、预览、批次、发送与下载 API。窗口候选 SQL 位于 `library.adapter.persistence.JdbcEntryWindowQueryStore`，保持模块边界不直接跨模块写表。阶段 6 新增 `DeliveryBatchSendService`（发送/显式重发编排、artifact 大小与 SHA-256 复核、`DeliveryBatchSendClaim`/`DeliveryBatchSendReconcileOutcome`/`DeliveryBatchSendResult`），通过 `mail.application.MailSender`/`MailMessage`/`MailAttachment`/`MailDeliveryException` 调用邮件端口并依赖 `app.mail-from-address` 作为实例级发件地址；`JdbcDeliveryBatchStore` 扩展发送领取（行锁、attempt 序号、`recipient_hash`、发送租约复用 `lease_owner`/`lease_until`）、过期 `SENDING` 核对（`UNKNOWN`/`UNCERTAIN`）与持有者条件结果回写，`DeliveryBatchBuildService` 增加按归属同步构建方法 `buildOwnedNow` 供显式重发新建批次使用。阶段 7.1 新增 `DeliveryAutomationService`/`DeliveryAutomationRunResult`、`DeliveryScheduleRun`/`DeliveryScheduleOutcome`、`DeliveryScheduleRunStore`/`JdbcDeliveryScheduleRunStore` 与 `adapter.scheduler`（`DeliveryScheduleConfiguration`、`DeliveryPlanJob`）；`DeliveryPlan` 增加持久化下一窗口游标，`JdbcDeliveryPlanStore` 提供行锁、到期扫描、游标初始化/条件推进，`JdbcDeliveryBatchStore` 增加仅连接启用计划的 `findReadyScheduledForAutoSend`；自动调度复用既有批次创建/构建/发送服务，Quartz 作业仅在显式 `delivery.automation.enabled=true` 时注册。阶段 7.2 新增自动投递安全门控：`delivery.domain` 保存 `DeliverySafetyState`/`DeliverySafetyEvent`/`DeliverySafetyPauseReason`/`DeliverySafetyEventType`；`delivery.application` 提供 `DeliverySafetyService`（默认暂停、人工暂停/确认核查后恢复、启动时数据库实例令牌与本地卷标记文件比对检测疑似备份恢复）与 `DeliverySafetyStore`/`JdbcDeliverySafetyStore`，以及只读 `DeliverySafetyStatus`/`DeliveryBatchCounts`/`StaleSendingBatch`；`DeliveryAutomationService` 在调度入口先检查持久门控，暂停时整轮跳过窗口扫描、自动构建与自动发送，手动批次/发送端点不受影响；`DeliveryBatchStore` 扩展跨用户过期 `SENDING` 查询、按状态计数与恢复核对。阶段 7.5 新增跨窗口积压限速与人工释放：`delivery.domain` 增加 `DeliveryBacklogRelease` 审计记录，`DeliveryPlan` 增加可空 `backlogHoldSince`/`backlogReleasedThrough`；`delivery.application` 增加 `DeliveryBacklogReleaseStore`/`DeliveryBacklogStatus`/`DeliveryBacklogService`（只读积压摘要与事务内锁定计划的人工释放+审计），`DeliveryPlanStore` 扩展 `markBacklogHold`/`releaseBacklog` 且到期扫描排除挂起计划，`DeliveryWindowPolicy.countDueWindows` 计算到期未处理窗口数；`DeliveryAutomationService` 超阈值时挂起计划并在结果/日志计数 `heldBacklogPlans`。公开运维 API 由 `operations.adapter.web.OperationsController` 提供，只依赖 `delivery.application` 的 application DTO，不直接访问 `delivery.domain`。阶段 7.6 在 `delivery.application` 增加隐私删除端口 `DeliveryPrivacyDeletionStore`/`DeliveryPrivacyDeletionSummary`（由 `JdbcDeliveryPrivacyDeletionStore` 锁计划/批次行、统计并解除跨用户重发关联与显式删除投递数据），`EpubArtifactStore` 增加只读 `isDeletable` 预检，`FilesystemEpubArtifactStore` 复用路径/符号链接/越界防护检查而不删除。
- 当前 `operations` 模块已实现阶段 7.2/7.3/7.4/7.5/7.6/7.7/7.8/7.9：`application` 提供恢复作业 `RecoveryService` 与 `RecoveryReport`，数据/artifact 保留期清理 `OperationsCleanupService`、`CleanupRunReport`、`CleanupCategoryResult`、`CleanupMode`、`CleanupTrigger`、`CleanupAuditRecord`、`CleanupAuditStore` 与 `CleanupRunSummary`，以及只读运维状态聚合 `OperationsStatusService`、`OperationsStatus`、`SchedulerStatus`/`SchedulerStatusReader`、`AutomationFlags`、`StorageStatusSummary`/`StorageVolumeStatus`/`StorageStatusReader`、`BackupStatusSummary`/`BackupStatusReader`；阶段 7.9 新增只读诊断摘要端口 `ApplicationInfoProvider`/`ApplicationInfo`、`DatabaseStatusReader`/`DatabaseStatusSummary`、`MigrationStatusReader`/`MigrationStatusSummary`、`HealthStatusReader`/`HealthStatusSummary` 与聚合服务 `OperationsDiagnosticsService`/`OperationsDiagnostics`；`adapter.scheduler` 注册默认启用的持久化 Quartz 作业 `operations/recovery-job` 与固定间隔触发器（`RecoveryJob` 带 `@DisallowConcurrentExecution`），并在 `operations.cleanup.enabled=true` 时注册仅执行 dry-run 的持久化 `operations/cleanup-job`（固定间隔、`NEXT_WITH_REMAINING_COUNT`、`@DisallowConcurrentExecution`，默认关闭），同时提供只读 `QuartzSchedulerStatusReader` 查询 `Scheduler` 运行/standby/作业与触发器计数及最早下一触发时间；`adapter.startup.RecoveryStartupRunner` 在启动时先调用 `DeliverySafetyService.verifyInstanceMarker()` 再执行一次恢复扫描（异常隔离不阻断就绪）；`adapter.persistence.JdbcCleanupAuditStore` 写入 `app.cleanup_run` 并读取最近一次运行摘要；`adapter.storage.FileStoreStorageStatusReader` 以 `Files.getFileStore` 只读探测 artifact 与系统临时目录所在卷容量（沿不存在路径向上找父目录，不创建目录、不返回路径）；`adapter.storage.FileBackupStatusReader` 只读解析 `operations.backup.status-file` 指向的非符号链接普通文件中的单行 UTC ISO-8601 时间戳，仅接受不超过 64 字节且不晚于当前时刻的内容，缺失/非法/链接/目录/超长/未来时间降级为不可用且过期，不创建或修改文件、不返回路径；阶段 7.9 新增 `adapter.runtime.BuildApplicationInfoProvider`（优先读取 `pom.xml` `spring-boot-maven-plugin` `build-info` 生成的 `BuildProperties`，回退 JAR manifest 版本，否则 `unknown`）、`adapter.persistence.JdbcDatabaseStatusReader`（只读 JDBC metadata 产品名称/版本）、`adapter.persistence.FlywayMigrationStatusReader`（仅版本化迁移当前版本与已应用/待应用计数）、`adapter.health.ActuatorHealthStatusReader`（仅 liveness/readiness 探针状态码，不读取聚合健康）；`adapter.web.OperationsController` 暴露自动投递安全门控、跨窗口积压状态读取/人工释放、恢复扫描、清理 dry-run/apply、只读运维状态与脱敏诊断摘要 API。状态服务复用既有 application 端口：`FeedSourcePollStore.statusSummary`、`ArticleContentStore.statusSummary`、`DeliverySafetyService.statusForUser`、`MailConfigurationStatusProvider.status`、`CleanupAuditStore.findLatest`、`BackupStatusReader.readStatus` 及配置开关；恢复服务通过既有 application 端口（`FeedSourcePollStore`、`ArticleContentStore`、`DeliveryBatchStore`）统计过期租约，对过期/缺失租约的 `SENDING` 批次调用既有 `reconcileStaleSending` 保守转 `UNCERTAIN`，绝不自动重发；清理服务逐类别调用各模块 application 端口（`LoginTokenStore`、`SessionStore`、`PollRunStore`、`ArticleContentStore`、`FeedEntryStore`、`DeliveryBatchStore`/`EpubArtifactStore`、`TempFileCleanupStore`），`apply` 必须显式确认，清理正文/条目时在事务内锁定并重新校验收藏与批次引用保护条件，artifact 仅对终态批次先安全删除受控目录文件再标记清除；阶段 7.7 的 `delivery.application.TempFileCleanupStore`/`TempFileCleanupCandidate` 仅暴露不透明候选 UUID、scope 与内部相对位置（`toString()` 脱敏），由 `delivery.adapter.storage.FilesystemTempFileCleanupStore` 扫描受控 artifact 根 UUID 批次目录 `.tmp-*.epub` 与实例标记同目录 `instance-token-*.tmp`，拒绝符号链接/非普通文件/非匹配命名，删除前重新校验且缺失视为成功；`JdbcCleanupAuditStore` 同步写入迁移 `V11` 的 `cleanup_run.temp_file_candidates`/`temp_file_affected`（22 列计数审计，无路径）；模块仅依赖其他模块的 application 包。运维状态端点仅汇总计数/枚举/时间/布尔标志，不返回邮箱、正文、令牌、凭据、URL 或路径，不新增数据库迁移。阶段 7.6 新增当前用户隐私删除 `UserPrivacyDeletionService`、`PrivacyDeletionPreview`/`PrivacyDeletionReport`、`PrivacyDeletionAuditRecord`/`PrivacyDeletionAuditStore`（`JdbcPrivacyDeletionAuditStore` 写入 `app.privacy_deletion_audit`）；只依赖其他模块 application 端口：`identity.application.LoginTokenStore`/`SessionStore`/`UserAccountStore`（新增计数/删除与 `lockActiveById` 悲观锁、`anonymizeAndDisable`）、`subscription.application.SubscriptionStore`（新增订阅/分组计数与显式删除）、`library.application.FilterRuleStore`/`FavoriteStore`（新增计数与删除）及上述 `delivery.application` 端口/`EpubArtifactStore`。删除顺序固定为过滤规则→收藏→订阅→订阅分组→投递数据→登录令牌→会话，`app_user` 匿名停用墓碑化保留 UUID 行；共享来源/条目/正文不删除；`OperationsController` 暴露受全局会话与 CSRF 保护的 `GET /api/v1/operations/privacy/deletion-preview` 与 `POST /api/v1/operations/privacy/delete`；模块边界仍只依赖其他模块 `.application` 包，不直接跨模块写表或访问 `domain`/`adapter`。
- 当前 `epub` 模块已实现阶段 5.3：`application` 定义 `EpubGenerator` 端口与 `EpubBook`/`EpubArticle`/`EpubContentSource`/`EpubArtifact`/`EpubBuildException`；`adapter` 提供 `DefaultEpubGenerator`（JDK `java.util.zip` + StAX 确定性 EPUB 3 打包）、`EpubHtmlRenderer`（快照 HTML/摘要再净化与安全链接校验）、`EpubValidator`（生成后内存结构校验）及 `EpubXml` 清理工具。`delivery.application` 依赖 `epub.application` 端口，`epub` 不反向依赖 `delivery`；EPUBCheck `5.4.0` 仅作为测试/验收依赖运行。

## 3. 运行时组件

~~~text
浏览器
  │ HTTPS (反向代理可选/推荐)
  ▼
React SPA ── /api ── Spring Boot 单体
                         ├─ REST Controller
                         ├─ 应用服务 / 领域模块
                         ├─ PostgreSQL 17 (业务 + Quartz JobStore)
                         ├─ RSS/网页 HTTP 客户端 (出站)
                         ├─ SMTP 服务 (出站)
                         └─ 受控 EPUB artifact 目录 (DELIVERY_ARTIFACT_DIR，app_data 持久卷)
~~~

开发和部署拓扑见 docs/11-deployment-nas.md。PostgreSQL 数据卷和上传/导出持久卷均需备份策略；阶段 5.3 生成的 EPUB 保存在 `delivery.artifact-directory`（默认 `data/epubs`，Compose 注入 `/var/lib/open-kindle-rss/epubs` 并位于 `app_data` 卷），同批次每次尝试使用独立文件，构建失败/租约丢失时清理本次产物；阶段 7.3 起由默认关闭的周期 dry-run 作业统计、受保护运维 API 显式确认后按独立保留期清理终态批次归档文件（`artifact_purged_at`/`artifact_location=NULL`）。阶段 7.2 新增本地卷实例标记文件 `delivery.safety.instance-marker-file`（默认 `data/runtime/instance-token`，Compose 注入 `/var/lib/open-kindle-rss/runtime/instance-token` 并位于 `app_data` 卷），仅保存随机 UUID 实例令牌，用于启动时与数据库 `app.runtime_instance_state` 比对检测疑似备份恢复。

## 4. 请求与异步任务边界

- REST 请求负责验证和持久化用户意图，快完成的读写可同步返回。
- feed 轮询、正文抓取、批次组装和 SMTP 发送在后台执行；API 返回任务/批次 ID 和当前状态。
- Quartz job 本身只调用应用服务。领域规则和幂等逻辑不能埋在 Job 类中。
- 一次批量操作拆成有上限的小任务；数据库事务不跨越网络 I/O。
- 首版的任务调度可由 Quartz 直接触发模块服务，作业处理需要短事务、租约/锁和可恢复状态，不要求消息队列。

## 5. 事务与幂等

1. 轮询：获取 FeedSource 的短租约 → 发 HTTP 请求（事务外）→ 在短事务中 upsert 条目和记录 poll result → 释放租约。
2. 正文：原子领取一篇待处理内容并增加 attempt → 网络抓取/解析（事务外）→ 按 entry_id + processor_version 保存结果；重复工作安全覆盖同版本快照。
3. 批次：以 user_id + window_start + window_end + plan_version 建立自动批次唯一键；手动批次以请求幂等键去重。先保存所选条目快照，再生成 EPUB。
4. 邮件：提交 SENDING 状态/尝试记录后向 SMTP 发送；SMTP 返回后保存 message-id 和结果。连接中断或响应丢失时使用 UNCERTAIN，不假定邮件未送达。
5. 手动重试必须引用原批次并留下 attempt 记录；是否重发整包或仅失败项由产品规则决定，首版只开放安全、明确的操作。

## 6. 网络与客户端

- 优先使用一个带连接池、总超时、重定向限制和响应体限制的 HTTP client；RSS 与正文共享 SSRF 守卫，但使用不同并发/频率配置。
- DNS 解析后和每次重定向前都校验目标地址，阻止回环、私网、链路本地、多播、保留地址和云元数据地址；重定向次数有限。
- TLS 证书验证不得关闭。User-Agent 应标明应用及联系信息，具体文案 TBD。
- SMTP 由 Spring mail adapter 封装；认证凭据只在启动时注入，不通过普通配置读取 API 返回。

## 7. 前端边界

React 页面按发现/订阅、文章库、规则、投递、设置组织。所有授权在后端执行；前端隐藏按钮不构成权限检查。API 返回统一错误格式和 request_id。React 不直接访问数据库或第三方 feed。

## 8. 演进路径

如 NAS 负载测量显示单实例不足，先优化轮询批量、索引和并发；需要水平扩容时再评估多副本 Quartz、分离 worker 或消息系统，并新增 ADR。任何拆分都需保留 PostgreSQL 状态机和幂等语义，不得作为首版前置条件。
