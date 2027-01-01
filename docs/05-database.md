# 05 — 数据库设计

## 1. 通用约定

- PostgreSQL 17；业务表放在 app schema；Quartz 表放独立 quartz schema 或采用独立前缀。
- 主键使用 UUID；时间用 timestamptz，内容和枚举字段由迁移显式定义。
- Flyway 或 Liquibase 二选一，在阶段 0 ADR 固定；所有 schema 变化只通过版本迁移，不在应用启动时自动改生产表。
- 关键状态由约束限定；外键默认 RESTRICT，删除策略经确认后使用显式应用服务事务。
- 个人数据所有权通过 user_id 字段和后端查询条件约束；如后续支持多租户，再补数据库 Row Level Security 评估。

## 2. 表结构建议

阶段 0.2 的 `V1__baseline.sql` 已按下表建立全部业务表；`V2__baseline_comments.sql` 为 `app` schema、15 张表及全部列添加中文 `COMMENT` 备注。JPA 实体映射随各模块实现逐步补充，当前覆盖 `app_user`、`login_token`、`user_session`（阶段 1）以及 `feed_source`、`subscription`（阶段 2），对应实体类与字段均有中文 JavaDoc 备注；阶段 2 未新增迁移。阶段 3 新增 `V3__quartz_schema.sql` 创建独立 `quartz` schema；阶段 4.3 未新增迁移，V1–V3 保持不变，业务层删除订阅时先清理限定规则（不使用数据库级联删除，外键保持默认 NO ACTION）。阶段 5.2 新增 `V4__delivery_batch_item_content_source.sql` 为批次条目快照增加 `content_source`（含 CHECK 与中文注释）；阶段 5.3 新增 `V5__delivery_batch_epub_metadata.sql` 为 `delivery_batch` 增加 `epub_size_bytes`/`epub_generator_version`/`epub_template_version`（含 CHECK 与中文注释），V1–V4 保持不变；阶段 6 不新增迁移，复用 `delivery_batch` 现有 `lease_owner`/`lease_until` 作为发送租约，`delivery_attempt` 既有列与 `delivery_batch.resent_from_batch_id` 已足够，V1–V5 保持不变；阶段 7.1 新增 `V6__delivery_schedule_cursor_and_run.sql` 为 `delivery_plan` 增加窗口游标列/部分索引并新建 `delivery_schedule_run` 处理记录表（含 CHECK、唯一键、两个 NO ACTION 外键、表/列中文注释），V1–V5 保持不变；阶段 7.2 新增 `V7__delivery_safety_gate_and_runtime_instance.sql` 创建 `runtime_instance_state`、`delivery_safety_state`（插入默认暂停单例行）与 `delivery_safety_event`（插入 `INITIAL_PAUSED` 事件），含 CHECK、NO ACTION 外键、索引与表/列中文注释，V1–V6 保持不变；阶段 7.3 新增 `V8__cleanup_retention_and_audit.sql` 为 `delivery_batch` 增加 `artifact_purged_at`（CHECK 仅终态且 `artifact_location IS NULL`）并新建 `cleanup_run` 清理审计表，含 CHECK、NO ACTION 外键、索引与表/列中文注释，V1–V7 保持不变；阶段 7.5 新增 `V9__delivery_backlog_hold_and_release.sql` 为 `delivery_plan` 增加可空积压挂起/释放水位列与 CHECK 并新建 `delivery_backlog_release` 审计表（7 列、CHECK、NO ACTION 外键、索引、中文注释），V1–V8 保持不变；阶段 7.6 新增 `V10__privacy_deletion_audit.sql` 新建 `privacy_deletion_audit` 隐私删除审计表（17 列、唯一用户键、非负 CHECK、NO ACTION 外键、时间倒序索引与中文注释），V1–V9 保持不变；阶段 7.7 新增 `V11__cleanup_temp_file_audit.sql` 为 `cleanup_run` 增加 `temp_file_candidates`/`temp_file_affected`（先 `DEFAULT 0` 兼容既有行后再移除默认值，升级为 22 列）并重建三个 CHECK 纳入新两列，V1–V10 保持不变。以下列名和类型是实现建议，可在后续阶段对 ORM 约定后细化，但必需唯一约束和状态语义不可省略；后续新增/修改表或列时须通过新版本迁移同步 `COMMENT` 与实体备注，不改写已应用迁移。

### app_user

id UUID PK；email_normalized VARCHAR(320) UNIQUE NOT NULL（未引入 CITEXT 扩展；由应用保守规范化后存储）；display_name nullable；status ACTIVE/INVITED/DISABLED；created_at、updated_at timestamptz。邮箱标准化规则需保守：trim、域名小写；不要擅自移除邮箱用户名中的点或加号。

### login_token

id UUID PK；user_id FK；token_hash BYTEA UNIQUE；expires_at；consumed_at nullable；created_at；request_ip_hash nullable；delivery_status PENDING/SENDING/ACCEPTED/FAILED/UNCERTAIN。索引 user_id + created_at。原始 token 不落库；限流计数可用 DB 时间窗或独立限流器。当前阶段 1.5 使用进程内固定窗口限流器，计数不落库，应用重启后清空。

### user_session

id UUID PK；user_id FK；session_hash BYTEA UNIQUE；created_at；expires_at；last_seen_at；revoked_at nullable。Cookie 使用 Secure、HttpOnly、SameSite=Lax；开发环境例外不得写入生产默认。

### feed_source

