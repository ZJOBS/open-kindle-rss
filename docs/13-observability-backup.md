# 13 — 日志、监控与备份

## 1. 结构化日志

生产日志输出到 stdout，采用结构化 JSON 或稳定字段格式。公共字段：timestamp、level、service/version、request_id 或 job_id、module、event、duration_ms、result、error_code。按批次、feed_source、feed_entry 的内部 UUID 关联，不记录 magic link、session、SMTP 密码、完整邮箱、全文或敏感查询字符串。

用户操作的安全审计记录与诊断日志分开：身份登录请求、配置修改、手动发送/重发、规则修改、删除和管理员变更记录操作者、时间、对象 ID 和结果，不保存 secret 值。

## 2. 指标和健康

建议内置指标：

- HTTP 请求量、延迟、错误率（不以用户邮箱作为标签）。
- Quartz trigger 延迟、misfire 数、积压数量、任务耗时/失败数。
- Feed 轮询成功率、304 比例、解析错误数、正文提取 READY/UNAVAILABLE 数和重试积压。
- DeliveryBatch 各状态数量、邮件接受/拒绝/不确定数、EPUB 大小分布。
- 数据库连接池、查询延迟、磁盘剩余空间、临时文件容量。

个人 NAS 默认无需部署 Prometheus；可提供 Actuator/Micrometer 指标和管理页摘要。详细指标端点只绑定可信网络。健康检查区分 liveness 与 readiness，SMTP 暂时不可用不应导致应用被容器无限重启。当前阶段 7.4 以受会话保护的业务 API `GET /api/v1/operations/status` 提供不敏感的状态摘要，未新增公开 Actuator 细节端点或 Prometheus 暴露（见第 6 节）。

## 3. 告警/可见性

至少让用户在页面或日志中发现：数据库连接失败、Quartz 不运行、投递计划已暂停、多个来源连续失败、正文积压增长、SMTP 配置错误、批次 UNCERTAIN、磁盘空间不足和最近备份过期。可选邮件告警必须与 Kindle 正式投递配置区分，避免循环依赖。

阈值可配置并在实测后设置；首版可以采用状态页和日志而不强制外部告警服务。

## 4. 备份范围

必须备份：PostgreSQL 业务 schema、Quartz 表、schema migration 状态、`DELIVERY_ARTIFACT_DIR` 中已生成并落盘的 EPUB artifact、备份所需版本信息。需安全保管但不建议与数据库明文同包保存：SMTP secret、用户邮箱和服务入口配置。可备份加密 secret，但密钥必须另行保管。

feed 正文数据库可能包含大量版权内容；备份位置应由用户控制并加密传输/存储。保留期限和异地目标由部署者按容量和隐私决定。阶段 7.6 的用户隐私删除只清理在线数据库与受控 artifact 目录，不追溯删除既有数据库/文件备份中的个人数据；部署者需通过备份过期轮换策略清除历史副本，并在删除前评估备份保留要求。

## 5. 备份与恢复流程

1. 定期 `pg_dump` 一致性备份或使用 NAS 数据库快照；生产版本选择由部署实现确认。
2. 为备份生成时间、数据库版本、应用版本、迁移版本和校验和清单；加密后移至独立卷/另一设备。阶段 7.8 起外部备份流程可在确认备份成功后以原子替换方式写入单行 UTC 时间戳到状态文件（`operations.backup.status-file`，Compose `/var/lib/open-kindle-rss/runtime/last-backup-at`），供受保护运维状态摘要展示最近备份时间/是否过期；应用只读解析，不创建或修改该文件。
3. 若归档 EPUB 与数据库分开保存，备份清单写明批次 artifact hash，恢复后核对缺失文件。
4. 定期在隔离环境恢复备份，验证登录配置、订阅/收藏、文章、DeliveryBatch、Quartz 作业和 EPUB 文件。
5. 发生灾难恢复时先停用自动邮件作业，恢复 DB/附件 → 启动兼容版本 → 校验迁移和队列 → 检查 SENDING/UNCERTAIN → 再由用户启用投递。

不得只验证备份文件存在；必须实际恢复。备份加密密码不能只存放在被备份的同一设备。

