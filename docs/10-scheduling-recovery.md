# 10 — Quartz 调度与故障恢复

## 1. Quartz 选型与配置

Quartz 使用 JDBC JobStoreTX，持久化在 PostgreSQL 17；不使用内存 JobStore 作为生产配置。调度表独立 schema/前缀，版本升级与数据库备份一起管理。首版按单个应用实例运行；只有明确启用 cluster 并验证锁语义后才能多副本。

任务类别：

1. SourcePollJob：按 FeedSource.next_poll_at 领取到期源，批量触发轮询。
2. ContentFetchJob：领取 PENDING/到期 RETRY_WAIT 的正文。
3. DeliveryPlanJob：按 DeliveryPlan timezone/local_time 生成窗口并调用批次服务。
4. RecoveryJob：报告过期的 POLLING/FETCHING/BUILDING 租约，保守核对过期或缺失租约的 SENDING 批次为 UNCERTAIN（不自动重发）；阶段 7.2 已实现。
5. CleanupJob：默认关闭的周期数据/artifact 保留期清理 dry-run 统计任务；即使显式启用也只统计并写审计，不删除数据；阶段 7.3 已实现（当前仓库内实际 bean 名为 `cleanup-job`/`cleanup-trigger`，位于 `operations` 组）。

Job 只做编排和调用应用服务。作业 key 使用稳定源/用户/窗口标识；JobDataMap 不保存敏感凭据或大块文章数据。

## 2. 计划窗口语义

- DeliveryPlan 保存 IANA timezone、本地投递时间、规则版本和计划启用状态。
- 在计划触发时计算一个确定的 UTC [window_start, window_end) 并持久化；重试始终沿用已保存窗口。
- “当天内容”归属基于 published_at 还是 first_seen_at、计划时间点之前/之后迟到的文章如何处理、DST 跳时/重复时间点如何处理均待验证。阶段 0 为窗口规则写下 versioned policy；不得散落在 cron 表达式和各 Job 实现中。
- 允许手动 preview 使用相同规则计算候选集合，但标记为预览，不创建投递记录。
- 每用户每窗口的自动批次由唯一键保证；计划重复触发或应用重启后，不创建重复邮件。

### 阶段 5.1 已实现范围（投递计划与窗口预览）

- 窗口策略集中于 `delivery.domain.DeliveryWindowPolicy`（版本化枚举，当前仅 `DAILY_V1`，`rule_version=1`），不散落在控制器或未来 Job 中。`DAILY_V1` 以计划时区本地 `local_time` 为日界，窗口为相邻本地日边界的半开区间 `[start, end)`；DST 重叠取较早偏移，跳空按缺口顺延；`nextWindowAt(at, localTime, zone)` 在 `at` 早于当天边界时窗口结束于当天，否则次日，恰在边界时取下一日。单元测试覆盖普通日、跨午夜、夏令时跳时/重叠与边界时刻。
- 候选归属时间当前候选取 `COALESCE(published_at, first_seen_at)`；只扫描当前用户启用订阅关系覆盖的来源条目。只读预览复用 `FilterRuleService.evaluate`（内部共用 `FilterRuleEvaluator`）与 `EntryWindowQueryStore`（library 适配器），不写入计划/批次/规则/正文，不发送邮件。
- 阶段 7.1 已实现默认关闭的 `DeliveryPlanJob`、持久窗口游标、misfire/关机补跑保留原窗口、空窗口决策记录与可选自动发送（见第 11 节）；`DAILY_V1`/归属时间/迟到内容/空窗口是否发送与 V-06 原版语义仍为 TBD，后续阶段不得改变已保存计划版本语义。

### 阶段 5.2 已实现范围（批次登记、不可变快照与构建租约）

- 应用服务 `DeliveryBatchService.createScheduled(userId, at)` 按已启用投递计划计算窗口与候选，空窗口或计划禁用不创建批次；同一用户、窗口、`plan_version` 重复或并发调用由部分唯一索引 `(user_id, window_start, window_end, plan_version) WHERE trigger_type='SCHEDULED'` 保证只有一个批次，命中冲突返回既有批次且不重写条目快照。阶段 5.2 尚无 Quartz 自动调用该服务；阶段 7.1 新增的 `DeliveryPlanJob` 通过 `createScheduledForWindow` 使用持久原窗口触发，见第 11 节。
- 手动 `POST /api/v1/delivery/batches` 以 `Idempotency-Key` UUID 映射 `trigger_request_id`，部分唯一索引 `(user_id, trigger_request_id) WHERE trigger_type='MANUAL'` 保证同用户幂等；首次 201、重放 200，既有批次窗口、`plan_version` 与快照不随计划更新或源条目变化重算。批次与条目快照在同一数据库事务内写入。
- 快照候选复用 `DeliveryCandidateSelector`/`DeliverySelectedContent`（与只读预览同一套启用订阅、窗口、规则评估、排序和截断语义），内容来源写入 `delivery_batch_item.content_source`（`FULL_TEXT` 仅当 `article_content.status=READY` 且净化 HTML 非空白，否则 `SUMMARY` 安全摘要回退）。
- 构建租约原语 `DeliveryBatchBuildService`/`JdbcDeliveryBatchStore`：`claimNextBuildable(owner, now, leaseDuration)` 以 `FOR UPDATE SKIP LOCKED` 原子领取最早的 `PLANNED` 或 `lease_until <= now` 的 `BUILDING`，写入 `status=BUILDING`、`lease_owner`、`lease_until` 并保留首个 `build_started_at`；`renewLease`、`markReady`、`markFailed` 均要求 `status='BUILDING'` 且 `lease_owner` 匹配当前持有者，完成/失败清除租约；过期持有者不能续租或回写。阶段 5.2 仅提供状态转换原语与租约恢复查询，生产路径不生成 EPUB、不写 `READY`。租约时长由 `delivery.build-lease-duration`（`DELIVERY_BUILD_LEASE_DURATION`，默认 `2m`，范围 `10s`–`1h`）配置。
- 取消命令以当前用户 `user_id` 为边界并锁行后按状态条件更新：`PLANNED`/`BUILDING`/`READY`/`PARTIAL`/`FAILED` → `CANCELLED` 并清除租约；`SENDING`/`SENT`/`UNCERTAIN` 不可取消；已取消幂等。`FOR UPDATE SKIP LOCKED` 领取与取消行锁互斥，已取消批次不会被后续构建任务领取。
- 本阶段未实现独立 `RecoveryJob` 与 Quartz 自动投递；阶段 5.3 已补实际 EPUB 生成与 `READY` 产物校验，阶段 6 已补手动 SMTP 发送与发送租约核对（见 docs/09、docs/06），阶段 7.1 已补默认关闭的自动计划调度薄片（见第 11 节），阶段 7.2 已补独立恢复作业与备份恢复安全门控（见第 12 节）；过期 `BUILDING` 仍由构建领取查询直接回收，恢复作业只报告其数量。

### 阶段 5.3 已实现范围（构建编排与受控 artifact）