id UUID PK；feed_url TEXT UNIQUE NOT NULL；site_url TEXT；title TEXT；description TEXT；language TEXT；status ACTIVE/DISABLED/INVALID；poll_status IDLE/POLLING/RETRY_WAIT；etag TEXT；last_modified TEXT；last_polled_at；next_poll_at；failure_count INT；last_error_code TEXT；lease_owner/lease_until（轮询租约）；created_at；updated_at。阶段 2 已映射 `FeedSourceEntity`/`FeedSourceRepository`，手动发现只 upsert 元数据和 `ACTIVE`/`IDLE` 初始状态，不触碰轮询租约与 validators。阶段 3 通过 `JdbcFeedSourcePollStore` 使用条件 `UPDATE` 原子领取/释放租约、回写条件请求 validators、失败计数、`next_poll_at` 与 `RETRY_WAIT`/`INVALID` 状态；成功响应若无新 validator 会清空旧值，304 保留旧值。当前表结构没有类别或来源出处（curated/community/user-added）列，相关语义仍 TBD。

### subscription

id UUID PK；user_id FK；feed_source_id FK；enabled BOOLEAN；display_name nullable；group_id nullable；created_at；updated_at；UNIQUE(user_id, feed_source_id)。对 enabled + user_id 建索引。分组表 user_feed_group(id, user_id, name, position) 可选；阶段 0 确认分组实现后创建。阶段 2 已映射 `SubscriptionEntity` 与 `SubscriptionRepository`；首版 API 不写入 `group_id`（保持空），`group_id` 仍可空外键。`feed_entry` 仅在订阅状态查询时通过 SQL 统计条目数，实体与写入留待阶段 3。

### feed_entry

id UUID PK；feed_source_id FK；dedupe_key TEXT NOT NULL；external_id TEXT；canonical_url TEXT；title TEXT NOT NULL；author TEXT；summary TEXT；published_at timestamptz；updated_at_source timestamptz；first_seen_at timestamptz NOT NULL；last_seen_at timestamptz NOT NULL；content_hash BYTEA；raw_metadata JSONB（限制字段及大小）；UNIQUE(feed_source_id, dedupe_key)。索引(feed_source_id, published_at DESC)、first_seen_at DESC；canonical_url 可建非唯一索引。阶段 3 通过 `JdbcFeedEntryStore` 批量 `INSERT ... ON CONFLICT (feed_source_id, dedupe_key) DO NOTHING` 并按去重键更新最近可见时间与可变元数据；`raw_metadata` 仍保持 null。阶段 4.1 在正文进入 `READY` 时将净化前纯文本的 SHA-256 写入 `content_hash`，手动重试重置正文时清空为 null。

### article_content

feed_entry_id UUID PK/FK；status PENDING/FETCHING/READY/UNAVAILABLE/RETRY_WAIT；sanitized_html TEXT；plain_text TEXT；extractor_name TEXT；processor_version TEXT；fetched_at；attempt_count INT；next_attempt_at；last_error_code TEXT；lease_owner/lease_until（抓取租约）；updated_at。阶段 4.1 通过 `JdbcArticleContentStore` 写入该表：自动任务为尚无正文记录的 `feed_entry` 补建 `PENDING` 并按 `idx_article_content_fetch` 与 `FOR UPDATE SKIP LOCKED` 原子领取到期/过期租约任务；抓取/提取在事务外完成后在短事务内回写 `READY`（`extractor_name=readability4j+jsoup`；图片内嵌后 `processor_version=v2`）、`RETRY_WAIT` 或 `UNAVAILABLE`，所有回写以 `lease_owner` 与 `FETCHING` 条件保护。阶段 4.1 未新增迁移；全文索引仍待搜索切片设计，限制正文最大字节数由应用配置 `max-sanitized-chars`/`max-plain-text-chars` 与抓取响应体上限共同控制。

### article_image（阶段 4.1 图片扩展，迁移 `V12`）

`feed_entry_id UUID NOT NULL REFERENCES app.feed_entry(id)`；`image_ordinal INT NOT NULL`（≥ 0，条目内顺序）；`source_url TEXT NOT NULL`（净化正文中的原始绝对 HTTP(S) 图片地址，非空）；`content_hash CHAR(64) NOT NULL`（重编码后字节 SHA-256 十六进制）；`media_type VARCHAR(32) NOT NULL`（仅 `image/jpeg`/`image/png`）；`width`/`height INT NOT NULL`（> 0）；`size_bytes INT NOT NULL`（> 0 且等于 `octet_length(payload)`）；`payload BYTEA NOT NULL`（内存重编码后的图片字节，去除原始元数据）；`created_at timestamptz NOT NULL`。主键 `(feed_entry_id, image_ordinal)`，唯一键 `(feed_entry_id, source_url)`，索引 `idx_article_image_entry_ordinal`，表与全部列带中文注释，外键保持 NO ACTION。正文进入 `READY` 时由 `JdbcArticleContentStore.markReady` 在同一事务替换写入；手动重试、正文保留期清理与条目删除同步清理本表行；单用户隐私删除不删除共享 `article_image`。

### delivery_batch_item_image（阶段 5.2 图片扩展，迁移 `V12`）