阶段 7.2 已实现恢复门控与疑似恢复检测（本项目候选）：应用启动时比对数据库 `app.runtime_instance_state` 随机实例令牌与本地卷标记文件 `delivery.safety.instance-marker-file`（Compose `/var/lib/open-kindle-rss/runtime/instance-token`，位于 `app_data` 卷；只保存随机 UUID，不是 secret）。只恢复数据库或只恢复新卷导致文件缺失/损坏/令牌不一致时，持久门控自动暂停（`BACKUP_RESTORE_SUSPECTED`）并记录 `BACKUP_RESTORE_DETECTED` 审计与当时全局 `UNCERTAIN`/`SENDING` 计数。恢复流程由使用者通过受保护运维 API 核查本人各状态批次计数（`GET /api/v1/operations/delivery-safety`），确认积压已人工核查后调用 `POST /api/v1/operations/delivery-safety/resume` 显式提交 `confirmBacklogReviewed=true`；仍存在 `SENDING` 批次时必须等待发送完成或先 `POST /api/v1/operations/recovery/run` 将过期/缺失租约的 `SENDING` 保守核对为 `UNCERTAIN`。恢复/扫描不会自动重发 `UNCERTAIN` 或终态批次，恢复后仍需人工决定是否显式重发。真实备份/恢复演练、换 NAS 与卷权限仍未验证。

## 6. 数据清理与容量

正文、feed 条目、成功/失败轮询记录、登录 token、会话、旧临时文件和归档 EPUB 的保留期独立配置。清理任务先统计 dry-run，用户确认后执行；默认不得清理收藏或未完成/UNCERTAIN 批次引用的内容。删除策略要与 docs/02、docs/05 同步。

当前实现（阶段 7.3，OPS-03）：`operations.cleanup.*` 独立配置六类保留期（登录令牌/会话/轮询记录默认 30d、正文 180d、Feed 条目 365d、终态归档 EPUB 90d，范围 1h–3650d）与批量上限（默认 100，1–1000）；`enabled` 默认 `false`，即使启用周期 Quartz `operations/cleanup-job` 也只执行 dry-run 统计并写 `app.cleanup_run` 审计，不删除数据。破坏性清理仅由受认证/CSRF 保护的 `POST /api/v1/operations/cleanup/apply` 触发，必须显式 `{"confirmApply":true}`；`dry-run` 列出各候选类别总数/候选 UUID/截断标志。安全规则：过期登录令牌、过期或已撤销会话、已完成轮询记录才可删除；正文仅当 `READY`/`UNAVAILABLE` 且带载荷时清空载荷并置 `UNAVAILABLE`/`CONTENT_RETENTION_EXPIRED`，跳过任何收藏引用与 `PLANNED`/`BUILDING`/`READY`/`SENDING`/`UNCERTAIN` 批次引用；Feed 条目仅当无收藏、无任何 `delivery_batch_item` 引用且无 `PENDING`/`FETCHING`/`RETRY_WAIT` 正文时同一事务先删正文再删条目；artifact 仅清理 `SENT`/`PARTIAL`/`FAILED`/`CANCELLED` 终态且早于保留期批次，先安全删除受控目录普通文件（已不存在视为成功，符号链接/目录/越界路径拒绝）再条件写 `artifact_purged_at` 与 `artifact_location=NULL`。每次运行写入 `app.cleanup_run`（模式/触发/操作者/批次上限/各类候选与受影响计数/失败数，数学与操作者一致性 CHECK），日志与响应不含邮箱、token、正文、错误明细、artifact 路径或临时文件名/路径。受控遗留临时文件清理于阶段 7.7 纳入（见下），用户隐私删除于阶段 7.6 纳入；真实大表规模与卷容量观测未执行。