- `DeliveryBatchBuildService.buildNext(owner, now)` 在领取租约后读取不可变快照、调用 `EpubGenerator` 生成确定性 EPUB 3（含内存结构校验），成功后先 `renewLease`，再以受控目录存储 artifact（`<batchId>/<随机尝试>.epub`，同目录临时文件原子移动），最后条件 `markReady` 写入文件名/SHA-256/大小/生成器版本/模板版本/相对位置并转 `READY`。生成/校验/存储失败仅在仍持有有效租约时条件 `markFailed` 记录稳定错误码（`EPUB_EMPTY_BATCH`/`EPUB_LIMIT_EXCEEDED`/`EPUB_TOO_LARGE`/`EPUB_GENERATION_FAILED`/`EPUB_STORAGE_FAILED`）；完成前失去租约或批次被取消时不覆盖既有状态并清理本次写入的 artifact，避免误删新持有者产物。续租在生成后、存储前执行，长耗时生成期间租约过期后旧持有者不能写 `READY`。
- 受保护下载 `GET /api/v1/delivery/batches/{id}/download` 只读取已登记元数据且状态不属于 `PLANNED`/`BUILDING` 的批次 artifact，并重新校验大小与 SHA-256；缺失、不可读、大小或哈希不符返回 410 `DELIVERY_EPUB_UNAVAILABLE`，未就绪返回 409 `DELIVERY_EPUB_NOT_READY`。下载不改变批次状态、不触发构建或发送邮件。
- artifact 目录由 `delivery.artifact-directory`（`DELIVERY_ARTIFACT_DIR`，默认 `data/epubs`；Compose 注入 `/var/lib/open-kindle-rss/epubs` 并位于 `app_data` 卷）配置；读取/删除拒绝绝对路径、反斜杠、空字符、越界路径与符号链接。阶段 7.1 的 `DeliveryPlanJob` 可在自动调度轮次内按 `build-batch-size` 有界调用 `buildNext`（默认关闭自动计划），当前仍无 artifact 清理保留策略。阶段 6 手动发送已在事务内登记 `delivery_attempt` 与批次发送租约（复用 `lease_owner`/`lease_until`，`delivery.send-lease-duration` 默认 2m、10s–1h），租约过期/缺失的 `SENDING` 在下次 `/send` 核对时转为 `UNCERTAIN`（attempt `UNKNOWN`）且不自动重发；阶段 7 自动调度须继续沿用租约、条件状态转换与错误码约束，不自动盲目重发。

## 3. Misfire 与时钟

数据库时间作为租约和状态时间比较基准，Java `Clock` 可注入以便确定性验证。设备/NAS 主机应启用时间同步。Quartz misfire 策略须按 job 类型区分：抓取任务可以运行过期工作但按并发上限节流；每日投递需要恢复原计划窗口或按明确补发策略执行，不能悄悄跳过或把窗口改成当前日。

任务积压时按每源/每用户公平策略分批，避免一次启动洪峰。日志记录计划触发时间、实际开始时间、misfire 补救决策和窗口版本。

## 4. 锁、租约与并发

- 单实例 Quartz 仍不能替代数据库幂等锁；每个资源通过状态条件更新和租约保护。
- 领取一项时写 lease_owner、lease_until、attempt_count；工作结束清除租约。作业运行上限应小于续租/恢复策略允许范围，长任务支持续租。
- 对 feed_source 的并发 poll 锁按 source_id；对 article_content 按 feed_entry_id；对 delivery_batch 按 batch_id。
- 不在持有 DB 行锁时等待外网或 SMTP。所有外部调用有超时。
- Quartz 集群模式开关默认关闭；启用时须配相同 scheduler name、clusterCheckin、共享 JobStore，并验证 NAS 多副本文件路径与附件访问。

## 5. 重试策略

- 分类为暂时可重试、明确不可重试、结果不确定。
- 暂时错误使用指数退避加随机抖动和最大尝试次数；各值配置化，依据目标服务器和邮件提供商限制确定，不在设计阶段臆定。
- 不可重试错误（无效 feed 格式、unsupported MIME、认证拒绝）进入明确终态并展示给用户。
- SMTP 结果不确定进入 UNKNOWN/UNCERTAIN，隔离自动重试。
- 超出最大尝试后进入 UNAVAILABLE/FAILED，保留手动重试入口但受限流和审计保护。

## 6. 重启恢复

应用启动后：

1. 验证配置与数据库迁移状态。
2. Quartz 从 JDBC JobStore 恢复已登记触发器。
3. 恢复流程扫描过期租约；POLLING/FETCHING/BUILDING 根据操作幂等性返回队列或终态。
4. SENDING 若没有明确 SMTP 结果转为 UNCERTAIN，不自动重发。
5. 建立定时计划时通过唯一 key upsert；计划调整写新版本，旧批次窗口保持不变。
6. 报告恢复数量和异常，不在启动阶段同步处理大量外网抓取。

## 7. 备份和调度数据

PostgreSQL 备份包括业务表、Quartz 表和 schema 版本。还需备份用户需要保留的已生成 EPUB 文件（如果配置为归档）及其元信息。恢复到另一个 NAS 后，确认时间区、SMTP secrets、挂载路径，避免 Quartz 误补发旧批次。恢复操作后默认暂停邮件自动投递，人工检查积压批次再启用。

阶段 7.2 已实现上述恢复暂停与人工核查机制（本项目候选）：迁移 `V7` 创建 `app.runtime_instance_state` 保存数据库侧随机实例令牌、`app.delivery_safety_state` 持久安全门控（默认暂停 `INITIAL_SAFE_DEFAULT`）与 `app.delivery_safety_event` 审计事件。应用启动时先比对数据库令牌与本地卷标记文件 `delivery.safety.instance-marker-file`（Compose 位于 `app_data` 卷 `/var/lib/open-kindle-rss/runtime/instance-token`）：首次初始化写入令牌；二者一致为正常启动；文件缺失/损坏（如恢复到新卷）或令牌不一致（如只恢复数据库备份）视为 `BACKUP_RESTORE_SUSPECTED`，暂停自动投递、写 `BACKUP_RESTORE_DETECTED` 审计与积压快照并轮换令牌重写文件。暂停持久化在数据库且只阻断自动计划扫描、自动构建与自动发送，手动端点不受影响；人工通过 `GET /api/v1/operations/delivery-safety` 核查当前用户各状态批次数量后，须在 `POST /api/v1/operations/delivery-safety/resume` 显式提交 `confirmBacklogReviewed=true` 且实例无 `SENDING` 批次才可恢复，恢复写 `MANUAL_RESUME` 审计与 `UNCERTAIN`/`SENDING` 快照，不自动重发 `UNCERTAIN` 批次。真实备份/恢复演练、跨 NAS 恢复与 NAS 关机实测仍未执行。

## 8. 故障注入验收

需覆盖进程在抓取中、EPUB 构建中、状态转 SENDING 前后退出；DB 短暂不可用；SMTP 明确拒绝和结果不确定；Quartz misfire；时区/DST 边界。验收标准见 docs/16。恢复完成前不得将“SMTP 不确定”自动标成已发送或失败。

## 9. 阶段 3 已实现范围（Feed 源轮询）

- **Quartz 配置**：`spring.quartz.job-store-type=jdbc`、`initialize-schema=never`、`driverDelegateClass=PostgreSQLDelegate`、`tablePrefix=quartz.qrtz_`、单实例 `isClustered=false`；表由 Flyway `V3__quartz_schema.sql` 管理。`PollingScheduleConfiguration` 注册持久化作业 `ingestion/source-poll-job` 与固定间隔触发器 `ingestion/source-poll-trigger`（相对启动延迟 `polling.initial-delay`，间隔 `polling.schedule-interval`，misfire 使用 `NEXT_WITH_REMAINING_COUNT`）。`@DisallowConcurrentExecution` 限制同一作业并发；`polling.enabled=false` 时不登记作业与触发器，手动刷新仍可用。
- **轮询应用服务**：`FeedPollService` 每次自动运行按 `next_poll_at` 领取最多 `polling.batch-size`（默认 10）个到期 `ACTIVE` 源，逐源处理并隔离失败；手动刷新 `POST /api/v1/subscriptions/{id}/refresh` 同步触发单个共享源，忽略 `next_poll_at` 但遵守租约与状态。网络抓取在数据库事务之外，成功/失败结果与 `poll_run` 回写在短事务内完成。
- **租约与恢复**：`JdbcFeedSourcePollStore` 以条件 `UPDATE` 写入 `poll_status=POLLING`、`lease_owner`、`lease_until`；租约过期（包括进程崩溃遗留的 `POLLING`）可被下一次自动运行重新领取。完成时清除租约，成功/304 重置失败计数并设置 `next_poll_at=now+schedule-interval`；可重试失败设置 `poll_status=RETRY_WAIT` 与指数退避（`polling.retry-base` 默认 5m、`polling.retry-max` 默认 6h、`polling.jitter-ratio` 默认 0.2）；永久失败标记源 `INVALID`。阶段 7.2 已实现独立 `RecoveryJob`；对轮询租约它只统计报告过期/缺失 `POLLING` 数量，过期租约仍由轮询查询直接回收；崩溃中断的 `poll_run` 占位记录保持 `FAILED`。
- **配置边界**：`PollingProperties` 启动时校验：`schedule-interval` 10s–24h、`initial-delay` 0–1h、`batch-size` 1–500、`lease-duration` 10s–1h、`retry-base` ≥1s、`retry-max` ≥ `retry-base`、`jitter-ratio` 0–0.5。默认值均为本项目候选配置。
- **验证现状**：`QuartzSchedulingIntegrationTest` 验证启用自动轮询时作业/触发器写入并可从 `quartz.qrtz_*` 读取；`PollingIntegrationTest` 验证租约并发阻断、过期租约恢复与重复轮询幂等。尚未执行真实进程在抓取中退出的故障注入、Quartz misfire 实测、集群模式或多副本验证；多实例部署前必须单独验证集群锁语义（当前默认单实例）。