`batch_id UUID NOT NULL`、`feed_entry_id UUID NOT NULL`、`image_ordinal INT NOT NULL`（≥ 0）；`source_url TEXT NOT NULL`、`content_hash CHAR(64)`、`media_type VARCHAR(32)`（仅 `image/jpeg`/`image/png`）、`width`/`height`、`size_bytes`、`payload BYTEA NOT NULL`、`created_at timestamptz NOT NULL`（约束与 `article_image` 对应）。主键 `(batch_id, feed_entry_id, image_ordinal)`；外键 `(batch_id, feed_entry_id)` 引用 `delivery_batch_item`（NO ACTION）；唯一键 `(batch_id, feed_entry_id, source_url)`；索引 `idx_delivery_batch_item_image_batch`；表与全部列带中文注释。仅 `FULL_TEXT` 条目在批次创建/重发克隆时复制写入，快照不可变；EPUB 生成只读本表与条目快照、不访问网络；隐私删除先删本表再删 `delivery_batch_item`。清理/取消不单独删除快照，随批次条目保留期/隐私删除处理。

### filter_rule

id UUID PK；user_id FK；subscription_id nullable FK；name TEXT；field TITLE/AUTHOR/SUMMARY/BODY；operator CONTAINS/NOT_CONTAINS/EQUALS/REGEX（REGEX 只有明确安全评估后才启用）；value TEXT；enabled BOOLEAN；position INT；created_at；updated_at。按 user_id、enabled、position 索引。规则版本可用 updated_at 或显式 rule_version。阶段 4.3 通过 `JdbcFilterRuleStore` 使用该表：规则查询/更新/删除始终带当前 `user_id`，创建时按当前用户 `MAX(position)+1` 追加；删除订阅时由 `SubscriptionService.delete` 在同一事务内通过 `SubscriptionDeletionHandler` 调用业务层清理（`FilterRuleSubscriptionCleanup` → `JdbcFilterRuleStore.deleteScopedToSubscription`）删除该用户限定到该订阅的规则，再删除订阅记录；数据库外键保持默认 NO ACTION，不启用级联删除；用户级规则不受影响。`DatabaseMigrationIntegrationTest` 断言 `filter_rule_subscription_id_fkey` 删除动作为 NO ACTION。当前未新增规则版本列，`updated_at` 仅记录最近更新时间。

### favorite

user_id FK；feed_entry_id FK；created_at；PRIMARY KEY(user_id, feed_entry_id)。按 user_id + created_at 建索引。阶段 4.2 通过 `JdbcFavoriteStore` 使用该表：收藏写入 `INSERT ... ON CONFLICT (user_id, feed_entry_id) DO NOTHING` 幂等，取消收藏按 `user_id + feed_entry_id` 删除，收藏列表按 `(created_at DESC, feed_entry_id DESC)` 结合 `idx_favorite_user_created` 游标分页；读取条目的 `favorite` 标记与收藏状态过滤使用 `EXISTS`/`NOT EXISTS` 相关子查询且始终带当前 `user_id`。阶段 4.2 未新增迁移。

### delivery_plan

id UUID PK；user_id FK UNIQUE；enabled BOOLEAN；kindle_email TEXT；timezone TEXT NOT NULL；local_time TIME NOT NULL；schedule_config JSONB（受服务端 schema 验证）；rule_version INT；plan_version INT；updated_at。SMTP 凭据不放在此用户表，单实例部署凭据从 secret 配置读取。阶段 5.1 通过 `JdbcDeliveryPlanStore` 使用该表：每用户最多一条，`INSERT ... ON CONFLICT (user_id) DO UPDATE` 保留原主键并原子递增 `plan_version`（首次为 1），`schedule_config` 仅由服务端写入规范化 `{"windowPolicy":"DAILY_V1"}`，`rule_version` 写入策略版本 1；`kindle_email` 存储规范化邮箱但 API 只返回脱敏值，`toString()` 不输出完整邮箱；不保存 SMTP secret；V1–V3 迁移保持原样，阶段 5.2 新增 `V4__delivery_batch_item_content_source.sql` 仅扩展批次条目快照列。阶段 7.1 迁移 `V6` 增加可空 `next_window_start`/`next_window_end` timestamptz（CHECK 同时为空或同时存在且 `end > start`，带中文列注释）与部分索引 `idx_delivery_plan_due_schedule (next_window_end, user_id) WHERE enabled = true AND next_window_end IS NOT NULL`；`JdbcDeliveryPlanStore` 通过 `SELECT ... FOR UPDATE` 锁计划行、`initializeSchedule`/`advanceSchedule` 做条件游标更新，`findDueSchedules` 扫描到期或未初始化游标，保存时按启用状态与规则是否变化初始化/保留/清空游标。阶段 7.5 迁移 `V9` 增加可空 `backlog_hold_since`/`backlog_released_through` timestamptz 与 CHECK `ck_delivery_plan_backlog_state`（任一非空时要求 `enabled = true AND next_window_end IS NOT NULL`，带中文列注释）；非调度规则编辑保留积压状态，禁用/重新启用/规则变化清空，`advanceSchedule` 在推进后的新窗口终点晚于释放水位时清除该水位，`findDueSchedules` 排除 `backlog_hold_since IS NOT NULL` 的计划。

### delivery_backlog_release（阶段 7.5）

`id UUID PRIMARY KEY`；`user_id UUID NOT NULL REFERENCES app.app_user(id)`；`plan_version INT NOT NULL`（CHECK > 0）；`released_through timestamptz NOT NULL`；`pending_windows INT NOT NULL`（CHECK > 0）；`actor_user_id UUID NOT NULL REFERENCES app.app_user(id)`；`released_at timestamptz NOT NULL`；两个用户外键均保持 NO ACTION，不使用数据库级联删除；索引 `idx_delivery_backlog_release_user_released (user_id, released_at DESC)`；表与全部列带中文 `COMMENT`。每次实际人工释放积压时由 `JdbcDeliveryBacklogReleaseStore` 在同一事务内追加一条审计记录，只保存计划版本、释放水位、当时到期窗口数、操作者与时间，不保存邮箱、正文或 artifact 路径；`DatabaseMigrationIntegrationTest` 断言 7 列类型/可空、CHECK、中文注释、NO ACTION 外键与索引。