当前实现（阶段 7.4，OPS-04/AC-11/SEC-04）：新增受会话保护的只读 `GET /api/v1/operations/status` 运维状态摘要（无数据库迁移、无新配置），用于在不公开 Actuator 详细端点的前提下暴露 docs/13 所需可见性：Quartz 是否运行（已启动、未关闭、非 standby）与作业/触发器数量、最早下一触发时间；轮询/正文抓取/自动投递/自动发送/恢复/清理配置开关；Feed 源总数与状态、轮询状态、连续失败来源数、过期轮询租约数；正文各状态与过期抓取租约数；自动投递安全门控与当前会话用户各状态批次计数；SMTP 主机与非占位发件地址是否配置的布尔值（不返回配置值、不发起连接）；artifact 目录与系统临时目录所在卷可用/总字节（不返回路径、不创建目录、读取失败标记不可用）；最近一次 `cleanup_run` 审计摘要。响应只含计数、枚举、时间与布尔标志，不含邮箱、正文、令牌、凭据、Feed URL 或路径；查询异常隔离/降级为安全默认值，不修改任何数据。阶段 7.4 时最近备份时间与是否过期尚无持久数据来源，当前状态端点不伪造该字段（阶段 7.8 以只读状态文件补充），也未单列临时文件数量/容量（受控临时文件清理于阶段 7.7 纳入，用户隐私删除于阶段 7.6 纳入）。真实磁盘不足、容器卷变化与故障注入未执行。

当前实现（阶段 7.5，OPS-02/AC-11/SEC-04）：新增跨窗口积压可观测性与人工释放。受会话保护的只读 `GET /api/v1/operations/delivery-backlog` 返回当前用户计划的下一原窗口、`maxBacklogWindows`、`pendingWindows`、`backlogHeld`、`backlogHoldSince`、`backlogReleasedThrough` 与 `lastReleasedAt`（不含邮箱、正文或路径）；`POST /api/v1/operations/delivery-backlog/release` 必须显式 `confirmBacklogReviewed=true` 才能写入释放水位并追加 `app.delivery_backlog_release` 审计，未确认返回 409 不改状态，未处于挂起时幂等且不写审计；释放不解除实例级安全门控、不自动重发 `UNCERTAIN` 或发送批次。自动调度挂起日志记录 `decision=BACKLOG_HOLD`、到期窗口数与阈值；运行摘要与 `DeliveryAutomationRunResult` 增加 `heldBacklogPlans` 计数；`delivery_plan` 积压列由迁移 `V9` CHECK 约束保证仅启用且有游标时可设置。真实长时间关机/NAS 关机跨多日积压、真实重启/misfire 与运维前端积压面板未执行。

当前实现（阶段 7.6，OPS-03/SEC-04）：新增当前登录用户隐私删除：`GET /api/v1/operations/privacy/deletion-preview` 只读返回本人各类数据、将解除的跨用户重发关联与 artifact 文件计数；`POST /api/v1/operations/privacy/delete` 受会话与 CSRF 保护，必须显式 `confirmDelete=true`，存在 `BUILDING`/`SENDING` 批次或受控 artifact 不可安全删除时拒绝且不修改数据/文件。删除同一事务内清理本人过滤规则/收藏/订阅/分组/投递数据/登录令牌/会话与受控 artifact，解除他人批次重发关联，将 `app_user` 改为不可逆匿名停用墓碑（保留 UUID 行以维持实例级审计 NO ACTION 外键），写入迁移 `V10` 的 `privacy_deletion_audit`（仅用户 UUID、删除时间与 14 项计数）；共享 FeedSource/FeedEntry/正文与其他用户数据不变。日志与响应只记录用户 UUID、删除时间与各类删除/解除计数，不包含邮箱、姓名、正文、令牌、路径或 secret；日志字段与删除审计供事件核查，但独立日志审查与实际备份副本过期清理未执行。