## 10. 阶段 4.1 已实现范围（正文抓取调度）

- `ContentScheduleConfiguration` 注册持久化作业 `content/article-fetch-job` 与固定间隔触发器 `content/article-fetch-trigger`（相对启动延迟 `content.fetch.initial-delay`，间隔 `content.fetch.schedule-interval`，misfire 使用 `NEXT_WITH_REMAINING_COUNT`），由 `content.fetch.enabled` 控制是否登记；作业带 `@DisallowConcurrentExecution`，只调用 `ArticleContentService.fetchDue()`。
- `JdbcArticleContentStore` 为尚无记录的 `feed_entry` 补建 `PENDING`，以 `FOR UPDATE SKIP LOCKED` 原子领取到期 `PENDING`/`RETRY_WAIT` 或租约过期 `FETCHING` 任务并更新 `lease_owner`/`lease_until`/`attempt_count`；抓取、提取与净化在数据库事务外执行，完成后以 `lease_owner` + `FETCHING` 条件更新回写。每次自动运行生成独立租约持有者 ID，手动重试清空租约后旧任务不能覆盖结果。
- 可重试失败按 `content.fetch.retry-base` 指数退避、`retry-max` 封顶并加抖动，达到 `max-attempts` 后进入 `UNAVAILABLE`；永久失败与无原文 URL 直接 `UNAVAILABLE`。阶段 7.2 已实现独立恢复作业：它只统计报告过期/缺失 `FETCHING` 租约数量，过期租约仍由领取查询回收，恢复作业不改写正文状态；按来源并发限流仍未实现；多实例前仍需单独验证调度锁语义（当前默认单实例）。

## 11. 阶段 7.1 已实现范围（自动投递计划调度薄片）

- **配置与注册**：`DeliveryAutomationProperties` 绑定 `delivery.automation.*`（`DELIVERY_AUTOMATION_*`）：`enabled=false`、`auto-send-enabled=false`、`schedule-interval=1m`（10s–24h）、`initial-delay=30s`（0–1h）、`plan-batch-size=20`（1–500）、`build-batch-size=10`（1–100）、`send-batch-size=5`（1–100）；启动时校验范围且 `auto-send-enabled=true` 要求 `enabled=true`。`DeliveryScheduleConfiguration` 仅在 `delivery.automation.enabled=true` 时注册持久化 Quartz 作业 `delivery/delivery-plan-job` 与固定间隔触发器 `delivery/delivery-plan-trigger`（misfire `NEXT_WITH_REMAINING_COUNT`）；`DeliveryPlanJob` 带 `@DisallowConcurrentExecution`，仅调用 `DeliveryAutomationService.runDue()`。默认关闭时不登记作业/触发器，手动批次/发送端点不受影响。
- **持久窗口游标**：Flyway `V6__delivery_schedule_cursor_and_run.sql` 在 `app.delivery_plan` 增加可空 `next_window_start`/`next_window_end`（CHECK 同时为空或同时存在且区间有效）及部分索引；新增 `app.delivery_schedule_run` 记录窗口结果。保存计划时：首次启用、重新启用、时区/本地时间/窗口策略变化从保存时刻后下一个本地日边界计算游标；已启用计划的其他编辑保留既有游标；禁用清空游标；保存仍递增 `plan_version`。迁移前已启用且无游标的计划在首次自动扫描时初始化到下一个本地日边界，不回填历史窗口。
- **逐窗口补处理与幂等**：`DeliveryAutomationService.run(now)` 扫描最多 `plan-batch-size` 个到期/未初始化计划；每个计划在事务内 `FOR UPDATE` 锁计划行，每次只推进一个待处理窗口：以持久窗口（而非当前日）调用 `DeliveryBatchService.createScheduledForWindow`（校验窗口符合当前计划策略与本地时间），新建或命中既有 `(user_id, window_start, window_end, plan_version)` 批次，写入 `delivery_schedule_run`（`BATCH_CREATED`/`BATCH_EXISTING`/`WINDOW_EMPTY`，空窗口同样记录），再以期望 `plan_version` 与窗口终点条件推进游标。misfire/关机期间每个原窗口按后续轮次逐窗口补处理，不静默跳过也不把窗口改成当前日；每轮处理量由计划数上限与每计划单窗口节流，更完整积压恢复/人工干预策略留待后续恢复薄片。
- **日志与决策**：窗口处理日志记录 `userId`、`planVersion`、原窗口起止、计划触发时间、实际开始时间、`lateSeconds`、`misfireRecovery`（实际开始晚于窗口终点超过一个调度间隔）、`decision=PRESERVE_PLANNED_WINDOW`、结果与批次 ID；不输出收件邮箱、正文、artifact 路径、附件字节或 SMTP 凭据。异常仅记录异常类名与稳定错误码，并隔离单计划/单构建/单发送失败。
- **自动构建与可选自动发送**：每次扫描窗口后按 `build-batch-size` 有界调用既有 `DeliveryBatchBuildService.buildNext`（保留租约/过期构建回收/失败清理语义）；仅在 `auto-send-enabled=true` 时按 `send-batch-size` 查询 `SCHEDULED/READY` 批次（连接当前 `enabled=true` 的计划，避免暂停计划的遗留批次占满窗口），发送前再次确认计划存在且启用，再调用既有 `DeliveryBatchSendService.send(userId, batchId, false)`。发送结果仍由既有状态机写入；`UNCERTAIN` 不会被自动重发，`SENT`/`FAILED` 等终态不会自动重试，并发状态变化/取消按既有 409 跳过并记录日志。默认关闭自动发送且自动计划本身默认关闭。
- **后续实现**：独立 `RecoveryJob` 与备份恢复后自动投递默认暂停的持久门控已由阶段 7.2 补充（见第 12 节）；artifact/数据清理 dry-run 与保留策略已由阶段 7.3 补充（见第 13 节）；只读运维状态/指标摘要后端已由阶段 7.4 补充（见第 14 节）；跨窗口积压限速/人工释放已由阶段 7.5 补充（见第 15 节）；运维前端页面、真实进程重启/misfire/多实例集群验证仍待后续薄片；`DAILY_V1` 的“当天”归属、DST/迟到内容/空窗口是否发送等原版语义（V-06/V-07/V-08/V-10）仍为 TBD；当前空窗口记录 `WINDOW_EMPTY` 的行为为本项目候选默认值。

## 12. 阶段 7.2 已实现范围（恢复作业与备份恢复安全门控）