### delivery_schedule_run

id UUID PK；user_id FK（NO ACTION）；plan_version INT（CHECK > 0）；window_start/window_end timestamptz（CHECK `window_end > window_start`）；outcome varchar(32) NOT NULL（CHECK `BATCH_CREATED`/`BATCH_EXISTING`/`WINDOW_EMPTY`）；batch_id uuid nullable FK `delivery_batch`（NO ACTION）；processed_at timestamptz NOT NULL；CHECK 约束保证 `WINDOW_EMPTY` 时 `batch_id` 为空、其余结果时 `batch_id` 非空；唯一键 `(user_id, plan_version, window_start, window_end)` 保证同一计划版本同一窗口仅记录一次；索引 `(user_id, processed_at DESC)`；表与全部列带中文 `COMMENT`。阶段 7.1 由 `JdbcDeliveryScheduleRunStore` 在自动窗口处理事务内写入，空窗口也显式记录；`DatabaseMigrationIntegrationTest` 断言 V6 表/列类型、长度、可空、中文注释、CHECK、唯一键与两个外键 `confdeltype='a'`（NO ACTION），不使用数据库级联删除。

### delivery_batch

id UUID PK；user_id FK；trigger_type SCHEDULED/MANUAL；trigger_request_id UUID；window_start/end timestamptz；timezone TEXT；plan_version INT；status；created_at；build_started_at；ready_at；sent_at；epub_filename TEXT；epub_sha256 BYTEA；epub_size_bytes BIGINT nullable（迁移 `V5` 增加，CHECK 为空或 > 0，带中文列注释）；epub_generator_version VARCHAR(64) nullable；epub_template_version VARCHAR(64) nullable（均带中文列注释）；artifact_location nullable；last_error_code TEXT；lease_owner/lease_until nullable；resent_from_batch_id nullable FK（显式重发审计关联）。自动批次使用部分唯一索引 UNIQUE(user_id, window_start, window_end, plan_version) WHERE trigger_type='SCHEDULED'；手动批次以 UNIQUE(user_id, trigger_request_id) WHERE trigger_type='MANUAL' 幂等，并校验 MANUAL 必须带 trigger_request_id。用户显式再次投递时生成新的 trigger_request_id，并保留与原批次的重发审计关联。索引(user_id, created_at DESC)、status + lease_until。阶段 5.2 通过 `JdbcDeliveryBatchStore` 使用该表：手动创建使用 `ON CONFLICT (user_id, trigger_request_id) WHERE trigger_type='MANUAL' DO NOTHING`，自动创建使用 `ON CONFLICT (user_id, window_start, window_end, plan_version) WHERE trigger_type='SCHEDULED' DO NOTHING`，冲突时读取既有批次并跳过条目写入；批次与条目快照在同一事务写入。列表按 `(created_at DESC, id DESC)` 游标分页；取消使用 `SELECT ... FOR UPDATE` 后按状态条件更新并清空租约；构建领取使用 `FOR UPDATE SKIP LOCKED` 选择 `PLANNED` 或过期 `BUILDING` 并写入 `lease_owner`/`lease_until`；续租/完成/失败均以 `status='BUILDING' AND lease_owner=?` 条件更新。阶段 5.3 的 `markReady` 在条件更新中同时写入 `epub_size_bytes`/`epub_generator_version`/`epub_template_version`；`artifact_location` 仅保存配置根目录下的相对路径，不通过 API 返回。阶段 6 不新增迁移，复用 `lease_owner`/`lease_until` 作为发送租约：`claimReadyForSend` 在当前用户批次 `FOR UPDATE` 后确认 `READY`，计算下一个 `attempt_no`，向 `delivery_attempt` 插入 `CREATED` 并更新为 `SENDING`（写入 `recipient_hash`），再以 `status='READY'` 条件将批次写为 `SENDING` 并写租约（时长来自 `delivery.send-lease-duration`）；`finishSend` 锁定批次并仅在 `status='SENDING' AND lease_owner=?` 且 attempt 仍为 `SENDING` 时回写 attempt 终态与批次状态/`sent_at`/`last_error_code`，随后清空租约；`reconcileStaleSending` 对租约已过期或缺失的 `SENDING` 批次在行锁下将当前 `SENDING` attempt 改为 `UNKNOWN`（`SMTP_RESULT_UNKNOWN`）、批次改为 `UNCERTAIN` 并清租约。显式重发由 `DeliveryBatchSendService` 先确认计划存在，再调用 `createManual` 写入新 `MANUAL`/`PLANNED` 批次（新 `trigger_request_id`、`resent_from_batch_id` 指向原批次）并克隆原不可变快照；原批次保持原状态。所有查询带 `user_id` 或已确认归属的批次 ID；没有数据库级联删除。`DatabaseMigrationIntegrationTest` 断言 `V5` 三列类型/可空/中文注释与 `ck_delivery_batch_epub_size` CHECK。阶段 7.1 自动发送查询 `findReadyScheduledForAutoSend` 仅连接 `delivery_plan.enabled = true` 并列出最早的 `SCHEDULED/READY` 批次，不改变批次表结构。阶段 7.2 复用既有表与租约列，不修改 `delivery_batch`：`findStaleSending` 按 `lease_until NULLS FIRST, id ASC` 取最多 `limit` 条 `SENDING` 且租约缺失/过期的批次，再逐个调用既有 `reconcileStaleSending` 保守核对为 `UNCERTAIN`；`countStaleBuildLeases` 仅统计 `BUILDING` 且租约过期/缺失的批次数供恢复报告；`countByUser`/`countAllByStatus` 为安全门控 API 与审计事件提供各状态批次计数。过期构建租约仍由构建领取查询回收，恢复作业不直接改动轮询/正文/构建租约。阶段 7.3 迁移 `V8` 增加可空 `artifact_purged_at timestamptz`（带中文列注释，CHECK `ck_delivery_batch_artifact_purged` 要求仅 `SENT`/`PARTIAL`/`FAILED`/`CANCELLED` 终态且 `artifact_location IS NULL` 时可写），`countArtifactCleanupEligible`/`findArtifactCleanupEligible` 仅选择终态、`artifact_location IS NOT NULL`、`artifact_purged_at IS NULL` 且 `COALESCE(sent_at, ready_at, created_at) < cutoff` 的批次，文件安全删除成功后 `markArtifactPurged` 条件更新清空 `artifact_location` 并写 `artifact_purged_at`（不删除批次/条目快照）。清理正文由 `ArticleContentStore.purgeCleanupEligible` 在事务内锁正文与 `feed_entry` 行，仅允许 `READY`/`UNAVAILABLE` 且 `updated_at < cutoff`、有载荷、无任何 `favorite` 引用且无处于 `PLANNED`/`BUILDING`/`READY`/`SENDING`/`UNCERTAIN` 批次的 `delivery_batch_item` 引用的正文，置 `UNAVAILABLE`、清空 `sanitized_html`/`plain_text`/`extractor_name`/`processor_version`/`fetched_at`/`lease_owner`/`lease_until`、写 `last_error_code='CONTENT_RETENTION_EXPIRED'` 与 `updated_at=now`，并清 `feed_entry.content_hash`；清理 Feed 条目由 `FeedEntryStore.deleteCleanupEligible` 在事务内先锁条目行与正文行，确认 `first_seen_at < cutoff` 且无 `favorite`、无任何状态 `delivery_batch_item` 引用、无 `PENDING`/`FETCHING`/`RETRY_WAIT` 正文后先删 `article_image`、`article_content` 再删 `feed_entry`（外键均 NO ACTION，不依赖级联）。正文保留期清理与手动重试同步删除对应 `article_image`。`DatabaseMigrationIntegrationTest` 断言 `V8` 两处结构/约束/中文注释/NO ACTION 外键/索引。