当前实现（阶段 7.7，OPS-03/SEC-04）：新增 `operations.cleanup.retention.temp-files`（默认 1d，范围 1h–3650d）并纳入清理 dry-run/apply 与 `cleanup_run` 审计（迁移 `V11` 增加 `temp_file_candidates`/`temp_file_affected` 仅计数列，重建 CHECK，审计 22 列）。按当前实现抓取在内存处理、无抓取临时目录，清理范围仅为受控目录中本应用创建的遗留写入临时文件：artifact 根下 UUID 批次目录内 `.tmp-*.epub` 与实例标记文件同目录 `instance-token-*.tmp`。dry-run 只统计与列出按受控相对位置确定性派生的不透明候选 UUID（不含路径/文件名），不删除文件；apply 仅在重新校验候选 ID、受控非符号链接目录、普通非符号链接文件与修改时间早于截止时间后删除，不递归、不跟随符号链接、不删除目录或非匹配文件，缺失视为幂等成功，单项异常计入 `failures`。响应/审计/日志不包含临时文件名、路径、邮箱、令牌或正文；状态摘要本次未新增临时文件容量字段。真实 NAS 磁盘压力、并发写入竞争、容器卷权限与独立日志审查未执行。

当前实现（阶段 7.8，OPS-04/SEC-04）：补齐最近备份时间/过期可见性数据来源。新增 `operations.backup.status-file`（`OPERATIONS_BACKUP_STATUS_FILE`，默认 `data/runtime/last-backup-at`，Compose 为 `app_data` 卷内 `/var/lib/open-kindle-rss/runtime/last-backup-at`）与 `operations.backup.max-age`（`OPERATIONS_BACKUP_MAX_AGE`，默认 `7d`，范围 `1h`–`365d`），应用不执行备份，仅只读解析外部备份流程在成功备份后原子写入的单行 UTC ISO-8601 时间戳状态文件。`FileBackupStatusReader` 仅接受受控路径中的普通非符号链接文件、UTF-8 内容不超过 64 字节且可解析为不晚于当前时刻的单行时间；缺失、不可读、目录、符号链接、非法、多行、超长或未来时间均返回 `available=false`、`lastBackupAt=null`、`ageSeconds=null`、`overdue=true`，不伪造备份时间、不创建或修改文件、不记录或返回路径，异常仅记录异常类名。`GET /api/v1/operations/status` 增加 `backup` 摘要（`available`、`lastBackupAt`、`ageSeconds`、`maxAgeSeconds`、`overdue`；距最近备份不超过最大间隔时 `overdue=false`），无新迁移/路径/错误码；响应仍仅含时间、秒数与布尔标志，不含邮箱、正文、令牌、凭据、路径或备份内容。该摘要仅反映外部写入的备份时间记录与阈值，不代表备份可用、已通过恢复演练或历史备份副本已过期清理。

监控数据库卷、应用归档卷、临时目录和备份目标的剩余空间。磁盘压力时优先暂停新正文抓取/新批次构建并提示，避免破坏数据库或发送空文件。

## 7. 诊断包

可以导出脱敏诊断包：应用/DB/迁移版本、健康状态、作业状态统计、错误码样例和配置是否存在的布尔值。不得包含真实邮箱、文章全文、token、secret、完整 URL 查询参数或可复用会话。

当前实现（阶段 7.9，OPS-04/AC-11/SEC-04）：新增受会话保护、只读的 `GET /api/v1/operations/diagnostics` 脱敏运维诊断摘要，返回应用名称/构建版本（`build-info` 优先、JAR manifest 回退、否则 `unknown`）/Java 版本、数据库可达性与产品名称/版本（仅 JDBC metadata）、Flyway 当前版本化迁移版本/已应用数/待应用数/是否最新（仅版本与计数）、liveness/readiness 探针状态码，以及既有 `OperationsStatus` 摘要（Quartz 状态、自动开关、Feed/正文/安全门控/邮件配置布尔/存储容量/最近备份与清理摘要，按当前用户隔离批次计数）。响应不包含真实邮箱、文章全文、令牌、凭据、完整 URL 查询参数、JDBC 连接串/主机/用户名/密码、迁移脚本路径/SQL、存储/备份状态文件路径、健康明细/组件信息或异常消息；各观测点独立隔离异常并降级为安全默认值，日志仅记录异常类名；不读取包含邮件健康检查的聚合健康，避免仅查看诊断触发外部 SMTP 连接，不触发抓取/邮件/清理或任何状态写入。当前仅交付摘要 API；ZIP 诊断包下载、错误码样例与配置是否存在布尔导出尚未实现，无新迁移/配置/错误码；真实数据库不可用/Actuator 故障注入、独立日志审查与运维前端页面未执行。