- **配置与注册**：`DeliverySafetyProperties` 绑定 `delivery.safety.instance-marker-file`（`DELIVERY_SAFETY_INSTANCE_MARKER_FILE`，默认 `data/runtime/instance-token`，非空且 ≤1024 字符、不含 NUL）；`OperationsRecoveryProperties` 绑定 `operations.recovery.*`：`enabled=true`（`OPERATIONS_RECOVERY_ENABLED`，测试基类覆盖为 `false`）、`schedule-interval=5m`（10s–24h）、`initial-delay=30s`（0–1h）、`batch-size=100`（1–1000），启动时校验范围。`RecoveryScheduleConfiguration` 在 `operations.recovery.enabled=true`（默认）时注册持久化 Quartz 作业 `operations/recovery-job` 与固定间隔触发器 `operations/recovery-trigger`（`NEXT_WITH_REMAINING_COUNT`）；`RecoveryJob` 带 `@DisallowConcurrentExecution`，只调用 `RecoveryService.runDue()`。关闭周期作业不影响启动恢复与手动 `/operations/recovery/run`。
- **启动恢复流程**：`RecoveryStartupRunner` 在 Spring 上下文就绪后立即执行（不等待 Quartz 首次触发）：先调用 `DeliverySafetyService.verifyInstanceMarker()` 核对实例标记（初始化/匹配/疑似恢复），再以同一时钟执行一次 `RecoveryService.run(now)` 并记录计数日志；任一步异常仅记录异常类型并隔离，避免阻断 readiness。启动扫描不抓取外网、不发送邮件、不自动重发任何批次。
- **安全门控与审计持久化**：迁移 `V7` 创建 `runtime_instance_state`、`delivery_safety_state`（单例行默认 `auto_delivery_paused=true`/`INITIAL_SAFE_DEFAULT`）与 `delivery_safety_event`（写入初始 `INITIAL_PAUSED` 事件）；`DeliverySafetyService` 在事务内锁门控行更新状态并追加审计事件与当时全局 `UNCERTAIN`/`SENDING` 计数快照，人工暂停/恢复记录操作者用户 ID，系统事件不记录操作者。暂停/恢复为实例级；`DeliveryAutomationService` 在 `enabled` 后先检查 `isAutomationPaused()`，暂停时返回空结果并记录 `AUTO_DELIVERY_PAUSED`，不扫描窗口、不构建、不发送；门控查询异常时返回失败计数而不继续自动调度；手动批次/发送端点不受影响。
- **疑似备份恢复检测**：`verifyInstanceMarker()` 在数据库无令牌时初始化随机 UUID 并原子写入本地标记文件；数据库与文件令牌一致时返回 `MATCHED` 不轮换；文件缺失/损坏/非法或与数据库不一致时保守判定 `BACKUP_RESTORE_SUSPECTED`，在事务内锁门控行、暂停自动投递（`BACKUP_RESTORE_SUSPECTED`）、写 `BACKUP_RESTORE_DETECTED` 事件与积压快照、轮换数据库令牌，随后原子重写本地标记文件（同目录临时文件 + 原子移动，不支持时回退普通替换）。日志只记录是否可读与结果，不输出令牌、邮箱、正文或 secret。标记文件写入失败被隔离并只记录异常类型，下一次启动会保守判定为疑似恢复。
- **恢复扫描**：`RecoveryService.run(now)` 通过 application 端口统计过期或缺失租约的 `POLLING` 源、`FETCHING` 正文与 `BUILDING` 批次（只报告，由既有领取查询回收）；按 `batch-size` 上限查询过期/缺失租约的 `SENDING` 批次（跨用户，按 `lease_until NULLS FIRST, id ASC`），逐个调用既有 `DeliveryBatchStore.reconcileStaleSending` 将当前 `SENDING` 尝试转 `UNKNOWN`（`SMTP_RESULT_UNKNOWN`）、批次转 `UNCERTAIN` 并清租约；绝不调用 `MailSender`、不自动重发 `UNCERTAIN` 或终态批次。单个扫描/批次异常被隔离并计入 `failures`；未处理完的过期 `SENDING` 由后续扫描继续处理。原过期轮询/正文/构建租约仍分别由轮询、正文与构建领取查询回收，恢复作业不与正在续租/完成的工作竞争。
- **人工核查/恢复 API**：`OperationsController` 提供 `GET /api/v1/operations/delivery-safety`、`POST /api/v1/operations/delivery-safety/pause`、`POST /api/v1/operations/delivery-safety/resume`、`POST /api/v1/operations/recovery/run`，均受全局会话与 CSRF 保护；恢复必须 `confirmBacklogReviewed=true` 且实例无 `SENDING` 批次，否则 409 `DELIVERY_SAFETY_CONFIRMATION_REQUIRED`/`DELIVERY_SAFETY_SENDING_IN_PROGRESS`；批次计数按当前用户隔离；契约见 docs/06 第 7 节，OpenAPI 契约快照已同步为 8 标签/30 路径/37 操作/61 schema。
- **验证现状与未实现**：`DeliverySafetyIntegrationTest` 覆盖 API 认证/CSRF、确认缺失 409、`SENDING` 拒绝恢复、成功恢复审计与快照、幂等、暂停；`DeliverySafetyStartupIntegrationTest` 使用独立嵌入式 PostgreSQL 覆盖标记初始化、匹配不轮换、缺失与不一致触发暂停/轮换/事件且日志不泄露令牌；`RecoveryIntegrationTest` 覆盖跨用户过期 `SENDING` 核对、有效租约保留、其它过期租约仅报告、`batch-size` 分批与 `MailSender` 零交互；`DeliveryAutomationAutoSendIntegrationTest` 新增暂停门控阻止自动窗口/构建/发送；`QuartzSchedulingIntegrationTest` 验证 `recovery-job`/`recovery-trigger` 持久注册与 misfire；`DatabaseMigrationIntegrationTest` 扩展至 10 项覆盖 V7 三表约束/注释/NO ACTION 外键/索引。真实进程重启/崩溃、Quartz misfire 实测、真实备份恢复演练、NAS 卷权限、容器与外部 SMTP/Kindle 仍未验证；跨窗口积压限速/人工释放、artifact 清理 dry-run/保留策略、指标面板与运维页面仍待后续薄片；`management` 健康/指标端点未新增安全门控专用指标。

## 13. 阶段 7.3 已实现范围（数据与 EPUB artifact 清理 dry-run / 保留策略）