### delivery_batch_item

batch_id FK；feed_entry_id FK；ordinal INT；title_snapshot TEXT；author_snapshot TEXT；source_title_snapshot TEXT；url_snapshot TEXT；published_at_snapshot；sanitized_content_snapshot TEXT NOT NULL（正文不可用时存安全摘要及缺失标记）；`content_source varchar(16) NOT NULL DEFAULT 'SUMMARY'`（迁移 `V4` 增加，CHECK 仅 `FULL_TEXT`/`SUMMARY`，带中文列注释：`FULL_TEXT` 表示 `READY` 净化正文 HTML，`SUMMARY` 表示安全摘要回退）；PRIMARY KEY(batch_id, feed_entry_id)；UNIQUE(batch_id, ordinal)。批次快照大小须受上限限制。阶段 5.2 写入时为每个快照条目记录 `title/author/source_title/url/published_at` 与选定内容，`content_source` 与阶段 5.1 预览 `contentSource` 语义一致；API 详情不返回完整正文快照，只返回元数据、来源和字符数。阶段 5.3 构建器只读取该不可变快照生成 EPUB，不重新查询源条目/正文；`FULL_TEXT` 快照在渲染时再次按 allowlist 净化，`SUMMARY` 输出纯文本段落。迁移 `V12` 起 `FULL_TEXT` 条目的图片快照另存于 `delivery_batch_item_image`，构建器仅读取快照图片字节、不访问网络；`SUMMARY` 不携带图片快照；旧批次无图片快照时仍按占位文本回退。`filter_rule_subscription_id_fkey` 等既有外键保持 NO ACTION，V4/V5 不新增删除级联；EPUB artifact 文件由 Java 业务层在构建失败/租约丢失时清理，不依赖数据库级联。

### delivery_attempt

id UUID PK；batch_id FK；attempt_no INT；status CREATED/SENDING/ACCEPTED/REJECTED/UNKNOWN；started_at；finished_at；smtp_message_id TEXT；recipient_hash BYTEA；error_code TEXT；sanitized_detail TEXT；UNIQUE(batch_id, attempt_no)。绝不存 SMTP 密码或完整敏感对话。阶段 6 通过 `JdbcDeliveryBatchStore` 使用该表：发送领取在同一事务内写入 `CREATED` 后置为 `SENDING`，`attempt_no` 按批次当前最大值递增；`recipient_hash` 为完整规范化 Kindle 邮箱 UTF-8 字节的 SHA-256（32 字节），不保存或通过 API/日志返回完整邮箱；SMTP 成功写入 `ACCEPTED` 及可选服务器 `smtp_message_id`，明确失败写入 `REJECTED` 与稳定 `error_code`，无法判定写入 `UNKNOWN` 与稳定 `error_code`；`sanitized_detail` 仅为固定脱敏说明，终态回写带 `batch_id` 与 `status='SENDING'` 条件并记录 `finished_at`；过期/缺失发送租约核对时将遗留 `SENDING` 尝试置为 `UNKNOWN`（`SMTP_RESULT_UNKNOWN`）。