- **配置与注册**：`OperationsCleanupProperties` 绑定 `operations.cleanup.*`（`OPERATIONS_CLEANUP_*`）：`enabled=false`（测试基类覆盖为 `false`）、`schedule-interval=24h`（1h–7d）、`initial-delay=1m`（0–1h）、`batch-size=100`（1–1000），六类独立保留期 `retention.login-tokens`/`sessions`/`poll-runs` 默认 30d、`article-contents` 180d、`feed-entries` 365d、`artifacts` 90d，范围均 1h–3650d；启动时校验范围。`CleanupScheduleConfiguration` 仅在 `operations.cleanup.enabled=true` 时注册持久化 Quartz 作业 `cleanup-job` 与固定间隔触发器 `cleanup-trigger`（组 `operations`，`NEXT_WITH_REMAINING_COUNT`）；默认关闭时不登记任何作业/触发器。`CleanupJob` 带 `@DisallowConcurrentExecution`，只调用 `OperationsCleanupService.dryRunScheduled()`，即使被触发也绝不删除数据。
- **安全清理规则**：`OperationsCleanupService` 以 `runAt` 计算每类微秒截断截止时间（`runAt - retention`），按登录令牌 → 会话 → 已完成轮询 → 正文载荷 → Feed 条目 → 终态 artifact 顺序逐类调用各模块 application 端口并隔离单项异常计入 `failures`。登录令牌仅删除 `expires_at < cutoff`；会话仅删除 `expires_at < cutoff` 或已撤销 `revoked_at < cutoff`；轮询记录仅删除 `finished_at IS NOT NULL AND finished_at < cutoff`；正文仅清空 `READY`/`UNAVAILABLE` 且 `updated_at < cutoff` 且有载荷的记录（事务内锁正文行与条目行、重新校验保护条件，跳过任何 `favorite` 与处于 `PLANNED`/`BUILDING`/`READY`/`SENDING`/`UNCERTAIN` 批次的 `delivery_batch_item` 引用，置 `UNAVAILABLE`、清空正文/提取器/抓取时间/租约、`last_error_code=CONTENT_RETENTION_EXPIRED`、`updated_at=now`，并清 `feed_entry.content_hash`，绝不删除正文行）；Feed 条目仅删除 `first_seen_at < cutoff` 且无任何 `favorite`、无任何状态 `delivery_batch_item` 引用、无 `PENDING`/`FETCHING`/`RETRY_WAIT` 非终态正文的条目，事务内锁条目/正文行后先删 `article_content` 再删 `feed_entry`（不依赖数据库级联）；artifact 仅处理 `SENT`/`PARTIAL`/`FAILED`/`CANCELLED` 终态、`artifact_location IS NOT NULL`、`artifact_purged_at IS NULL` 且 `COALESCE(sent_at, ready_at, created_at) < cutoff` 的批次，调用 `EpubArtifactStore.deleteIfPresent` 在受控目录幂等删除普通文件（不存在视为成功；非法/越界/符号链接/目录/I/O 失败返回 false），仅删除成功后条件 `markArtifactPurged` 写 `artifact_purged_at=now` 并清 `artifact_location`；保留其余所有非终态与 `UNCERTAIN` 批次文件。
- **API 与审计**：`OperationsController` 提供受认证/CSRF 保护的 `POST /api/v1/operations/cleanup/dry-run` 与 `POST /api/v1/operations/cleanup/apply`（apply 必须显式 `{"confirmApply":true}`，否则 409 `CLEANUP_CONFIRMATION_REQUIRED`）；响应为不含邮箱/令牌/正文/artifact 路径的 `CleanupRunReport`，每类含候选总数、最多 `batch-size` 个候选 UUID、截断标志、受影响数与失败数。每次 dry-run/apply（含周期 dry-run）写 `app.cleanup_run` 审计（`mode`、`trigger_type`、可空 `actor_user_id`、`batch_size`、起止时间、六类候选/受影响计数、`failures`，受 CHECK 约束保证 dry-run 受影响恒为 0、受影响不超过候选、人工必带操作者、周期只能 dry-run、外键 NO ACTION）；日志仅记录运行 UUID、模式、触发、计数与异常类名。
- **验证现状与未实现**：`CleanupIntegrationTest`（2 项，嵌入式 PostgreSQL 17.12.0 + MockMvc）验证未认证 401、缺 CSRF 403、dry-run 列出各类候选且不改数据/文件并写审计、apply 未确认 409、确认后按 `batch-size` 删除过期令牌/会话/已完成轮询、清空合格正文并标记保留期过期/清 `content_hash`、同事务删除合格条目与正文、删除终态 artifact 文件并写清理标记、重复运行推进剩余批次、收藏/任意批次引用/非终态正文/未到期数据与 `UNCERTAIN`/`SENDING`/`READY` 批次受保护、响应与审计不含邮箱/正文/路径、周期 dry-run 不删除且写系统审计；`CleanupQuartzSchedulingIntegrationTest` 在独立实例验证显式启用时 `cleanup-job`/`cleanup-trigger` 持久化写入 `quartz.qrtz_*` 与永不删除契约；`CleanupScheduleConfigurationTest`、`OperationsCleanupPropertiesTest` 与 `FilesystemEpubArtifactStoreTest` 覆盖开关/范围/幂等删除与路径安全；真实 NAS 磁盘压力、真实大规模数据量查询计划与容器/故障注入未执行（受控临时文件清理于阶段 7.7 实现，见第 17 节）。

## 14. 阶段 7.4 已实现范围（运维状态与指标摘要后端）

- **只读状态 API**：`OperationsController` 新增受全局会话保护、无需 CSRF 的只读 `GET /api/v1/operations/status`，由 `OperationsStatusService.statusForUser(userId)` 聚合：`scheduler`（`QuartzSchedulerStatusReader` 查询 Quartz `Scheduler` 是否已启动、未关闭且非 standby，已注册作业/触发器数量与最早下一触发时间；异常或缺失时降级为 `running=false`/零计数/空时间，日志只记异常类名）、`automation`（轮询、正文抓取、自动投递、自动发送、恢复作业与清理作业配置开关）、`feeds`（`JdbcFeedSourcePollStore.statusSummary` 单条 SQL 统计总数/ACTIVE/DISABLED/INVALID/IDLE/POLLING/RETRY_WAIT/失败来源/过期轮询租约）、`content`（`JdbcArticleContentStore.statusSummary` 统计 PENDING/FETCHING/READY/UNAVAILABLE/RETRY_WAIT 与过期抓取租约）、`deliverySafety`（复用 `DeliverySafetyService.statusForUser`，门控与当前会话用户各状态批次计数）、`mail`（`SmtpMailConfigurationStatusProvider` 仅返回主机/非占位发件地址/整体就绪布尔值，不连接 SMTP、不返回值）、`storage`（`FileStoreStorageStatusReader` 用 `Files.getFileStore` 只读探测 artifact 目录与 `java.io.tmpdir` 所在卷，目标目录不存在时沿父目录查找，不创建目录、不返回路径，失败返回 `available=false` 与 0）、`latestCleanup`（`JdbcCleanupAuditStore.findLatest()` 读取 `cleanup_run` 最近一条的元数据与各类候选/受影响汇总，无记录为 `null`）。无新增迁移或配置项。
- **脱敏与边界**：状态摘要只含计数、枚举、UTC 时间与布尔标志，不返回邮箱、正文、令牌、SMTP 主机/用户名/密码/发件地址、Feed URL、错误明细、artifact/临时目录路径或备份内容；不公开 Actuator 详细端点，不触发抓取、邮件、清理或任何状态写入。阶段 7.4 时最近备份时间/是否过期暂无持久数据来源，本薄片不伪造该字段，也未单列临时文件容量（用户隐私删除、受控临时文件清理与备份时间可见性分别于阶段 7.6/7.7/7.8 实现，见 §16/§17/§18）。
- **验证现状与未实现**：`OperationsStatusIntegrationTest`（2 项，嵌入式 PostgreSQL 17.12.0 + MockMvc）验证未认证 401、认证后 200 与按当前用户隔离批次计数、门控/Feed 失败与过期轮询租约/正文各状态与过期抓取租约/最近清理摘要/Quartz 计数/SMTP 配置布尔/存储容量结构，并断言响应不含邮箱、正文、`secret`、artifact 目录路径或 SMTP 主机；`QuartzSchedulerStatusReaderTest`（2 项）覆盖运行计数、最早下一触发时间与 standby/异常/空调度器安全降级；`SmtpMailConfigurationStatusProviderTest`（2 项）覆盖配置布尔判定且不泄露主机/用户名/密码/发件地址；`OpenApiIntegrationTest` 与快照同步为 8 标签/33 路径/40 操作/73 schema。真实 Quartz standby 运维切换、容器卷容量变化、磁盘不足、故障注入与运维前端页面未验证。

## 15. 阶段 7.5 已实现范围（跨窗口积压限速与人工释放）

- **阈值与配置**：`DeliveryAutomationProperties` 新增 `delivery.automation.max-backlog-windows`（`DELIVERY_AUTOMATION_MAX_BACKLOG_WINDOWS`，默认 `3`，范围 `1`–`365`，启动时校验）。默认值使 2 天关机补跑（最多 3 个到期窗口）仍可自动完成，超过阈值转人工确认；阈值为本项目候选默认值，原版积压策略仍为 TBD。
- **到期窗口计数**：`DeliveryWindowPolicy.countDueWindows(windowEnd, localTime, zone, now)` 按计划时区统计从原窗口终点起已到期的连续未处理窗口数（`DAILY_V1` 按本地日期差 O(1) 计算；当天本地 `localTime` 边界前结束于前一天，DST 下按日期边界计数，不跳过窗口、不改写窗口）。`DeliveryBacklogService` 与 `DeliveryAutomationService` 共用该计算。
- **积压挂起**：`DeliveryAutomationService.processPlanWindow` 在事务内锁计划行后，若到期未处理窗口数 `pendingWindows > max-backlog-windows` 且当前窗口终点未被 `backlog_released_through` 覆盖（即无释放水位或 `nextWindowEnd` 晚于水位），调用 `DeliveryPlanStore.markBacklogHold(userId, now)` 写入 `backlog_hold_since` 并返回 `HELD`：保留原窗口游标、不创建批次、不写入 `delivery_schedule_run`、不静默跳过、不计入窗口处理；本轮不阻断后续构建/自动发送。日志记录 `decision=BACKLOG_HOLD`、`pendingWindows`、`maxBacklogWindows` 与原窗口信息，不输出邮箱/正文/路径。`findDueSchedules` 排除 `backlog_hold_since IS NOT NULL` 的计划，已挂起计划不再占用后续扫描批次，也不重复写挂起日志；`DeliveryAutomationRunResult` 增加 `heldBacklogPlans` 计数（保留旧 8 参兼容构造器），运行摘要日志同步输出 `heldBacklogPlans`。
- **持久化（迁移 `V9`）**：`V9__delivery_backlog_hold_and_release.sql` 为 `app.delivery_plan` 增加可空 `backlog_hold_since`/`backlog_released_through` 与 CHECK `ck_delivery_plan_backlog_state`（任一非空时要求 `enabled=true AND next_window_end IS NOT NULL`），并新建 `app.delivery_backlog_release` 审计表（7 列：`id`、`user_id`、`plan_version`、`released_through`、`pending_windows`、`actor_user_id`、`released_at`；CHECK `plan_version > 0`/`pending_windows > 0`；两个用户外键保持 NO ACTION；索引 `(user_id, released_at DESC)`；表/列中文注释）。
- **释放语义**：`DeliveryBacklogService.releaseForUser(actorUserId, confirmBacklogReviewed)` 在未确认时先返回 409 `DELIVERY_BACKLOG_CONFIRMATION_REQUIRED`；确认后在事务内 `lockByUserId` 锁计划（不存在 404 `DELIVERY_PLAN_NOT_FOUND`），仅在计划当前处于积压挂起（`backlogHoldSince != null` 或到期窗口数超阈值且未被释放水位覆盖）时调用 `releaseBacklog` 写入 `backlog_released_through=now` 并清空 `backlog_hold_since`，追加一条 `DeliveryBacklogRelease` 审计并记录脱敏日志；未处于挂起时幂等返回当前摘要且不写审计。释放仅解除该计划的积压挂起，不解除实例级安全门控、不发送/重发任何批次；释放后自动调度按原计划窗口每轮推进一个窗口继续逐窗口补处理，直到窗口终点越过释放水位，游标推进越过水位时 `advanceSchedule` 清除 `backlog_released_through`。
- **计划保存语义**：仅修改收件邮箱等非调度字段时保留游标与积压挂起/释放状态（避免通过改邮箱绕过人工确认）；修改时区、本地时间、窗口策略、禁用或重新启用时按既有规则重算/清空游标，并同时清空积压挂起与释放水位。
- **API 与脱敏**：`OperationsController` 新增受全局会话保护的只读 `GET /api/v1/operations/delivery-backlog`（无需 CSRF）与受会话+CSRF 保护的 `POST /api/v1/operations/delivery-backlog/release`（请求体 `{"confirmBacklogReviewed": boolean}`）；返回 `DeliveryBacklogStatus` 仅含观测时间、计划配置/启用布尔、下一原窗口起止、阈值、到期窗口数、挂起布尔、挂起时间、最近释放水位与最近释放时间，不含邮箱、正文或 artifact 路径。契约见 docs/06 第 7 节，OpenAPI 快照同步为 8 标签/35 路径/42 操作/75 schema。
- **验证现状与未实现**：`DeliveryBacklogIntegrationTest`（4 项，嵌入式 PostgreSQL 17.12.0 + MockMvc + mock `MailSender`）验证未认证 401、缺 CSRF 403、确认缺失/`false` 409 且确认校验先于计划存在性、未配置计划 404、5 个到期窗口超过默认阈值 3 时挂起（不建批次/不写窗口处理记录/不发送）、已挂起计划被后续扫描排除、状态摘要与释放响应脱敏、实际释放写审计并清除挂起、重复释放幂等不重复审计、释放后按原窗口逐窗口补处理（窗口起止不变，首窗创建批次、其余空窗口记录）、用户隔离、释放不解除实例级安全门控、仅改邮箱保留积压状态而规则变更/禁用清空；`DeliveryAutomationPropertiesTest` 扩展阈值默认/边界/非法校验；`DeliveryWindowPolicyTest` 扩展到期窗口计数边界与时区；`DatabaseMigrationIntegrationTest` 扩展至 12 项覆盖 `V1`–`V9`、`delivery_backlog_release` 7 列/CHECK/中文注释/NO ACTION 外键/索引与 `delivery_plan` 积压列 CHECK；`OpenApiIntegrationTest` 更新路径、schema、安全头与快照。真实长时间关机跨多日积压、真实进程重启/Quartz misfire 实测、多实例/容器/NAS 环境与运维前端页面仍未验证。

## 16. 阶段 7.6 已实现范围（用户隐私删除后端）