### runtime_instance_state（阶段 7.2）

单例行，`id SMALLINT PRIMARY KEY`（CHECK `id = 1`）；`instance_token UUID NOT NULL`；`updated_at timestamptz NOT NULL`。保存数据库侧随机实例令牌，应用启动时与本地卷标记文件（`delivery.safety.instance-marker-file`）中的 UUID 比对；数据库无令牌时初始化并写入文件，文件缺失/损坏或令牌不一致时视为疑似备份恢复：在同一事务内暂停自动投递、写 `BACKUP_RESTORE_DETECTED` 审计事件并轮换数据库令牌后原子重写本地文件。表与全部列带中文 `COMMENT`；令牌不是 secret 且不进入日志。

### delivery_safety_state（阶段 7.2）

单例行，`id SMALLINT PRIMARY KEY`（CHECK `id = 1`）；`auto_delivery_paused BOOLEAN NOT NULL`；`pause_reason VARCHAR(64) NULL`；`paused_at timestamptz NULL`；`updated_at timestamptz NOT NULL`；`last_resumed_at timestamptz NULL`；`last_resumed_by_user_id UUID NULL REFERENCES app.app_user(id)`。CHECK 约束要求暂停时 `pause_reason`/`paused_at` 非空、恢复时二者为空，且 `pause_reason` 仅允许 `INITIAL_SAFE_DEFAULT`/`BACKUP_RESTORE_SUSPECTED`/`MANUAL_PAUSE`。迁移 `V7` 插入单例行并设为 `auto_delivery_paused=true`、`pause_reason=INITIAL_SAFE_DEFAULT`，因此升级/恢复后自动投递默认暂停，需人工确认核查后恢复。暂停/恢复由 `DeliverySafetyService` 在事务内先 `SELECT ... FOR UPDATE` 锁该行再条件更新并追加审计事件；暂停只阻断自动计划扫描、自动构建与自动发送，不阻断手动端点。外键保持 NO ACTION，不使用数据库级联删除；表与全部列带中文 `COMMENT`。

### cleanup_run（阶段 7.3）

`id UUID PRIMARY KEY`；`mode VARCHAR(16) NOT NULL`（CHECK `DRY_RUN`/`APPLY`）；`trigger_type VARCHAR(16) NOT NULL`（CHECK `MANUAL`/`SCHEDULED`）；`actor_user_id UUID NULL REFERENCES app.app_user(id)`；`batch_size INT NOT NULL`；`started_at`/`finished_at timestamptz NOT NULL`；`login_token_candidates`/`login_token_affected`、`session_candidates`/`session_affected`、`poll_run_candidates`/`poll_run_affected`、`article_content_candidates`/`article_content_affected`、`feed_entry_candidates`/`feed_entry_affected`、`artifact_candidates`/`artifact_affected`、`temp_file_candidates`/`temp_file_affected` 共 14 个 `INT NOT NULL` 计数；`failures INT NOT NULL`；索引 `idx_cleanup_run_started_at (started_at DESC)`。CHECK 约束要求模式/触发合法、计数非负且每类受影响不超过候选、`DRY_RUN` 所有受影响数恒为 0（`ck_cleanup_run_dry_run_no_affected`）、`MANUAL` 必须带操作者且 `SCHEDULED` 不带且只能 `DRY_RUN`、`finished_at >= started_at`。外键 `cleanup_run_actor_user_id_fkey` 保持 NO ACTION，不使用数据库级联删除；表与全部列带中文 `COMMENT`。每次手动 dry-run/apply 与周期 dry-run 均由 `JdbcCleanupAuditStore` 在同一清理运行结束时写入一条记录，不保存邮箱、token、正文、错误明细、artifact 路径或临时文件名/路径；`DatabaseMigrationIntegrationTest` 断言 22 列类型/长度、CHECK、NO ACTION 外键与索引。阶段 7.4 运维状态摘要只读查询 `feed_source`/`article_content`/`delivery_batch`/`delivery_safety_state` 与 `cleanup_run`（`JdbcCleanupAuditStore.findLatest()` 汇总最近一次运行的元数据与各类候选/受影响总数），未新增表、列或迁移，`V1`–`V8` 保持不变。阶段 7.5 迁移 `V9` 为 `delivery_plan` 增加积压挂起/释放列并新建 `delivery_backlog_release` 审计表，`V1`–`V8` 内容不变；阶段 7.7 迁移 `V11` 为 `cleanup_run` 增加 `temp_file_candidates`/`temp_file_affected` 并重建非负、受影响不超过候选与 dry-run 零受影响三个 CHECK，表注释同步为数据、artifact 与受控临时文件清理审计，列注释补充，`V1`–`V10` 内容不变；`findLatest()` 汇总已纳入两类新列，仍只返回计数与运行元数据。

### privacy_deletion_audit（阶段 7.6）