- **预检与显式确认 API**：`OperationsController` 新增受全局会话保护的只读 `GET /api/v1/operations/privacy/deletion-preview`（无需 CSRF）与受会话+CSRF 保护的 `POST /api/v1/operations/privacy/delete`。预检由 `UserPrivacyDeletionService.previewForUser` 只读汇总当前会话用户的登录令牌、会话、订阅/分组、过滤规则、收藏、投递计划/批次/条目快照/尝试/自动调度记录/积压释放审计、将解除的跨用户重发关联与 artifact 文件数量，返回 `PrivacyDeletionPreview`，不含邮箱、姓名、正文、令牌或路径，不删除文件、不修改数据。删除端点请求体 `{"confirmDelete": boolean}` 必须显式 `confirmDelete=true`，否则返回 409 `PRIVACY_DELETION_CONFIRMATION_REQUIRED` 且不修改任何数据；成功返回 `PrivacyDeletionReport`（删除时间、`accountAnonymized=true` 与各类别实际删除/解除计数），契约见 docs/06 第 7 节，OpenAPI 快照同步为 8 标签/37 路径/44 操作/78 schema。
- **锁顺序与拒绝语义**：`UserPrivacyDeletionService.deleteForUser` 在单事务内先调用 `DeliveryPrivacyDeletionStore.lockAndSummarize`（`JdbcDeliveryPrivacyDeletionStore` 按 `delivery_plan`→`delivery_batch` 顺序 `SELECT ... FOR UPDATE` 锁行），若当前用户存在任一 `BUILDING`/`SENDING` 批次返回 409 `PRIVACY_DELETION_IN_PROGRESS` 且不修改数据；随后调用 `UserAccountStore.lockActiveById`（`AppUserRepository.findByIdForUpdate` 悲观写锁且仅 `ACTIVE` 返回 true）串行化同一用户并发删除，重复或已停用账号返回 401 `UNAUTHENTICATED`。先锁计划/批次再锁用户行与自动调度加锁顺序一致，避免并发删除与自动窗口推进互相死锁或重复写审计唯一键。
- **artifact 只读预检与保守失败语义**：删除文件前先对当前用户全部受控 artifact 位置调用 `EpubArtifactStore.isDeletable` 只读检查（拒绝越界路径、符号链接、目录或不可读/不安全位置）；任一不可安全删除即返回 409 `PRIVACY_DELETION_ARTIFACT_FAILED`，此时数据库与文件均未修改。预检全部通过后才逐个 `deleteIfPresent` 删除文件再执行数据库删除；若预检后在极端删除 I/O 失败，抛出 409 使数据库事务整体回滚，但此前已删除的 artifact 文件不会自动恢复（保守故障语义，需人工排查文件与数据库一致性）。
- **删除顺序与跨用户关联**：确认后按依赖顺序显式删除（不使用数据库级联删除）：`filter_rule`→`favorite`→`subscription`→`user_feed_group`→投递数据→`login_token`→`user_session`→`app_user` 匿名停用。投递数据由 `DeliveryPrivacyDeletionStore.deleteAllForUser` 先解除其他用户批次指向当前用户批次的重发审计关联（`resent_from_batch_id` 置空并记录解除数量，满足 NO ACTION 外键）、清空当前用户批次之间的重发引用，再删除 `delivery_schedule_run`（`user_id` 为本人或 `batch_id` 引用本人批次）、`delivery_backlog_release`（`user_id` 或 `actor_user_id` 为本人）、`delivery_attempt`、`delivery_batch_item`、`delivery_batch` 与 `delivery_plan`。`app_user` 不物理删除而是不可逆匿名停用墓碑：清空 `display_name`、`email_normalized` 改为 `deleted+<uuid>@deleted.invalid`、状态 `DISABLED`、保留同一 UUID 行以维持实例级审计（`delivery_safety_state.last_resumed_by_user_id`、`delivery_safety_event.actor_user_id`、`cleanup_run.actor_user_id` 等）的 NO ACTION 外键。共享 `FeedSource`/`FeedEntry`/`article_content` 与其他用户数据保持不变；当前会话随 `user_session` 删除失效，原邮箱再次请求 magic link 仍统一 202 且不会创建令牌或恢复旧账号（允许列表按既有语义处理）。
- **脱敏审计**：迁移 `V10__privacy_deletion_audit.sql` 新建 `app.privacy_deletion_audit`（17 列：`id`、`user_id` 唯一、`deleted_at` + 14 个非负计数列，含 `delivery_resend_links_unlinked`；`user_id` 外键 NO ACTION、CHECK 非负、`deleted_at DESC` 索引、中文注释）；同一事务写入一条仅含用户 UUID、删除时间与计数的记录，不保存邮箱、姓名、正文、令牌、错误明细或路径。响应、日志与审计均不含敏感值。
- **验证现状与未实现**：`PrivacyDeletionIntegrationTest`（3 项，嵌入式 PostgreSQL 17.12.0 + MockMvc + 临时 artifact 目录）验证未认证 401、缺 CSRF 403、`confirmDelete` 缺失/`false` 409 且预检只读、`BUILDING`/`SENDING` 409 且数据库/文件不变、符号链接 artifact 预检 409 且数据库/文件不变、确认删除仅清理当前用户个人数据与 artifact、匿名停用墓碑保留 UUID、共享来源/条目/正文与其他用户数据保留、解除其他用户批次重发关联并计数、写入脱敏审计且响应/日志/审计不含邮箱/姓名/正文/令牌/签名值、原会话失效且原邮箱再次 magic link 统一 202 不建令牌/不恢复旧账号；`FilesystemEpubArtifactStoreTest` 扩展 `isDeletable`；`DatabaseMigrationIntegrationTest` 扩展至 13 项覆盖 `V1`–`V10` 与 `privacy_deletion_audit` 17 列/CHECK/唯一键/中文注释/NO ACTION 外键/索引；`OpenApiIntegrationTest` 更新路径、schema、安全方案与 CSRF 断言。真实 Docker/浏览器/独立日志审查、真实备份副本中个人数据的过期清理与原版账户删除语义未验证。

## 17. 阶段 7.7 已实现范围（受控遗留临时文件清理后端）

- **范围修正与配置**：按代码证据，当前正文/Feed 抓取均在内存处理，不存在文档早期假设的“抓取临时目录”或磁盘抓取临时文件；实际仅两处本应用创建的临时文件：`FilesystemEpubArtifactStore.store` 在 artifact 根下 `<batchUuid>/` 使用 `Files.createTempFile(directory, ".tmp-", ".epub")` 的原子写入临时文件，以及 `DeliverySafetyService.writeMarkerFile` 在实例标记文件同目录使用 `Files.createTempFile(parent, "instance-token-", ".tmp")` 的原子写入临时文件。新增 `operations.cleanup.retention.temp-files`（`OPERATIONS_CLEANUP_RETENTION_TEMP_FILES`，默认 `1d`，范围 `1h`–`3650d`）纳入既有 `operations.cleanup.*` 校验；默认值 1 天为本项目候选策略，原版语义仍为 TBD。文档中“旧临时文件（抓取临时目录）”统一修正为本受控应用临时文件范围。
- **端口与适配器**：`delivery.application` 新增 `TempFileCleanupStore` 端口（`countStaleTemporaryFiles`/`findStaleTemporaryFiles`/`deleteStaleTemporaryFile`）与 `TempFileCleanupCandidate`（不透明候选 UUID、`scope=ARTIFACT|INSTANCE_MARKER`、仅服务端内部使用的受控相对位置，`toString()` 不输出路径）；`delivery.adapter.storage.FilesystemTempFileCleanupStore` 只扫描受控根目录中 UUID 命名批次子目录内的 `.tmp-*.epub` 与实例标记同目录的 `instance-token-*.tmp`，仅匹配普通文件且修改时间早于 cutoff，拒绝/跳过符号链接、非目录、非 UUID 批次目录、非匹配文件与目录；不递归、不跟随符号链接；候选 ID 由受控相对位置确定性派生（`UUID.nameUUIDFromBytes`）；按修改时间升序与候选 ID 排序后截取 `batch-size`；dry-run 只读。删除前重新校验候选 ID 与 scope/相对路径一致性、父目录为非符号链接目录、目标为普通非符号链接文件且修改时间仍早于 cutoff，文件已不存在视为幂等成功，非法/篡改/越界/非匹配/I/O 失败返回 false。
- **清理编排与审计**：`OperationsCleanupService` 在终态 artifact 之后追加 `tempFiles` 类别，先统计候选总数与列出最多 `batch-size` 个候选 ID；apply 逐个重新校验删除，返回 false 或异常均计入对应类别 `failedCount` 与总 `failures`，不中断其他候选；`CleanupRunReport` 增加 `tempFiles` 类别结果；`JdbcCleanupAuditStore` 写入/读取扩展 `temp_file_candidates`/`temp_file_affected`（迁移 `V11__cleanup_temp_file_audit.sql` 先以 `DEFAULT 0` 兼容既有行后移除默认值，升级 `cleanup_run` 为 22 列并重建非负、受影响不超过候选、dry-run 零受影响三个 CHECK，更新表/列中文注释；`findLatest()` 汇总纳入新两列）；响应/审计/日志仍不含路径、临时文件名、邮箱、令牌或正文。`OperationsController` 两个清理端点 Swagger 描述同步为数据、artifact 与受控临时文件，仍复用 `confirmApply=true`、认证与 CSRF 保护，无新增路径/错误码/schema。
- **验证现状与未实现**：`FilesystemTempFileCleanupStoreTest`（2 项，JUnit 临时目录）验证仅匹配两类命名与截止时间、只读查询不删除、排序截断确定、候选 `toString()` 不含批次 ID/文件名/目录路径、候选 ID 篡改与相对路径越界拒绝、删除前重校验修改时间变化、缺失幂等成功，符号链接/目录/非匹配/新鲜文件/非 UUID 批次目录/符号链接批次目录受保护且不跟随；`CleanupIntegrationTest` 新增 1 项（共 3 项，嵌入式 PostgreSQL 17.12.0 + MockMvc，共享测试 artifact/实例标记目录并在 `finally` 清理）验证 batch-size=2 下 dry-run/apply 统计与截断、按修改时间升序删除 2 个再推进剩余 1 个、最新/非匹配/目录/符号链接/外部文件保留、响应与审计不含目录/批次 ID/临时文件前缀、`cleanup_run` 两新列写入 dry-run=3/0 与 apply=3/2；`OperationsCleanupPropertiesTest`（3 项）覆盖 `temp-files` 默认值/边界/空值与越界；`DatabaseMigrationIntegrationTest`（13 项）扩展断言 `V1`–`V11`、`cleanup_run` 22 列、新两列类型/非空/注释、三个 CHECK 纳入新列与 `V10` 既有断言；`OpenApiIntegrationTest`（3 项）验证快照同步（仍为 8 标签/37 路径/44 操作/78 schema，新增 `tempFiles` 属性与描述）。全量 `./mvnw -B clean verify` 通过 308 项（较 7.6 的 305 项净增 3 项）；真实 NAS 磁盘压力/并发构建写入竞争/容器卷权限/故障注入与独立日志审查仍未验证。

## 18. 阶段 7.8 已实现范围（最近备份时间/过期可见性后端）

- **配置与边界**：新增 `OperationsBackupProperties` 绑定 `operations.backup.*`（`OPERATIONS_BACKUP_STATUS_FILE` 默认 `data/runtime/last-backup-at`，Compose 注入 `app_data` 卷内 `/var/lib/open-kindle-rss/runtime/last-backup-at`；`OPERATIONS_BACKUP_MAX_AGE` 默认 `7d`，范围 `1h`–`365d`），启动校验路径非空/不超过 1024 字符/不含空字符与最大间隔范围。应用不执行备份、不创建或修改状态文件；外部备份流程需在确认备份成功后以原子替换方式写入单行 UTC ISO-8601 时间戳。默认路径/间隔与文件格式为本项目候选约定，原版备份状态来源/阈值仍为 TBD。
- **只读端口与适配器**：`operations.application` 新增 `BackupStatusReader` 端口与 `BackupStatusSummary`（`available`、`lastBackupAt`、`ageSeconds`、`maxAgeSeconds`、`overdue`）；`operations.adapter.storage.FileBackupStatusReader` 使用 `NOFOLLOW_LINKS` 仅接受普通非符号链接文件、UTF-8 内容 1–64 字节、去首尾空白后无换行的单行时间戳且不晚于当前时刻；距离不超过 `max-age` 时 `overdue=false`，超过则 `overdue=true`；文件缺失、不可读、目录、符号链接、非法/空/多行/超长/未来时间均返回 `available=false`、`lastBackupAt=null`、`ageSeconds=null`、`overdue=true`，不伪造备份时间、不创建或修改文件、不返回路径或内容；读取异常日志只记录异常类名。
- **状态聚合与 API**：`OperationsStatusService` 聚合 `BackupStatusReader.readStatus()` 并在 `GET /api/v1/operations/status` 返回 `backup` 字段；`OperationsStatus` schema 新增该字段，OpenAPI 快照更新为 8 标签/37 路径/44 操作/79 schema（新增 `BackupStatusSummary`）。无新增数据库迁移、API 路径或错误码；状态端点仍受全局会话保护、无需 CSRF、不因 OpenAPI 启用匿名开放；响应仅含时间、秒数与布尔标志，不含邮箱、正文、令牌、凭据、路径或备份内容。该可见性仅反映外部写入的最近成功备份时间与阈值，不代表备份可用、已通过恢复演练或历史备份副本已过期清理。
- **验证现状与未实现**：`OperationsBackupPropertiesTest`（3 项）验证默认路径/`7d`、范围上下界与空值/超长/空字符/越界拒绝；`FileBackupStatusReaderTest`（4 项，JUnit 临时目录）验证单行 UTC 时间戳读取与 `ageSeconds`、最大间隔边界（恰好等于不算过期、超过 1 秒即过期）、缺失不创建文件或目录、非法/空/多行/未来/超长/目录/符号链接降级且 `toString()` 不泄露路径；`OperationsStatusIntegrationTest` 扩展至 3 项验证状态端点缺失时 `available=false`/`overdue=true` 且不创建状态文件、近期备份 `overdue=false`、超期备份 `overdue=true`、响应不含状态文件路径/文件名且读取不修改文件内容；`OpenApiIntegrationTest` 验证快照同步（8 标签/37 路径/44 操作/79 schema）。真实外部备份脚本原子写入、真实时间推进/跨时区显示、真实备份恢复演练、容器卷挂载与运维前端页面未执行。

## 19. 阶段 7.9 已实现范围（脱敏运维诊断摘要后端）

- **只读摘要 API**：`OperationsController` 新增受全局会话保护、无需 CSRF 的只读 `GET /api/v1/operations/diagnostics`，由 `OperationsDiagnosticsService.diagnosticsForUser(userId)` 聚合 `observedAt`（UTC）、`application`（应用名称、构建版本、Java 运行时版本）、`database`（JDBC metadata 可达性与产品名称/版本）、`migrations`（Flyway 当前版本化迁移版本、已应用数、待应用数、是否最新）、`health`（liveness 与 readiness 探针状态码）与 `status`（复用既有 `OperationsStatusService.statusForUser` 的脱敏状态摘要）。不公开 Actuator 明细端点，不触发抓取、邮件发送、清理或任何状态写入；邮件健康检查不进入聚合健康读取，避免仅查看诊断摘要触发外部 SMTP 连接。
- **端口与适配器**：`operations.application` 新增 `ApplicationInfoProvider`/`ApplicationInfo`、`DatabaseStatusReader`/`DatabaseStatusSummary`、`MigrationStatusReader`/`MigrationStatusSummary`、`HealthStatusReader`/`HealthStatusSummary`、`OperationsDiagnostics`；适配器 `BuildApplicationInfoProvider` 读取 `spring.application.name`、`BuildProperties`（`pom.xml` 为 `spring-boot-maven-plugin` 增加 `build-info` goal）并回退 JAR manifest / `unknown`，`JdbcDatabaseStatusReader` 仅取 JDBC metadata 产品名/版本，`FlywayMigrationStatusReader` 仅统计有版本的迁移并返回当前版本/计数，`ActuatorHealthStatusReader` 仅取 liveness/readiness 状态码。所有文本输出截断到安全长度，不返回 JVM 参数、环境变量或连接信息。
- **脱敏与异常隔离**：不返回邮箱、文章正文、令牌、凭据、完整 URL 查询参数、JDBC 连接串/用户名/密码/主机、迁移脚本路径/SQL、存储或备份状态文件路径、健康明细/组件信息及异常消息；各观测点独立捕获异常并降级（应用 `unknown`、数据库不可用、迁移不可用且非最新、健康 `UNKNOWN`、状态 `null`），日志仅记录异常类名。无新增迁移、配置项或错误码；不生成/下载 ZIP 诊断包，不提供错误码样例，也不导出配置是否存在布尔值。
- **验证现状与未实现**：新增 `JdbcDatabaseStatusReaderTest`（2 项）、`FlywayMigrationStatusReaderTest`（2 项）、`ActuatorHealthStatusReaderTest`（2 项）、`OperationsDiagnosticsServiceTest`（1 项）、`OperationsDiagnosticsIntegrationTest`（1 项，嵌入式 PostgreSQL 17.12.0 + MockMvc）与 `OpenApiIntegrationTest` 扩展，验证未认证 401、版本/数据库/迁移/健康/状态摘要、独立降级与脱敏、不读取聚合健康、OpenAPI 快照同步为 8 标签/38 路径/45 操作/84 schema；全量 `./mvnw -B clean verify` 通过 324 项（阶段 7.9 当时结果；2026-12-31 真实 RSS/字符集/模板 `v6` 修复后全量为 327 项，见 docs/14、docs/17）。真实数据库不可用/Actuator 故障注入与容器验证、独立日志审查、ZIP 诊断包、错误码样例、配置导出与运维前端页面未实现或未执行；真实外部 SMTP 已用于阶段 5/6 测试书与 19 篇真实 RSS 批次（设备确认与 `v6` 复检见 docs/17）。