`id UUID PRIMARY KEY`；`user_id UUID NOT NULL REFERENCES app.app_user(id)`；`deleted_at timestamptz NOT NULL`；14 个 `INT NOT NULL` 类别/关联计数列：`login_tokens`、`sessions`、`subscriptions`、`feed_groups`、`filter_rules`、`favorites`、`delivery_plans`、`delivery_batches`、`delivery_batch_items`、`delivery_attempts`、`delivery_schedule_runs`、`delivery_backlog_releases`、`delivery_resend_links_unlinked`、`artifact_files`（共 17 列含 id/user_id/deleted_at）；唯一键 `uq_privacy_deletion_audit_user (user_id)` 保证每个用户最多一条删除审计；CHECK `ck_privacy_deletion_audit_counts` 要求全部计数非负；外键 `privacy_deletion_audit_user_id_fkey` 保持 NO ACTION，不使用数据库级联删除，允许 `app_user` 匿名停用墓碑行继续被审计引用；索引 `idx_privacy_deletion_audit_deleted_at (deleted_at DESC)`；表与全部列带中文 `COMMENT`。记录只保存被删除用户 UUID、删除完成时间与各类别删除/解除关联/artifact 删除计数，不保存邮箱、姓名、正文、令牌、错误明细或存储路径；由 `JdbcPrivacyDeletionAuditStore` 在隐私删除同一事务内写入；`DatabaseMigrationIntegrationTest` 断言 17 列类型/可空、唯一键、CHECK、中文注释、NO ACTION 外键与索引。阶段 7.6 不修改既有表结构，`app_user` 删除仅通过状态/展示名/邮箱列做匿名停用更新。

### delivery_safety_event（阶段 7.2）

`id UUID PRIMARY KEY`；`event_type VARCHAR(32) NOT NULL`（CHECK 仅 `INITIAL_PAUSED`/`BACKUP_RESTORE_DETECTED`/`MANUAL_PAUSE`/`MANUAL_RESUME`）；`actor_user_id UUID NULL REFERENCES app.app_user(id)`；`pause_reason VARCHAR(64) NULL`；`uncertain_batch_count INT NOT NULL`；`sending_batch_count INT NOT NULL`；`occurred_at timestamptz NOT NULL`；索引 `idx_delivery_safety_event_occurred (occurred_at DESC)`。CHECK 约束保证暂停类事件带合法 `pause_reason` 且 `MANUAL_RESUME` 不带、人工事件带操作者且系统事件不带操作者、计数非负。迁移 `V7` 插入一条 `INITIAL_PAUSED`（`actor_user_id=NULL`、`pause_reason=INITIAL_SAFE_DEFAULT`、计数均为 0）事件；后续人工暂停/恢复与疑似恢复检测写入当时全局 `UNCERTAIN`/`SENDING` 批次数量快照，不保存邮箱、正文或 secret。两个用户外键均保持 NO ACTION；表与全部列带中文 `COMMENT`；`DatabaseMigrationIntegrationTest` 断言 V7 三表的列类型/长度、CHECK、中文注释、外键 NO ACTION 与事件索引。

### poll_run（阶段 3 已写入）

id UUID PK；feed_source_id FK；started_at；finished_at；status SUCCESS/NOT_MODIFIED/FAILED；http_status INT；entries_seen INT；entries_inserted INT；duration_ms BIGINT；error_code TEXT；response validators。用于排错，避免存储完整远端响应。

### Quartz JDBC 表（阶段 3 迁移 `V3__quartz_schema.sql`）

`V3__quartz_schema.sql` 在独立 `quartz` schema 创建 Quartz 2.5 官方 PostgreSQL 11 张表（`qrtz_job_details`、`qrtz_triggers`、`qrtz_simple_triggers`、`qrtz_cron_triggers`、`qrtz_simprop_triggers`、`qrtz_blob_triggers`、`qrtz_calendars`、`qrtz_paused_trigger_grps`、`qrtz_fired_triggers`、`qrtz_scheduler_state`、`qrtz_locks`）及官方索引，去掉 DROP 语句以保护持久化调度状态；所有表/列均带中文 `COMMENT`。表结构与 Quartz 官方 DDL 保持一致以便升级；应用配置 `spring.quartz.job-store-type=jdbc`、`initialize-schema=never`、`tablePrefix=quartz.qrtz_`、`PostgreSQLDelegate`，Flyway 是唯一迁移来源。

## 3. 索引和检索

- Feed 条目列表：现有索引覆盖 `(feed_source_id, published_at DESC)` 与 `first_seen_at DESC`；阶段 4.2 当前以 `EXISTS` 过滤当前用户订阅来源并按 `(COALESCE(published_at, first_seen_at) DESC, id DESC)` 游标分页，未新增表达式索引；真实数据规模下的查询计划与专用索引待验证。
- 收藏列表：favorite(user_id, created_at DESC)；阶段 4.2 收藏列表按 `(created_at DESC, feed_entry_id DESC)` 游标分页。
- 文章检索：tsvector GIN 索引覆盖 title、author、summary、plain_text 仍是后续候选设计（语言配置、分词与相关度需实测后定值）；阶段 4.2 当前使用参数化 `ILIKE`（转义 `%`/`_`/`\`）在 `feed_entry.title/author/summary` 与 `article_content.status='READY'` 的 `plain_text` 上做子串搜索，未新增扩展、生成列或 GIN 索引。
- 过滤规则文本匹配首版应用层执行，预览用单条 SQL 读取受限数量的近期候选及 `READY` 正文纯文本后在内存评估，不对每篇条目发起额外查询；规则 CRUD 使用现有 `(user_id, enabled, position)` 与 `subscription_id` 索引。
- Quartz 查询索引由官方 schema 脚本创建，不随意手工删改。
- 自动投递安全审计：`idx_delivery_safety_event_occurred (occurred_at DESC)` 支持按时间倒序查看暂停/恢复事件；门控状态与实例令牌均为 `id = 1` 单例行直接按主键访问。
- 清理审计：`idx_cleanup_run_started_at (started_at DESC)` 支持按时间倒序查看 dry-run/apply 记录；`cleanup_run` 只存计数与操作者 UUID，不存被清理对象内容、artifact 路径或临时文件名/路径。
- 积压释放审计：`idx_delivery_backlog_release_user_released (user_id, released_at DESC)` 支持按用户读取最近一次人工释放时间与历史审计；`delivery_backlog_release` 只存计划版本、释放水位、到期窗口数、操作者与时间。
- 隐私删除审计：`idx_privacy_deletion_audit_deleted_at (deleted_at DESC)` 支持按时间倒序查看隐私删除记录；`privacy_deletion_audit.user_id` 唯一且保持 NO ACTION 外键引用匿名停用后的 `app_user` 墓碑行，只存用户 UUID、删除时间与 14 项删除/解除计数，不存邮箱、正文、令牌或路径。

## 4. 并发与数据增长

使用 `FOR UPDATE SKIP LOCKED` 或带租约的条件更新领取待处理项；短事务内更新状态。阶段 6 发送在短事务内登记 attempt 与批次发送租约，SMTP 调用在事务外执行，结果再以持有者与状态条件回写。feed_entries/article_content 按保留策略清理，先做备份和 dry-run 统计。是否按月份分区等性能方案需要真实规模证据后 ADR，首版不预建复杂分区。

## 5. 迁移和恢复

启动流程：检查 DB → 执行迁移 → 初始化必需种子/管理员（幂等）→ 启动 Quartz。迁移前自动备份由部署流程负责。降级不自动执行反向迁移；采用向前兼容的 expand/migrate/contract。详情见 docs/11、docs/13。

## 6. 隐私删除

删除用户时按确认策略清理 login_token、session、subscription、favorite、filter_rule、plan、batch/attempt；如果批次含用户专属内容，先按保留决策销毁快照/附件。当前 `delivery_batch.resent_from_batch_id` 为默认 NO ACTION 外键，删除含重发审计关联的批次前需由 Java 业务层在同一事务内先解除/清理关联并记录无敏感值的审计，不使用数据库级联删除。共享 FeedSource/FeedEntry 不因某一用户删除而级联删除。所有删除操作记录不含敏感值的审计事件。

阶段 7.6 候选实现（2026-12-29，非原版事实）：`UserPrivacyDeletionService.deleteForUser` 在单事务内先通过 `JdbcDeliveryPrivacyDeletionStore.lockAndSummarize` 按 `delivery_plan`→`delivery_batch` 顺序 `FOR UPDATE` 锁行并核对当前用户状态，再通过 `AppUserRepository.findByIdForUpdate` 悲观锁定 `ACTIVE` 用户行；存在 `BUILDING`/`SENDING` 批次返回 409 `PRIVACY_DELETION_IN_PROGRESS`；所有受控 artifact 位置先调用 `EpubArtifactStore.isDeletable` 只读预检，任一不可安全删除返回 409 `PRIVACY_DELETION_ARTIFACT_FAILED` 且不改数据库或文件。确认删除按显式依赖顺序执行（均不使用数据库级联删除）：`filter_rule` → `favorite` → `subscription` → `user_feed_group` → 投递数据 → `login_token` → `user_session` → `app_user` 匿名停用。投递数据清理先以 `UPDATE` 将其他用户批次指向本用户批次的重发关联 `resent_from_batch_id` 置空并记录解除数量、清空本人批次间重发引用，再删除 `delivery_schedule_run`（`user_id` 属于本人或 `batch_id` 引用本人批次）、`delivery_backlog_release`（`user_id` 或 `actor_user_id` 为本人，避免 NO ACTION 外键阻塞并清除本人操作审计；释放水位已持久化在计划中并由本人计划一并删除）、`delivery_attempt`、`delivery_batch_item_image`、`delivery_batch_item`、`delivery_batch`、`delivery_plan`。共享 `article_image` 不随单用户删除。`app_user` 保留同一 UUID 行：清空 `display_name`、将 `email_normalized` 改为 `deleted+<uuid>@deleted.invalid`、状态置 `DISABLED`、`updated_at` 更新为删除时间；这样 `delivery_safety_state.last_resumed_by_user_id`、`delivery_safety_event.actor_user_id`、`cleanup_run.actor_user_id`、`delivery_backlog_release.actor_user_id` 等实例级审计的 NO ACTION 外键无需物理删除即可保留。共享 `feed_source`/`feed_entry`/`article_content` 与其他用户订阅/收藏/规则/计划/批次/会话/令牌不变。同一事务向 `privacy_deletion_audit` 写入 17 列仅计数审计；API 响应与日志仅含计数，不含邮箱、姓名、正文、令牌或路径。若 artifact 只读预检通过后在极端文件删除 I/O 失败，数据库事务回滚，但此前已删除的 artifact 文件不会自动恢复（预检失败是零修改；此类中途 I/O 失败为保守故障语义，需人工排查）。原版账户关闭/删除的数据范围与历史备份不含删除能力的保留策略仍为 TBD。

## 7. 待决项

- Flyway 已定案并在阶段 0.2 落地为纯 SQL `V1__baseline.sql`。
- CITEXT 扩展不启用；`app_user.email_normalized` 首版用应用规范化后的 `VARCHAR(320)` 唯一约束，若后续需要数据库级大小写不敏感比较再评估。
- 全文检索配置和正文上限：用目标语言文章样本及 NAS 资源测试后定值；当前阶段 4.2 搜索为参数化 `ILIKE` 子串匹配，`tsvector`/GIN 是否启用及使用哪种语言配置仍待定。
- 是否支持订阅分组、正文快照历史、多用户注册：结合原版验证，不隐含为首版要求。
