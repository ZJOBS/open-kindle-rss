# 17 — 实施状态

## 当前状态

**状态：** 阶段 1 代码与自动化测试完成，部署运行验证阻塞；阶段 2 后端（Feed 来源目录、手动 URL 安全发现、订阅管理与批量操作）和阶段 3 后端（Quartz JDBC 调度、轮询租约与恢复、条件请求、条目去重入库、失败退避、手动刷新）代码、自动化测试与文档已完成；阶段 4.1 正文抓取与净化（后端）代码、自动化测试与文档已完成：实现受限正文抓取（复用 FeedFetcher 的 SSRF/重定向/超时/响应体限制）、Readability4J `1.0.8` 提取、Jsoup allowlist 净化、`article_content` 租约/重试/状态回写、Quartz 自动正文抓取任务、`GET /api/v1/entries/{id}` 条目详情与 `POST /api/v1/entries/{id}/content/retry` 手动重试；阶段 4.2 条目列表、搜索与收藏（后端）代码、自动化测试与文档已完成：`GET /api/v1/entries` 游标分页/来源/时间/收藏/关键词过滤与搜索、`PUT/DELETE /api/v1/entries/{id}/favorite` 幂等收藏/取消收藏、`GET /api/v1/favorites` 收藏分页与用户隔离；阶段 4.3 过滤规则（后端）代码、自动化测试与文档已完成：规则 CRUD、字段/操作符/长度/作用域校验、`REGEX` 明确拒绝、启停/position 排序与显式清除作用域、`POST /api/v1/filter-rules/preview` 只读预览近期订阅条目（含 `READY` 正文纯文本与命中规则 ID/汇总）、订阅删除时由 Java 业务层在同一事务内清理限定规则（不使用数据库级联删除）。前端单页 SPA 于 2027-01-01 完成接入（见本页当前任务）。阶段 1.1–1.12 已完成（阶段 1 仍因本机无 Docker 导致 `docker compose config/build/up`、容器健康检查、真实浏览器手工验证与 HTTPS 反向代理验证阻塞）。阶段 2 已完成 `GET /api/v1/catalog/feeds`、`POST /api/v1/catalog/discover`、`GET/POST /api/v1/subscriptions`、`PATCH/DELETE /api/v1/subscriptions/{id}`、`POST /api/v1/subscriptions/bulk`、`GET /api/v1/subscriptions/{id}/status`。阶段 3 已完成 `POST /api/v1/subscriptions/{id}/refresh`、Quartz JDBC JobStore（独立 `quartz` schema，Flyway `V3`）、`SourcePollJob` 自动轮询、`feed_source` 条件租约、ETag/Last-Modified 条件请求与 304、Rome 条目字段解析、`v1:` 去重键与 `(feed_source_id, dedupe_key)` 幂等入库、`poll_run` 诊断、可重试指数退避与永久错误标记 `INVALID`、过期租约回收。2026-12-31 已对 `https://www.tmtpost.com/rss.xml` 完成真实抓取与正文处理（19 条入库、`READY=19`），并修复响应 `charset` 丢失缺陷；真实进程重启/Quartz misfire 故障注入、浏览器 E2E 与容器验证尚未执行。阶段 5.1 投递计划与只读候选预览（后端）代码、自动化测试与文档已完成：每用户唯一 `delivery_plan` 读取/保存与版本递增、Kindle 邮箱/IANA 时区/本地时间/白名单 `scheduleConfig` 服务端校验与脱敏、版本化每日窗口规则 `DAILY_V1`（含 DST 跳时/重叠与边界单元测试）、`GET/PUT /api/v1/delivery-plan`、只读 `POST /api/v1/delivery/preview` 复用启用规则评估并返回候选/内容来源/估算/截断标志且不落库不发送邮件。阶段 5.2 投递批次登记、不可变快照、唯一键幂等、构建租约与取消 API（后端）代码、自动化测试与文档已完成：新增 `V4` 为快照增加 `content_source`（`FULL_TEXT`/`SUMMARY`），`POST/GET /api/v1/delivery/batches`、`GET /api/v1/delivery/batches/{id}`、`POST /api/v1/delivery/batches/{id}/cancel`，手动 `Idempotency-Key` UUID 幂等（201/200），自动批次按 `(user_id, window_start, window_end, plan_version)` 唯一，候选与内容来源复用 5.1 预览同一选择器且同事务写入不可变 `delivery_batch_item` 快照，列表按 `(created_at DESC, id DESC)` 游标分页，取消按用户隔离与可取消状态条件更新并清除租约，`FOR UPDATE SKIP LOCKED` 领取/过期回收/续租/完成/失败条件状态转换，无数据库级联删除且不发送邮件。阶段 5.3 EPUB 3 生成/受保护下载/EPUBCheck（后端）代码、自动化测试与文档已完成：新增迁移 `V5` 记录 `epub_size_bytes`/`epub_generator_version`/`epub_template_version`，`epub` 模块以 JDK `java.util.zip` + StAX 确定性生成 EPUB 3（`mimetype` 首项 STORED、`META-INF/container.xml`、EPUB 3.0 OPF、nav、CSS、纯净 PNG 封面、按快照 `ordinal` 排版的章节，`FULL_TEXT` 再净化/`SUMMARY` 安全回退、空标题回退、分章与上限错误码）并执行内存结构校验；`DeliveryBatchBuildService.buildNext` 在租约内生成、续租、原子写入受控 artifact 目录并条件 `markReady`，失败/取消/租约丢失清理本次产物并记录稳定错误码；`FilesystemEpubArtifactStore` 实现路径/符号链接防护、原子写与读取大小/SHA-256 校验；`GET /api/v1/delivery/batches/{id}/download` 提供认证与用户隔离的受保护下载（404/409/410 语义、`application/epub+zip`、`private, no-store`、安全 `Content-Disposition`）；固定版本 EPUBCheck `5.4.0` 测试依赖实际校验生成与下载产物通过；2026-12-31 真实 RSS 19 篇 `v5` EPUB 经 EPUBCheck 发现 2 个列表结构 `RSC-005` 错误，模板 `v6` 已修复 `ul`/`ol` 直接子元素规范化并通过自动化测试（真实批次尚未重新生成/发送复检）。阶段 6 手动 SMTP 发送（`POST /api/v1/delivery/batches/{id}/send`、`delivery_attempt` 状态机、EPUB 附件 MIME 发送与显式重发审计）后端代码、自动化测试与文档已完成：仅 `READY` 批次可直接发送并登记发送尝试/租约，SMTP 结果映射 `SENT`/`FAILED`/`UNCERTAIN` 与 `ACCEPTED`/`REJECTED`/`UNKNOWN`，过期/缺失 `SENDING` 租约保守核对为 `UNCERTAIN` 且不自动重发，`SENT`/`FAILED`/`UNCERTAIN` 必须显式 `confirmResend=true` 并克隆不可变快照创建带 `resent_from_batch_id` 的新批次；真实外部 SMTP 已多次接受测试书与真实 19 篇 RSS 批次，v4 可重排、v5 封面可见已有设备反馈，但 19 篇批次与 `v6` 的 Kindle 设备确认及容器验证仍待完成。跨阶段待办任务 Swagger/OpenAPI（2026-12-27）后端代码、自动化测试与文档已完成：引入 `springdoc-openapi-starter-webmvc-ui:2.10.3` 生成 OpenAPI 3.1.0 描述与 Swagger UI；默认 `OPENAPI_ENABLED=false` 不挂载，按用户要求显式启用后文档/UI 只读入口允许匿名查看（默认 `/api/v1/openapi`、`/api/v1/openapi.yaml`、`/api/v1/openapi/swagger-config`、`/api/v1/swagger-ui.html` 与 `/api/v1/swagger-ui/**`），业务 API 仍由全局 `AuthInterceptor` 与 CSRF 保护；关闭默认静态资源映射使 `/webjars/**`、`/swagger-ui/**`、`/v3/api-docs` 等返回 404；启动校验 `openapi.*` 路径及 `springdoc.*` 一致性，拒绝独立 `SPRINGDOC_*` 绕过；契约快照 `docs/openapi/open-kindle-rss-v1.json` 纳入版本控制并由集成测试比对。真实浏览器 Swagger UI、容器/反向代理验证未执行。阶段 7.1 自动投递计划调度薄片（后端）已完成并记录验证证据：新增默认关闭的 `delivery.automation.*` 配置与范围校验、迁移 `V6`（`delivery_plan` 下一窗口游标/部分索引与 `delivery_schedule_run` 处理记录）、持久化 Quartz `DeliveryPlanJob`/触发器、按游标保留原窗口逐窗口补处理（含空窗口 `WINDOW_EMPTY` 记录与单窗口节流）、有界自动构建与可选自动发送（`SCHEDULED/READY` 且计划启用；`UNCERTAIN`/终态不自动重发，默认关闭）；阶段 7 其余积压节流/人工释放、artifact 清理 dry-run/保留策略与备份恢复演练仍待实现，前端按用户要求未修改。阶段 7.2 恢复作业与备份恢复安全门控（后端）已完成并记录验证证据：迁移 `V7` 创建 `runtime_instance_state`（随机实例令牌）、`delivery_safety_state`（默认暂停 `INITIAL_SAFE_DEFAULT` 单例行）与 `delivery_safety_event`（初始 `INITIAL_PAUSED` 事件、CHECK/NO ACTION 外键/索引/中文注释）；启动时核对数据库令牌与本地卷标记文件 `delivery.safety.instance-marker-file` 检测疑似备份恢复并自动暂停/轮换令牌；默认启用的 Quartz 持久化 `operations/recovery-job`/`recovery-trigger` 与 `RecoveryStartupRunner` 启动恢复扫描，报告过期 `POLLING`/`FETCHING`/`BUILDING` 租约并有界将过期/缺失租约的 `SENDING` 批次保守核对为 `UNCERTAIN`（不调用 `MailSender`、不自动重发）；持久门控暂停时自动计划扫描/构建/发送跳过，手动端点不受影响；受认证/CSRF 保护的 `GET /api/v1/operations/delivery-safety`、`POST /api/v1/operations/delivery-safety/pause`、`POST /api/v1/operations/delivery-safety/resume`（必须 `confirmBacklogReviewed=true` 且无 `SENDING` 批次，否则 409）与 `POST /api/v1/operations/recovery/run`；OpenAPI 契约快照同步为 8 标签/30 路径/37 操作/61 schema。阶段 7 其余积压节流/人工释放、artifact 清理 dry-run/保留策略、真实备份/恢复演练与真实进程/容器验证仍待后续；前端按用户要求未修改。阶段 7.3 数据与 EPUB artifact 清理 dry-run / 保留策略（后端）已完成并记录验证证据：新增 `operations.cleanup.*` 六类独立保留期（登录令牌/会话/轮询记录默认 30d、正文 180d、Feed 条目 365d、artifact 90d，范围 1h–3650d）与默认关闭的周期 dry-run Quartz 作业，迁移 `V8` 增加 `delivery_batch.artifact_purged_at` 与 `cleanup_run` 清理审计表，受认证/CSRF 保护的 `POST /api/v1/operations/cleanup/dry-run` 列出各候选对象 UUID/总数/截断标志且不改数据，`POST /api/v1/operations/cleanup/apply` 必须显式 `confirmApply=true`，清理正文跳过收藏与未完成/`UNCERTAIN` 批次引用、清理条目跳过收藏/批次快照引用/非终态正文并在同事务先删正文、仅对终态批次安全删除受控目录 artifact 文件成功后写清理标记；OpenAPI 契约同步为 8 标签/32 路径/39 操作/64 schema。阶段 7.4 运维状态与指标摘要（后端）已完成并记录验证证据：新增受会话保护、只读的 `GET /api/v1/operations/status`，汇总 Quartz 调度器运行/作业与触发器计数/最早下一触发时间、自动作业与自动发送配置开关、Feed 源状态/轮询状态/失败来源/过期轮询租约计数、正文各状态/过期抓取租约计数、自动投递安全门控与当前用户批次计数、SMTP 主机与非占位发件地址配置布尔值、artifact/临时目录所在卷可用与总字节及最近一次清理审计摘要；只返回计数/枚举/时间/布尔，不暴露邮箱、正文、令牌、凭据、Feed URL、路径或 Actuator 细节，不修改任何状态；新增或扩展 application 端口/适配器（`FeedSourcePollStore.statusSummary`、`ArticleContentStore.statusSummary`、`CleanupAuditStore.findLatest`、`QuartzSchedulerStatusReader`、`FileStoreStorageStatusReader`、`MailConfigurationStatusProvider`），无新配置、无新迁移，OpenAPI 契约同步为 8 标签/33 路径/40 操作/73 schema；全量 293 项测试通过。阶段 7.5 跨窗口积压限速与人工释放（后端）已完成并记录验证证据：新增 `delivery.automation.max-backlog-windows`（默认 3，范围 1–365），到期未处理窗口数超过阈值且未被释放水位覆盖时挂起该计划并保留原窗口（不创建批次、不写 `delivery_schedule_run`、不跳过、不占后续扫描、日志 `decision=BACKLOG_HOLD`）；迁移 `V9` 为 `delivery_plan` 增加可空 `backlog_hold_since`/`backlog_released_through` 与 CHECK 并新建 `delivery_backlog_release` 审计表（7 列、CHECK、NO ACTION 外键、索引、中文注释）；受会话保护的只读 `GET /api/v1/operations/delivery-backlog` 与受会话+CSRF 保护、必须显式 `confirmBacklogReviewed=true` 的 `POST /api/v1/operations/delivery-backlog/release`（未确认 409 `DELIVERY_BACKLOG_CONFIRMATION_REQUIRED`、未配置计划 404 `DELIVERY_PLAN_NOT_FOUND`、未挂起幂等 200 不写审计、实际释放事务内锁计划写水位/清挂起/追加审计）；释放不解除实例级安全门控、不发送或重发 `UNCERTAIN`/任何批次，后续自动调度按原计划窗口逐窗口补处理；仅改邮箱保留积压状态，规则变更/禁用/重启用清空；OpenAPI 契约快照同步为 8 标签/35 路径/42 操作/75 schema；全量 300 项测试通过。阶段 7.6 用户隐私删除（后端）已完成并记录验证证据：受会话保护的只读 `GET /api/v1/operations/privacy/deletion-preview` 仅返回当前用户各类个人数据、将解除的跨用户重发关联与 artifact 文件计数（不含邮箱、姓名、正文、令牌或路径，不修改数据/文件）；受会话+CSRF 保护的 `POST /api/v1/operations/privacy/delete` 必须显式 `confirmDelete=true`（否则 409 `PRIVACY_DELETION_CONFIRMATION_REQUIRED`），存在 `BUILDING`/`SENDING` 批次返回 409 `PRIVACY_DELETION_IN_PROGRESS`，任一受控 artifact 不可安全删除先只读预检返回 409 `PRIVACY_DELETION_ARTIFACT_FAILED` 且不改数据/文件；确认后在单事务内先锁计划/批次行与 `ACTIVE` 用户行，再按过滤规则→收藏→订阅→分组→投递数据→登录令牌→会话显式删除（不使用数据库级联删除），解除他人批次指向本人批次的 `resent_from_batch_id` 关联并计数，删除本人 `delivery_schedule_run` 与 `delivery_backlog_release`，删除受控 EPUB artifact，将 `app_user` 匿名停用为不可逆墓碑（清空展示名、邮箱改为 `deleted+<uuid>@deleted.invalid`、状态 `DISABLED`、保留 UUID 行维持实例级审计 NO ACTION 外键），共享 FeedSource/FeedEntry/正文与他人数据保持不变；迁移 `V10` 新建 17 列仅计数 `privacy_deletion_audit`（唯一用户、非负 CHECK、NO ACTION 外键、`deleted_at DESC` 索引、中文注释）；OpenAPI 契约快照同步为 8 标签/37 路径/44 操作/78 schema；全量 305 项测试通过。阶段 7.7 受控遗留临时文件清理（后端）已完成并记录验证证据：按代码实现修正范围为受控 artifact 根下 UUID 批次目录 `.tmp-*.epub` 与实例标记同目录 `instance-token-*.tmp`（现有抓取在内存处理、无抓取临时目录）；新增 `operations.cleanup.retention.temp-files`（`OPERATIONS_CLEANUP_RETENTION_TEMP_FILES`，默认 `1d`，范围 `1h`–`3650d`）；新增 `delivery.application.TempFileCleanupStore`/`TempFileCleanupCandidate` 与 `delivery.adapter.storage.FilesystemTempFileCleanupStore`，仅识别受控非符号链接目录中的匹配普通文件且修改时间早于截止时间，不递归、不跟随符号链接、不删除目录或非匹配文件，候选 ID 为确定性派生不透明 UUID、响应/审计/日志不输出路径或文件名；`OperationsCleanupService` 在终态 artifact 后追加 `tempFiles` 类别，apply 删除前重新校验、缺失幂等成功、单项异常计入 `failures`；迁移 `V11` 为 `cleanup_run` 增加 `temp_file_candidates`/`temp_file_affected` 并重建非负、受影响不超过候选与 dry-run 零受影响 CHECK（22 列、中文注释）；OpenAPI 快照仍为 8 标签/37 路径/44 操作/78 schema（仅 `tempFiles` 属性与描述变化）；全量 308 项测试通过。阶段 7.8 最近备份时间/过期可见性（后端）已完成并记录验证证据：新增 `operations.backup.*`（`OPERATIONS_BACKUP_STATUS_FILE` 默认 `data/runtime/last-backup-at`，Compose `app_data` 卷内路径；`OPERATIONS_BACKUP_MAX_AGE` 默认 `7d`，范围 `1h`–`365d`）；`FileBackupStatusReader` 只读解析外部备份流程原子写入的单行 UTC ISO-8601 时间戳状态文件（非符号链接普通文件、≤64 字节、不晚于当前时刻），缺失/不可读/目录/符号链接/非法/多行/超长/未来时间降级为不可用且过期，不伪造时间、不创建或修改文件、不返回路径，异常日志只记异常类名；`GET /api/v1/operations/status` 增加 `backup` 摘要（`available`/`lastBackupAt`/`ageSeconds`/`maxAgeSeconds`/`overdue`）；OpenAPI 快照同步为 8 标签/37 路径/44 操作/79 schema（新增 `BackupStatusSummary`），无新迁移/路径/错误码；全量 316 项测试通过。真实备份恢复演练、真实长时间关机积压与真实进程/容器验证仍待后续；前端单页 SPA 已于 2027-01-01 接入（见本页当前任务）。

**当前任务（2027-01-01，前端项目：设计系统、现有认证页改造与核心业务/运维页面接入，代码/组件测试/构建完成，待用户检查并提交）：** 已在现有 `open-kindle-rss-frontend` 中按用户确认的「纸张与墨绿」预览样式完成单页 React/TypeScript SPA：统一设计令牌与响应式应用壳（墨绿侧栏、纸张背景、宋体标题、暖琥珀强调；未新建独立管理应用），改造登录/验证页并接入后端既有 API 实现文章库（列表/搜索/收藏/详情/正文重试）、订阅管理（订阅/来源目录/发现 Feed/刷新/启停/删除）、投递与批次（计划配置、只读预览、批次列表与详情、创建/取消、显式发送与确认重发、受保护 EPUB 下载）、过滤规则（CRUD/预览/启停）与系统设置（运维状态/诊断/投递安全门控/积压释放/清理 dry-run 与确认 apply/隐私删除预检与确认/恢复扫描）。保留既有认证行为（magic link、`/auth/verify` 清理 token、受保护路由、CSRF 头、401 跳登录、`Retry-After` 提示、会话过期事件）；写操作沿用会话 Cookie 与 `X-CSRF-Token`，页面隐藏不作为权限边界；不新增后端 API、数据库迁移或配置；不接入未实现能力（批量订阅 UI、ZIP 诊断包、自动重试 UI、未读/含图片筛选等）；不展示或伪造密钥/路径，Kindle 邮箱仅展示脱敏值且编辑计划时必须重新输入完整邮箱。自动化验证：`npm run lint` 0 错误 0 警告、`npm run test` 7 个测试文件 20 项通过（含 5 个页面测试文件 11 项与既有认证/API 客户端 9 项，全部 mock `fetch`，不依赖真实后端/登录邮箱/SMTP）、`npm run build` 成功（chunk 体积警告：JS 约 900.87 kB，仅警告未拆分代码块）、`npm run format:check` 通过。真实浏览器 E2E、容器与真实后端/API 联调运行验证仍受既有环境阻塞，未执行；`docs/design-preview.html` 仍为未跟踪预览文件，是否保留待用户确认。

**上一任务（2027-01-01，正文图片受限抓取、批次图片快照与 EPUB 模板 `v7`，代码已由用户提交为 `b051ff0`，真实批次与实机反馈文档已同步待用户提交）：** 针对用户反馈“Kindle 已收到 RSS 新闻但没有图片”，按 docs/07/08 既有设计完成最小后端切片：迁移 `V12` 新增 `app.article_image`（按 `(feed_entry_id, image_ordinal)` 保存经重编码的 JPEG/PNG、SHA-256 内容哈希、宽高、字节数与原始 `source_url`，URL 唯一/CHECK/中文注释/NO ACTION 外键）与 `app.delivery_batch_item_image`（按 `(batch_id, feed_entry_id, image_ordinal)` 保存批次不可变图片快照，外键引用 `delivery_batch_item`，NO ACTION）；正文抓取阶段 `ArticleContentService`（`processor_version=v2`）从净化 HTML 按顺序提取去重绝对 HTTP(S) `<img src>`（过滤控制字符/空白/反斜杠/超 2048 字符/非法或相对地址），最多 `content.fetch.max-images-per-article` 张，逐张调用新增 `SafeArticleImageFetcher` 委托既有 `FeedFetcher`/`SafeFeedFetcher` 复用 SSRF、连接时 DNS 校验、逐跳重定向、TLS、超时与响应体限制；仅接受 `image/jpeg`/`image/png` 且要求实际编码格式与声明一致，先读宽高拒绝超 `max-image-pixels` 图片，再在内存中重编码去除原始元数据，重编码后单张超 `max-image-bytes` 跳过，单篇累计超 `max-total-image-bytes-per-article` 按顺序跳过后续图片；任何单张失败/超限/SSRF/畸形均不影响文章 `READY` 并保留原 `<img>`（EPUB 回退占位文本）。新增配置 `CONTENT_FETCH_IMAGES_ENABLED`（默认 `true`）与 `CONTENT_FETCH_MAX_IMAGES_PER_ARTICLE`（8，1–50）、`CONTENT_FETCH_MAX_IMAGE_BYTES`（2 MiB，1024–2097152）、`CONTENT_FETCH_MAX_TOTAL_IMAGE_BYTES_PER_ARTICLE`（6 MiB，≥单图且≤64 MiB）、`CONTENT_FETCH_MAX_IMAGE_PIXELS`（16,000,000，1–100,000,000），`ContentFetchProperties` 启动校验；`markReady` 同事务替换写入图片，手动重试/正文保留期清理/条目删除同步清理，隐私删除仅清理本人批次图片快照并保留共享 `article_image`，重发克隆图片快照归属新批次；EPUB 生成器模板提升为 `v7`，只读快照字节、按重编码内容哈希去重写入 `EPUB/images/<hash>.<jpg|png>` 并登记 OPF manifest，章节按原始 `src` 与快照 `source_url` 精确匹配映射相对路径，缺失/失败显示可读占位文本，图片计入 ZIP 条目上限，生成保持确定性字节；`EpubValidator` 校验 manifest 图片 MIME、所有 `EPUB/images/*` 已登记、XHTML `<img>` 仅本地有效路径并拒绝远程/越界/未登记/哈希与 MIME 冲突；同步 `.env.example`、`docs/02`/`05`/`06`/`07`/`08`/`12`/`14`/`16`/`17`、`README.md`、`DEVELOPMENT.md`，无新增 API/错误码/OpenAPI/邮件主题变化，旧 `v1`–`v6` 产物不自动重建。全量 `./mvnw -B clean verify` 通过 337 项（2027-01-01T11:36:18+08:00，`BUILD SUCCESS`）；图片/EPUB 定向测试全通过（`SafeArticleImageFetcherTest` 3、`ContentFetchPropertiesTest` 2、`DefaultEpubGeneratorTest` 6、`EpubCheckValidationTest` 1、`ArticleContentIntegrationTest` 7、`DeliveryBatchIntegrationTest` 5、`DeliverySendIntegrationTest` 5、`PrivacyDeletionIntegrationTest` 3、`CleanupIntegrationTest` 3）。2027-01-01 真实 `v7` 含图片批次已验证并发送：`https://www.tmtpost.com/rss.xml` 发现仍成功解析标题“钛媒体：引领未来商业与生活新知”/`zh-CN`，但当刻源站 RSS 的 `channel` 无 `<item>`（原始 curl 同样为空，轮询 `SUCCESS`/HTTP 200/`entriesSeen=0`）；为验证图片链路，使用同一源下当前钛媒体首页 19 篇真实文章链接入库后真实抓取，正文 `READY=19`，`article_image` 48 张（45 JPEG/3 PNG，16 篇含图，共 6,168,096 字节）；批次 `959d25f0-de41-43e0-9d98-1c7013da3266`（19 条全 `FULL_TEXT`、48 张快照）生成 `open-kindle-rss-2026-12-31-959d25f0.epub`（5,434,703 字节，SHA-256 `17f8cd8188f679fbf0af6210fa0803e382ee4831a4eb405bfb08ca0e51be8554`，模板 `v7`/`epub3-java-1`，ZIP 71 项、19 章、45 个去重正文图片文件、图片共 6,055,320 字节），EPUBCheck `5.4.0` 0 fatal/error/warning，真实 SMTP 发送 `SENT`/`ACCEPTED`，Message-ID `<769463695.2.1798775071371@mac>`。2027-01-01 用户在目标 Kindle 实机确认：该批次图片能正常加载、清晰度可以、排版正常（设备端验证完成）。未验证/阻塞：真实恶意图片/解码炸弹/出站策略、容器与 NAS 部署未执行；此前 `v6` 真实批次仍未重新生成/发送；RSS 空 `<item>` 为上游当时状态，非本任务代码缺陷；原版图片语义仍 TBD。

**上一任务（2026-12-31，真实 RSS 全链路、Character Set 与模板 `v6` 修复，代码完成待用户检查并提交）：** 已用真实 `https://www.tmtpost.com/rss.xml` 跑通发现→订阅→刷新→正文抓取→预览→批次→EPUB→真实 SMTP 发送：源标题“钛媒体：引领未来商业与生活新知”，首次轮询 `SUCCESS`/HTTP 200，`entriesSeen=19`、`entriesInserted=19`，正文 `READY=19`，预览/批次含 19 条 `FULL_TEXT=19`；真实批次 `ecf08376-a0a9-4844-a6e6-7d3294b219ce` 生成 `open-kindle-rss-2026-12-30-ecf08376.epub`（125,846 字节，SHA-256 `7e7952aa92ac592b6780816a04b49fe7948d5b2ae81f8cd2b910dfaae107b4b1`，模板 `v5`，26 个 ZIP 条目、19 章、无 SVG、PNG 封面 1200x1600），通过真实 `SmtpMailSender` 发送并记录 `SEND_BATCH_STATUS=SENT`、`SEND_ATTEMPT_STATUS=ACCEPTED`、SMTP Message-ID `<1838057990.2.1798729751365@mac>`。真实抓取暴露并已修复两处缺陷：（1）`SafeFeedFetcher` 规范化 `Content-Type` 时丢失 `charset`，导致 `text/xml;charset=UTF-8` 被 Rome 按 US-ASCII 解码、中文损坏；现保留并规范化完整参数（如 `text/xml; charset=UTF-8`），补充 `SafeFeedFetcherTest`/`RomeFeedParserTest` 回归用例。（2）该真实 `v5` EPUB 经 EPUBCheck `5.4.0` 报告 2 个 `RSC-005` 错误（`chapter-0012.xhtml`/`chapter-0016.xhtml` 的 `<ul><span></span></ul>` 非法）；`EpubHtmlRenderer` 新增 `renderList` 将 `ul`/`ol` 非 `li` 直接子元素归并入 `li`、跳过空白并递归处理嵌套列表，`TEMPLATE_VERSION` 提升为 `v6`，补充 `DefaultEpubGeneratorTest`/`EpubCheckValidationTest` 回归断言。同步 `docs/02`/`06`/`07`/`08`/`09`/`10`/`12`/`14`/`15`/`16`/`17`、`README.md`、`DEVELOPMENT.md`；无迁移/API/配置/错误码/OpenAPI/邮件主题变化，既有 `v1`–`v5` 产物不自动重建。全量 327 项测试通过（2026-12-31T23:13:07+08:00）；定向字符集测试 13 项、EPUB/EPUBCheck 测试 6 项通过。用户此前反馈 `v4` 可重排、`v5` 封面“好像是封面”；当前真实 `v5` 批次仅证明 SMTP 接受，不等同于 Kindle 设备已收到，且该文件含上述列表结构错误；修复后的 `v6` 尚未重新生成/发送，等待用户确认是否重发及检查提交。此前 v5 封面修复任务已完成（见变更记录）。

**上一任务（2026-12-31，阶段 7.9 后端已提交为 `36f3581`）：** 脱敏运维诊断摘要（映射 OPS-04/AC-11/SEC-04）：新增受会话保护、只读的 `GET /api/v1/operations/diagnostics`，返回应用名称/构建版本（`build-info` 优先、JAR manifest 回退、否则 `unknown`）/Java 版本、JDBC metadata 数据库可达性与产品名称/版本、Flyway 版本化迁移当前版本/已应用数/待应用数/是否最新、liveness/readiness 探针状态码（不读取含邮件健康检查的聚合健康，避免触发外部 SMTP）及既有 `OperationsStatus` 摘要；各观测点独立隔离异常并安全降级，日志仅记异常类名，响应不含邮箱、正文、token、凭据、完整 URL 查询参数、JDBC 连接串/主机/用户名/密码、路径或异常消息；不触发抓取/邮件/清理或状态写入；`pom.xml` 增加 `build-info` 生成；无新迁移/配置/错误码，OpenAPI 快照同步为 8 标签/38 路径/45 操作/84 schema；2026-12-31T21:42:35+08:00 全量 324 项测试通过；当前仅提供摘要 API，不生成/下载 ZIP 诊断包，不提供错误码样例，也不导出配置存在性布尔值。上一任务阶段 7.8 已由用户提交为 `9679d32`，全量 316 项测试通过。

**上一任务（2026-12-31，阶段 7.8 后端已完成并提交）：** 最近备份时间/过期可见性数据来源（映射 OPS-04/SEC-04）：新增 `operations.backup.*`（`OPERATIONS_BACKUP_STATUS_FILE` 默认 `data/runtime/last-backup-at`，Compose 为 `app_data` 卷内路径；`OPERATIONS_BACKUP_MAX_AGE` 默认 `7d`，范围 `1h`–`365d`）；`FileBackupStatusReader` 只读解析外部备份流程原子写入的单行 UTC ISO-8601 时间戳状态文件（非符号链接普通文件、≤64 字节、不晚于当前时刻），缺失/不可读/目录/符号链接/非法/多行/超长/未来时间降级为不可用且过期，不伪造时间、不创建或修改文件、不返回路径，异常日志只记异常类名；`GET /api/v1/operations/status` 增加 `backup` 摘要（`available`/`lastBackupAt`/`ageSeconds`/`maxAgeSeconds`/`overdue`），同步配置示例、OpenAPI 快照（8 标签/37 路径/44 操作/79 schema）与文档，无新迁移/API 路径/错误码。全量 316 项测试通过（`./mvnw -B clean verify`，`BUILD SUCCESS`，2026-12-31T21:31:45+08:00）。上一任务阶段 7.7 已由用户提交为 `7f8f65d`，全量 308 项测试通过。

**上一任务（2026-12-29，阶段 7.7 后端已完成并提交）：** 受控遗留临时文件清理（映射 OPS-03/AC-12/SEC-01/SEC-04）：已完成 `operations.cleanup.retention.temp-files`（本项目候选默认 `1d`，范围 `1h`–`3650d`）、受控 artifact 批次目录 `.tmp-*.epub` 与实例标记目录 `instance-token-*.tmp` 的只读扫描/安全删除适配器、清理 dry-run/apply 接入与异常隔离、`V11` 扩展 `cleanup_run` 两计数列与 CHECK（22 列）及 OpenAPI/文档同步；代码证据显示现有抓取在内存处理、无抓取临时目录，已按实现修正文档。全量 308 项测试通过（`./mvnw -B clean verify`，`BUILD SUCCESS`，2026-12-29T23:05:50+08:00）。

**上一任务（2026-12-29，阶段 7.6 后端已完成并提交）：** 用户隐私删除（后端，映射 OPS-02/OPS-03/AC-11/SEC-01/SEC-04）：已完成只读删除预检与显式确认删除 API、按当前用户边界显式清理个人数据与投递数据、解除跨用户重发关联、受控删除本人 EPUB artifact、`app_user` 不可逆匿名停用墓碑化、`V10` 脱敏计数审计与 OpenAPI/文档同步；全量 305 项测试通过（`./mvnw -B clean verify`，`BUILD SUCCESS`，2026-12-29T22:55:26+08:00）。

**上一任务（2026-12-29，阶段 7.5 后端已完成并提交）：** 跨窗口积压限速与人工释放策略（映射 AC-11/OPS-02/AC-08/SEC-01/SEC-04）：新增 `delivery.automation.max-backlog-windows`（默认 3，范围 1–365），超阈值时挂起计划并保留原窗口（不建批次/不跳过/不占后续扫描），迁移 `V9` 持久化挂起/释放水位与 `delivery_backlog_release` 审计；新增受保护 `GET /api/v1/operations/delivery-backlog` 与必须显式 `confirmBacklogReviewed=true` 的 `POST /api/v1/operations/delivery-backlog/release`，释放后逐窗口补处理且不绕过安全门控/`UNCERTAIN` 保护；全量 300 项测试通过。上一任务阶段 7.4 已由用户提交为 `70bfb3b`。

**最近更新：** 2027-01-01

## 阶段状态

| 阶段 | 状态 | 证据/链接 | 阻塞或备注 |
|---|---|---|---|
| 0 验证与架构基线 | 进行中（0.1 框架骨架；0.2 数据层基线；Lombok 接入；环境样例与数据库密码 `_FILE` 读取；模块依赖规则/ArchUnit；基线表/列数据库备注与 identity 实体 JavaDoc 已完成） | [open-kindle-rss-backend/](../open-kindle-rss-backend/)、[open-kindle-rss-frontend/](../open-kindle-rss-frontend/)、[DEVELOPMENT.md](../DEVELOPMENT.md)、[.env.example](../.env.example)、[ADR-0004](decisions/ADR-0004-engineering-baseline.md)、[docs/03](03-architecture.md)、[ModuleArchitectureTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/architecture/ModuleArchitectureTest.java)、[V1__baseline.sql](../open-kindle-rss-backend/src/main/resources/db/migration/V1__baseline.sql)、[V2__baseline_comments.sql](../open-kindle-rss-backend/src/main/resources/db/migration/V2__baseline_comments.sql)、[V3__quartz_schema.sql](../open-kindle-rss-backend/src/main/resources/db/migration/V3__quartz_schema.sql) | Compose/真实容器验证待做；其他 secret `_FILE` 随对应模块实现；原版行为仍 TBD |
| 1 骨架与身份 | 代码与自动化完成，运行验证阻塞（1.1–1.12 已完成；含 CSRF、默认认证拦截、前端登录/验证/受保护 SPA、两用户隔离测试、管理员语义文档、Compose/Dockerfile/nginx 基线） | [compose.yaml](../compose.yaml)、[AuthController.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/identity/adapter/web/AuthController.java)、[IdentityWebConfiguration.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/identity/adapter/web/IdentityWebConfiguration.java)、[CsrfTokens.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/identity/adapter/web/CsrfTokens.java)、[AuthInterceptor.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/identity/adapter/web/AuthInterceptor.java)、[CsrfInterceptor.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/identity/adapter/web/CsrfInterceptor.java)、[TwoUserIsolationIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/identity/TwoUserIsolationIntegrationTest.java)、[LoginRateLimiter.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/identity/application/LoginRateLimiter.java)、[App.tsx](../open-kindle-rss-frontend/src/App.tsx)、[LoginPage.tsx](../open-kindle-rss-frontend/src/pages/LoginPage.tsx)、[VerifyPage.tsx](../open-kindle-rss-frontend/src/pages/VerifyPage.tsx)、[App.test.tsx](../open-kindle-rss-frontend/src/App.test.tsx)、[docs/11](11-deployment-nas.md)、[docs/12](12-configuration-security.md)、[docs/16](16-acceptance.md) | 本机无 Docker：Compose/容器/独立 PostgreSQL/真实浏览器与 HTTPS 代理验证未执行；反向代理单 IP 限流限制见 docs/11；原版行为仍 TBD |
| 2 目录与订阅 | 后端代码、自动化测试与文档完成；2026-12-31 tmtpost 单次实网完成；前端订阅管理页已接入（组件测试 mock `fetch`，真实后端/浏览器未验证） | [CatalogController.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/catalog/adapter/web/CatalogController.java)、[FeedDiscoveryService.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/catalog/application/FeedDiscoveryService.java)、[SafeFeedFetcher.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/catalog/adapter/fetch/SafeFeedFetcher.java)、[ValidatingDnsResolver.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/catalog/adapter/fetch/ValidatingDnsResolver.java)、[SubscriptionController.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/subscription/adapter/web/SubscriptionController.java)、[SubscriptionService.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/subscription/application/SubscriptionService.java)、[CatalogSubscriptionIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/catalog/CatalogSubscriptionIntegrationTest.java)、[SafeFeedFetcherTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/catalog/adapter/fetch/SafeFeedFetcherTest.java)、[FeedUrlPolicyTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/catalog/application/FeedUrlPolicyTest.java)、[docs/06](06-api.md)、[docs/07](07-rss-fetch-content.md)、[docs/16](16-acceptance.md) | 前端订阅管理页已接入（组件测试 mock `fetch`，真实后端/浏览器未验证）；2026-12-31 已对 `https://www.tmtpost.com/rss.xml` 完成真实抓取/发现/订阅（顺带修复响应 `charset` 保留缺陷）；其他真实站点、真实 HTTP/DNS rebinding、浏览器 E2E 与容器验证未执行；`/subscriptions/{id}/refresh` 与轮询已在阶段 3 完成；发现目录初始数据/来源审核及 curated/community/user-added 来源标识仍 TBD（当前无相应字段，未默认共享个人添加项） |
| 3 轮询与条目 | 后端代码、自动化测试与文档完成；2026-12-31 tmtpost 单次实网轮询完成；故障注入验证未执行 | [V3__quartz_schema.sql](../open-kindle-rss-backend/src/main/resources/db/migration/V3__quartz_schema.sql)、[PollingProperties.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/config/PollingProperties.java)、[FeedPollService.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/ingestion/application/FeedPollService.java)、[FeedEntryNormalizer.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/ingestion/application/FeedEntryNormalizer.java)、[JdbcFeedEntryStore.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/ingestion/adapter/persistence/JdbcFeedEntryStore.java)、[JdbcPollRunStore.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/ingestion/adapter/persistence/JdbcPollRunStore.java)、[JdbcFeedSourcePollStore.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/catalog/adapter/persistence/JdbcFeedSourcePollStore.java)、[SourcePollJob.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/ingestion/adapter/scheduler/SourcePollJob.java)、[PollingScheduleConfiguration.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/ingestion/adapter/scheduler/PollingScheduleConfiguration.java)、[RomeFeedParser.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/catalog/adapter/feed/RomeFeedParser.java)、[SafeFeedFetcher.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/catalog/adapter/fetch/SafeFeedFetcher.java)、[SubscriptionController.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/subscription/adapter/web/SubscriptionController.java)、[PollingIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/ingestion/PollingIntegrationTest.java)、[FeedEntryNormalizerTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/ingestion/FeedEntryNormalizerTest.java)、[QuartzSchedulingIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/ingestion/QuartzSchedulingIntegrationTest.java)、[RomeFeedParserTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/catalog/adapter/feed/RomeFeedParserTest.java)、[docs/04](04-domain-and-states.md)、[docs/05](05-database.md)、[docs/06](06-api.md)、[docs/07](07-rss-fetch-content.md)、[docs/10](10-scheduling-recovery.md)、[docs/12](12-configuration-security.md)、[docs/16](16-acceptance.md) | 2026-12-31 `https://www.tmtpost.com/rss.xml` 首次真实轮询 HTTP 200、入库 19 条；真实公网条件请求/304/ETag、真实进程中断与 Quartz misfire/重启故障注入、多实例集群模式、自动调度积压限流未验证；原版 410/4xx 自动禁用语义仍 TBD（当前按候选策略将非重试永久错误标记 `INVALID`）；手动刷新当前同步返回结果摘要而非后台 202；前端文章库页已接入（组件测试 mock `fetch`，真实后端/浏览器未验证）；本机无 Docker |
| 4 正文/搜索/规则/收藏 | 4.1 正文抓取与净化、4.2 条目列表/搜索/收藏、4.3 过滤规则 CRUD/预览后端完成；阶段 4 后端切片已齐；前端文章库/规则页已接入（组件测试 mock `fetch`，真实后端/浏览器未验证） | [ArticleContentService.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/content/application/ArticleContentService.java)、[JdbcArticleContentStore.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/content/adapter/persistence/JdbcArticleContentStore.java)、[SafeArticleFetcher.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/content/adapter/fetch/SafeArticleFetcher.java)、[ReadabilityArticleExtractor.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/content/adapter/extract/ReadabilityArticleExtractor.java)、[ContentFetchProperties.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/config/ContentFetchProperties.java)、[LibraryProperties.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/config/LibraryProperties.java)、[EntryController.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/library/adapter/web/EntryController.java)、[FavoriteController.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/library/adapter/web/FavoriteController.java)、[FilterRuleController.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/library/adapter/web/FilterRuleController.java)、[EntryDetailService.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/library/application/EntryDetailService.java)、[EntryListService.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/library/application/EntryListService.java)、[FilterRuleService.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/library/application/FilterRuleService.java)、[FilterRuleEvaluator.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/library/application/FilterRuleEvaluator.java)、[LibraryCursor.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/library/application/LibraryCursor.java)、[JdbcEntryQueryStore.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/library/adapter/persistence/JdbcEntryQueryStore.java)、[JdbcFavoriteStore.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/library/adapter/persistence/JdbcFavoriteStore.java)、[JdbcFilterRuleStore.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/library/adapter/persistence/JdbcFilterRuleStore.java)、[SubscriptionDeletionHandler.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/subscription/application/SubscriptionDeletionHandler.java)、[FilterRuleSubscriptionCleanup.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/library/application/FilterRuleSubscriptionCleanup.java)、[ArticleContentIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/content/ArticleContentIntegrationTest.java)、[ReadabilityArticleExtractorTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/content/adapter/extract/ReadabilityArticleExtractorTest.java)、[LibraryCursorTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/library/application/LibraryCursorTest.java)、[EntryLibraryIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/library/EntryLibraryIntegrationTest.java)、[FilterRuleEvaluatorTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/library/application/FilterRuleEvaluatorTest.java)、[FilterRuleIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/library/FilterRuleIntegrationTest.java)、[docs/06](06-api.md)、[docs/07](07-rss-fetch-content.md)、[docs/16](16-acceptance.md) | 搜索当前为参数化 `ILIKE` 子串匹配，`tsvector`/GIN、中文分词、相关度排序未实现（V-05 TBD）；过滤规则为规则间 OR、无 AND/OR 分组、无草稿规则预览、`REGEX` 明确拒绝，阶段 5.2 投递批次快照已复用同一 `FilterRuleEvaluator` 并通过一致性测试（V-04 TBD）；前端文章库/规则/收藏页面已接入（组件测试 mock `fetch`，真实后端/浏览器未验证）；2026-12-31 真实 RSS 全链路已完成 19 篇文章抓取与净化（`READY=19`）；真实 HTTP 客户端异常/重定向、恶意超大页面实测、真实数据规模查询计划未执行；单来源正文开关、站点级选择器、robots.txt 策略仍 TBD；2027-01-01 已扩展受限正文图片抓取/重编码/持久化（见当前任务），真实公网图片抓取已执行（48 张通过校验并重编码），Kindle 实机显示已确认正常；远端数据库实际报告 PostgreSQL 16.3 |
| 5 EPUB 3 | 5.1 投递计划与只读候选预览、5.2 批次登记/不可变快照/唯一键幂等/租约/取消、5.3 EPUB 3 确定性生成/受控 artifact/受保护下载与 EPUBCheck 后端完成；前端投递与批次页已接入（组件测试 mock `fetch`，真实后端/浏览器未验证） | [DeliveryController.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/adapter/web/DeliveryController.java)、[DeliveryPlanService.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/application/DeliveryPlanService.java)、[DeliveryPreviewService.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/application/DeliveryPreviewService.java)、[DeliveryCandidateSelector.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/application/DeliveryCandidateSelector.java)、[DeliveryBatchService.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/application/DeliveryBatchService.java)、[DeliveryBatchBuildService.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/application/DeliveryBatchBuildService.java)、[DeliveryBatchDownloadService.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/application/DeliveryBatchDownloadService.java)、[FilesystemEpubArtifactStore.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/adapter/storage/FilesystemEpubArtifactStore.java)、[DeliveryBatchStatus.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/domain/DeliveryBatchStatus.java)、[DeliveryWindowPolicy.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/domain/DeliveryWindowPolicy.java)、[JdbcDeliveryPlanStore.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/adapter/persistence/JdbcDeliveryPlanStore.java)、[JdbcDeliveryBatchStore.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/adapter/persistence/JdbcDeliveryBatchStore.java)、[DefaultEpubGenerator.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/epub/adapter/DefaultEpubGenerator.java)、[EpubHtmlRenderer.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/epub/adapter/EpubHtmlRenderer.java)、[EpubValidator.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/epub/adapter/EpubValidator.java)、[EpubProperties.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/config/EpubProperties.java)、[V4__delivery_batch_item_content_source.sql](../open-kindle-rss-backend/src/main/resources/db/migration/V4__delivery_batch_item_content_source.sql)、[V5__delivery_batch_epub_metadata.sql](../open-kindle-rss-backend/src/main/resources/db/migration/V5__delivery_batch_epub_metadata.sql)、[DeliveryProperties.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/config/DeliveryProperties.java)、[EntryWindowQueryStore.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/library/application/EntryWindowQueryStore.java)、[JdbcEntryWindowQueryStore.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/library/adapter/persistence/JdbcEntryWindowQueryStore.java)、[DeliveryWindowPolicyTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/delivery/domain/DeliveryWindowPolicyTest.java)、[DeliveryBatchTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/delivery/domain/DeliveryBatchTest.java)、[DeliveryBatchCursorTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/delivery/application/DeliveryBatchCursorTest.java)、[DeliveryBatchBuildServiceTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/delivery/application/DeliveryBatchBuildServiceTest.java)、[FilesystemEpubArtifactStoreTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/delivery/adapter/storage/FilesystemEpubArtifactStoreTest.java)、[DefaultEpubGeneratorTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/epub/adapter/DefaultEpubGeneratorTest.java)、[EpubCheckValidationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/epub/adapter/EpubCheckValidationTest.java)、[EpubPropertiesTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/config/EpubPropertiesTest.java)、[DeliveryIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/delivery/DeliveryIntegrationTest.java)、[DeliveryBatchIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/delivery/DeliveryBatchIntegrationTest.java)、[DeliveryEpubIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/delivery/DeliveryEpubIntegrationTest.java)、[DeliveryPreviewLimitsIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/delivery/DeliveryPreviewLimitsIntegrationTest.java)、[DeliveryPropertiesTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/config/DeliveryPropertiesTest.java)、[docs/08](08-epub.md)、[docs/06](06-api.md)、[docs/10](10-scheduling-recovery.md)、[docs/16](16-acceptance.md) | Quartz `DeliveryPlanJob` 自动调度、有界构建与可选自动发送已在阶段 7.1 实现自动化部分（默认关闭）；阶段 7.2 已补恢复作业、备份恢复安全门控与运维恢复 API；阶段 7.3 已补数据/artifact 清理 dry-run 与保留策略；阶段 7 其余积压节流/运维状态与指标面板、旧临时文件/隐私删除清理及阶段 8 部署未实现，真实进程重启/misfire/备份恢复演练/多实例/容器、目标 Kindle 19 篇批次/`v6` 设备确认、目录权限未验证；2027-01-01 模板 `v7` 已支持正文图片内嵌并通过自动化/EPUBCheck，真实 `v7` 含图片批次已生成并 SMTP `SENT`/`ACCEPTED`，用户已在目标 Kindle 实机确认图片正常加载、清晰度可以、排版正常；2026-12-31 真实外部 SMTP 已接受测试书与 19 篇真实批次，v4 可重排/v5 封面可见已获设备反馈，真实 v5 EPUB 的 2 个列表结构错误已由模板 `v6` 修复但尚未重新生成/发送复检；V-06/V-07/V-08/V-10 仍 TBD |
| 6 SMTP/手动投递 | 后端代码、自动化测试与文档完成；真实外部 SMTP 已接受测试书与 19 篇真实 RSS 批次；Kindle 19 篇批次/`v6` 设备确认、独立日志审查与容器验证阻塞 | [DeliveryController.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/adapter/web/DeliveryController.java)、[DeliveryBatchSendService.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/application/DeliveryBatchSendService.java)、[DeliveryBatchSendClaim.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/application/DeliveryBatchSendClaim.java)、[DeliveryBatchSendReconcileOutcome.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/application/DeliveryBatchSendReconcileOutcome.java)、[DeliveryBatchSendResult.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/application/DeliveryBatchSendResult.java)、[JdbcDeliveryBatchStore.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/adapter/persistence/JdbcDeliveryBatchStore.java)、[DeliveryBatchBuildService.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/application/DeliveryBatchBuildService.java)、[MailMessage.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/mail/application/MailMessage.java)、[MailAttachment.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/mail/application/MailAttachment.java)、[SmtpMailSender.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/mail/adapter/smtp/SmtpMailSender.java)、[DeliveryProperties.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/config/DeliveryProperties.java)、[SmtpMailSenderTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/mail/adapter/smtp/SmtpMailSenderTest.java)、[DeliverySendIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/delivery/DeliverySendIntegrationTest.java)、[DeliverySmtpDeliveryIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/delivery/DeliverySmtpDeliveryIntegrationTest.java)、[DeliveryPropertiesTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/config/DeliveryPropertiesTest.java)、[docs/06](06-api.md)、[docs/09](09-kindle-delivery.md)、[docs/12](12-configuration-security.md)、[docs/14](14-testing.md)、[docs/16](16-acceptance.md) | 本机无 Docker：Compose/容器/独立 PostgreSQL 验证未执行；2026-12-31 真实外部 SMTP 已成功发送多封测试 EPUB 与 19 篇真实 RSS 批次，用户反馈 v4 可重排、v5 封面可见，但真实 19 篇 `v5` 批次（含 2 个 EPUBCheck 列表结构错误）与修复后的 `v6` 尚未取得 Kindle 设备接收/阅读确认；用户反馈收到 RSS 新闻但无图片，模板 `v7` 已加入正文图片内嵌，2027-01-01 真实 `v7` 含图片批次已发送且用户实机确认图片正常加载、清晰度可以、排版正常；真实 SMTP 服务商长期稳定性/TLS/认证细节、独立日志审查与自动重试未验证，阶段 7 自动发送仅 mock `MailSender`；原版 V-10 仍 TBD |
| 跨阶段任务 | Swagger/OpenAPI 后端接入完成，默认关闭；显式启用后文档/UI 可匿名只读，业务 API 仍需登录+CSRF；真实浏览器/容器/反向代理验证阻塞 | [OpenApiProperties.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/config/OpenApiProperties.java)、[OpenApiConfiguration.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/config/OpenApiConfiguration.java)、[OpenApiSpringdocAlignmentConfiguration.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/config/OpenApiSpringdocAlignmentConfiguration.java)、[AppConfiguration.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/config/AppConfiguration.java)、[IdentityWebConfiguration.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/identity/adapter/web/IdentityWebConfiguration.java)、[application.yaml](../open-kindle-rss-backend/src/main/resources/application.yaml)、[OpenApiPropertiesTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/config/OpenApiPropertiesTest.java)、[OpenApiSpringdocAlignmentConfigurationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/config/OpenApiSpringdocAlignmentConfigurationTest.java)、[OpenApiDisabledIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/operations/OpenApiDisabledIntegrationTest.java)、[OpenApiIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/operations/OpenApiIntegrationTest.java)、[OpenApiCustomPathIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/operations/OpenApiCustomPathIntegrationTest.java)、[open-kindle-rss-v1.json](openapi/open-kindle-rss-v1.json)、[docs/06](06-api.md)、[docs/12](12-configuration-security.md)、[docs/14](14-testing.md) | 本机无 Docker：容器/Compose、独立 PostgreSQL 与 nginx/HTTPS 反向代理未验证；未在真实浏览器加载 Swagger UI、未执行远程 CI；Swagger UI 不自动派生 CSRF 令牌；原版 V-01 至 V-10 无变化 |
| 7 自动计划/恢复 | 进行中：7.1 自动投递计划调度薄片、7.2 恢复作业与备份恢复安全门控（后端）、7.3 数据与 EPUB artifact 清理 dry-run / 保留策略（后端）、7.4 运维状态与指标摘要（后端）、7.5 跨窗口积压限速与人工释放（后端）、7.6 用户隐私删除（后端）、7.7 受控遗留临时文件清理（后端）、7.8 最近备份时间/过期可见性（后端）、7.9 脱敏运维诊断摘要（后端）完成并通过自动化测试（默认暂停门控、疑似备份恢复检测、Quartz `RecoveryJob`、启动恢复扫描、人工核查/暂停/恢复/手动扫描 API、有界保守核对 `UNCERTAIN`、默认关闭周期清理 dry-run、独立保留期、dry-run 候选与显式确认 apply、收藏/批次引用/未完成/`UNCERTAIN` 保护、`cleanup_run` 审计、终态 artifact 安全删除与标记、运维状态摘要与最近清理摘要、跨窗口积压阈值挂起与人工确认释放/释放水位逐窗口补处理/释放审计/OpenAPI 同步、隐私删除只读预检与显式确认删除/显式依赖顺序清理/跨用户重发关联解除/受控 artifact 预检与删除/`app_user` 匿名停用墓碑化/`V10` 脱敏计数审计/OpenAPI 同步、受控遗留 `.tmp-*.epub`/`instance-token-*.tmp` 保留期清理与防符号链接/路径脱敏/`V11` 计数审计、最近备份时间/过期可见性只读状态文件解析与脱敏/降级/不伪造时间）；系统设置/运维前端页面已接入（只读状态/诊断/安全门控/积压/清理/隐私/恢复扫描，含显式确认门控；组件测试 mock `fetch`，真实后端/浏览器未验证） | [docs/10](10-scheduling-recovery.md)、[docs/05](05-database.md)、[DeliveryAutomationService.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/application/DeliveryAutomationService.java)、[DeliveryScheduleConfiguration.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/adapter/scheduler/DeliveryScheduleConfiguration.java)、[DeliveryPlanJob.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/adapter/scheduler/DeliveryPlanJob.java)、[DeliveryAutomationProperties.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/config/DeliveryAutomationProperties.java)、[V6__delivery_schedule_cursor_and_run.sql](../open-kindle-rss-backend/src/main/resources/db/migration/V6__delivery_schedule_cursor_and_run.sql)、[DeliverySafetyService.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/application/DeliverySafetyService.java)、[DeliverySafetyProperties.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/config/DeliverySafetyProperties.java)、[OperationsRecoveryProperties.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/config/OperationsRecoveryProperties.java)、[RecoveryService.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/operations/application/RecoveryService.java)、[RecoveryJob.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/operations/adapter/scheduler/RecoveryJob.java)、[RecoveryStartupRunner.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/operations/adapter/startup/RecoveryStartupRunner.java)、[OperationsController.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/operations/adapter/web/OperationsController.java)、[V7__delivery_safety_gate_and_runtime_instance.sql](../open-kindle-rss-backend/src/main/resources/db/migration/V7__delivery_safety_gate_and_runtime_instance.sql)、[DeliveryAutomationIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/delivery/DeliveryAutomationIntegrationTest.java)、[DeliveryAutomationAutoSendIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/delivery/DeliveryAutomationAutoSendIntegrationTest.java)、[DeliveryQuartzSchedulingIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/delivery/DeliveryQuartzSchedulingIntegrationTest.java)、[DeliverySafetyIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/operations/DeliverySafetyIntegrationTest.java)、[DeliverySafetyStartupIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/operations/DeliverySafetyStartupIntegrationTest.java)、[RecoveryIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/operations/RecoveryIntegrationTest.java)、[DatabaseMigrationIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/database/DatabaseMigrationIntegrationTest.java) 、[OperationsCleanupProperties.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/config/OperationsCleanupProperties.java)、[OperationsCleanupService.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/operations/application/OperationsCleanupService.java)、[CleanupJob.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/operations/adapter/scheduler/CleanupJob.java)、[CleanupScheduleConfiguration.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/operations/adapter/scheduler/CleanupScheduleConfiguration.java)、[JdbcCleanupAuditStore.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/operations/adapter/persistence/JdbcCleanupAuditStore.java)、[V8__cleanup_retention_and_audit.sql](../open-kindle-rss-backend/src/main/resources/db/migration/V8__cleanup_retention_and_audit.sql)、[CleanupIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/operations/CleanupIntegrationTest.java)、[CleanupQuartzSchedulingIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/operations/CleanupQuartzSchedulingIntegrationTest.java)、[CleanupScheduleConfigurationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/operations/adapter/scheduler/CleanupScheduleConfigurationTest.java)、[OperationsCleanupPropertiesTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/config/OperationsCleanupPropertiesTest.java)、[OperationsStatusService.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/operations/application/OperationsStatusService.java)、[OperationsStatus.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/operations/application/OperationsStatus.java)、[QuartzSchedulerStatusReader.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/operations/adapter/scheduler/QuartzSchedulerStatusReader.java)、[FileStoreStorageStatusReader.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/operations/adapter/storage/FileStoreStorageStatusReader.java)、[SmtpMailConfigurationStatusProvider.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/mail/adapter/smtp/SmtpMailConfigurationStatusProvider.java)、[OperationsStatusIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/operations/OperationsStatusIntegrationTest.java)、[QuartzSchedulerStatusReaderTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/operations/adapter/scheduler/QuartzSchedulerStatusReaderTest.java)、[SmtpMailConfigurationStatusProviderTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/mail/adapter/smtp/SmtpMailConfigurationStatusProviderTest.java)、[DeliveryBacklogService.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/application/DeliveryBacklogService.java)、[DeliveryBacklogStatus.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/application/DeliveryBacklogStatus.java)、[DeliveryBacklogRelease.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/domain/DeliveryBacklogRelease.java)、[JdbcDeliveryBacklogReleaseStore.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/adapter/persistence/JdbcDeliveryBacklogReleaseStore.java)、[V9__delivery_backlog_hold_and_release.sql](../open-kindle-rss-backend/src/main/resources/db/migration/V9__delivery_backlog_hold_and_release.sql)、[DeliveryBacklogIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/operations/DeliveryBacklogIntegrationTest.java)、[UserPrivacyDeletionService.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/operations/application/UserPrivacyDeletionService.java)、[PrivacyDeletionPreview.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/operations/application/PrivacyDeletionPreview.java)、[PrivacyDeletionReport.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/operations/application/PrivacyDeletionReport.java)、[JdbcDeliveryPrivacyDeletionStore.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/delivery/adapter/persistence/JdbcDeliveryPrivacyDeletionStore.java)、[JdbcPrivacyDeletionAuditStore.java](../open-kindle-rss-backend/src/main/java/com/openkindlerss/operations/adapter/persistence/JdbcPrivacyDeletionAuditStore.java)、[V10__privacy_deletion_audit.sql](../open-kindle-rss-backend/src/main/resources/db/migration/V10__privacy_deletion_audit.sql)、[PrivacyDeletionIntegrationTest.java](../open-kindle-rss-backend/src/test/java/com/openkindlerss/operations/PrivacyDeletionIntegrationTest.java) | V-06/V-07/V-08/V-10 仍为 TBD；真实进程重启/Quartz misfire 故障注入、真实备份恢复演练、多实例集群、容器、Kindle 19 篇批次/`v6` 设备确认与前端真实浏览器/后端联调未验证（真实外部 SMTP 已单次/多次用于阶段 5/6 测试书与 19 篇批次，见阶段 5/6；阶段 7 自动发送仍仅 mock）；真实长时间关机跨多日积压未验证；真实大规模数据清理/磁盘压力、真实临时文件并发写入竞争、真实备份副本过期与独立日志审查未验证；7.9 脱敏诊断摘要的真实数据库不可用/Actuator 故障注入、ZIP 诊断包下载、错误码样例、配置存在性布尔导出与运维前端真实后端/浏览器联调未执行（组件测试已覆盖页面操作） |
| 8 NAS 发布 | 未开始 | TBD | 目标机型/资源未确认 |

## 待办任务

| 日期 | 任务 | 范围与约束 | 状态 |
|---|---|---|---|
| 待排期 | 多封面替换（后续需求，尚未开始） | 用户提出后期希望替换/使用多个封面；范围待需求确认（封面来源与上传方式、多张封面轮换/选择规则、尺寸与格式校验、存储与安全限制、旧批次是否重建等均 TBD）；当前不修改代码、配置、数据库或 API | 待需求确认 |
| 2027-01-01 | 前端单页 SPA：设计系统改造、认证页与核心业务/运维页面接入 | 按用户确认的「纸张与墨绿」样式在 `open-kindle-rss-frontend` 实现单 SPA（不另建管理应用、无独立管理员角色）：统一设计令牌/响应式应用壳/登录与验证页样式，接入文章库、订阅管理（含发现 Feed）、投递与批次（含计划保存脱敏提示、显式重发二次确认与受保护下载）、过滤规则（CRUD/预览/启停）与系统设置（状态/诊断/安全门控/积压/清理 dry-run 与确认 apply/隐私删除预检与确认/恢复扫描）；保留 magic link、token 清理、受保护路由、CSRF 头、401 跳转、`Retry-After` 与会话过期事件；不新增后端 API/迁移/配置，不接入未实现能力（批量订阅 UI、ZIP 诊断包、自动重试 UI、未读/含图片筛选等），不展示或伪造密钥/路径/完整 Kindle 邮箱；新增页面组件测试 mock `fetch`（7 文件 20 项通过，含 5 页 11 项与既有认证/API 客户端 9 项），`npm run lint` 0 错误 0 警告、`npm run build` 成功（chunk 体积警告）、`npm run format:check` 通过；真实浏览器 E2E、容器与真实后端联调未执行；`docs/design-preview.html` 未跟踪预览文件是否保留待用户确认 | 已完成（代码/组件测试/构建；2027-01-01；真实浏览器与后端联调未执行；证据见变更记录）；待用户检查并提交 |
| 2027-01-01 | 正文图片受限抓取、批次图片快照与 EPUB 模板 `v7`（后端） | 针对 Kindle 收到 RSS 但无图片：迁移 `V12` 新增 `article_image`/`delivery_batch_item_image`；正文抓取按 `content.fetch.*` 受限下载 JPEG/PNG（SSRF/重定向/超时/响应体/数量/单张与单篇字节/像素限制）、内存重编码去元数据并按 SHA-256 命名，失败跳过不阻断 `READY`；批次创建/重发复制不可变图片快照，清理/重试/隐私删除按所有者清理；模板升为 `v7`，只读快照按哈希去重写入 `EPUB/images/<hash>.<jpg\|png>` 并登记 manifest，URL 精确映射/缺失占位，校验器拒绝远程/越界/未登记/哈希 MIME 冲突；同步 `.env.example` 与 docs/02/05/06/07/08/12/14/16/17、README、DEVELOPMENT；全量 337 项测试通过（2027-01-01T11:36:18+08:00），EPUBCheck `5.4.0` 通过；2027-01-01 真实 `v7` 含图片批次已生成并发送（批次 `959d25f0-de41-43e0-9d98-1c7013da3266`，19 篇/48 张快照/45 个去重图片文件，EPUBCheck 0 fatal/error/warning，SMTP `SENT`/`ACCEPTED`），用户已在目标 Kindle 实机确认图片正常加载、清晰度可以、排版正常；真实恶意图片/解码炸弹压力测试未执行 | 已完成（代码/自动化/真实批次发送/实机确认；2027-01-01；证据见变更记录） |
| 2026-12-31 | 真实 RSS 全链路、响应字符集与 EPUB 模板 `v6` 修复 | 真实 `https://www.tmtpost.com/rss.xml` 完成发现/订阅/刷新/19 篇正文/19 条批次/EPUB/真实 SMTP 发送（SMTP `ACCEPTED`，设备接收待确认）；`SafeFeedFetcher` 保留并规范化响应 `Content-Type` 的 `charset`，修复 Rome 中文乱码；`EpubHtmlRenderer` 将 `ul`/`ol` 非法直接子元素归并入 `li`，`TEMPLATE_VERSION` 升为 `v6`，修复真实 `v5` EPUB 的 2 个 EPUBCheck `RSC-005`；补回归测试并同步文档，无迁移/API/配置/OpenAPI 变化；全量 327 项测试通过；`v6` 尚未重新生成/发送真实批次，19 篇批次与 `v6` Kindle 设备确认待用户复核 | 已完成（代码/自动化/真实链路；2026-12-31；证据见变更记录）；待用户检查并提交 |
| 2026-12-31 | 实机 EPUB 可读性与封面可见性修复（非原版事实，本项目候选） | 首封反馈固定版式 PDF 且字号偏小，`v3` 改为 `zh-CN` 与 `1.25em` 后用户收到 Amazon E016（格式与流式布局不兼容、按原版式推送）；按官方 E016 排障说明将唯一 SVG（封面）替换为 `EpubCoverImage` 生成的内置确定性 PNG（模板 `v4`），用户确认已恢复可正常阅读但 Kindle 未显示封面；模板 `v5` 将封面提升为 1200x1600，并在 OPF 增加 EPUB 2 兼容 `<meta name="cover" content="cover-image"/>`、nav 增加隐藏 `landmarks`（`cover`/`toc`），保留语言 `zh-CN` 与正文 `1.25em`；更新生成器/集成测试与 `docs/02`/`04`/`06`/`08`/`12`/`14`/`16`；无迁移/API/配置/OpenAPI/邮件主题变化；全量 324 项测试通过，`v5` 测试书经真实 SMTP 成功发送，用户反馈“好像是封面”（已可见封面）；真实 Kindle 长期排版兼容性仍待后续验证 | 已完成（代码、自动化与 v5 封面初步实机反馈；2026-12-31；证据见变更记录）；待用户检查并提交 |
| 2026-12-31 | 阶段 7.9 脱敏运维诊断摘要（后端） | 新增受会话保护、只读的 `GET /api/v1/operations/diagnostics`：应用名称/构建版本（`build-info` 优先、JAR manifest 回退、否则 `unknown`）/Java 版本、JDBC metadata 数据库可达性与产品名称/版本、Flyway 版本化迁移当前版本/已应用数/待应用数/是否最新、liveness/readiness 探针状态码（不读取含邮件健康检查的聚合健康）及既有 `OperationsStatus` 摘要；各观测点独立隔离异常并安全降级，日志仅记异常类名；响应不含邮箱、正文、token、凭据、完整 URL 查询参数、连接串/主机/用户名/密码、路径或异常消息；不触发抓取/邮件/清理或状态写入；无新迁移/配置/错误码，`pom.xml` 增加 `build-info`，OpenAPI 快照同步为 8 标签/38 路径/45 操作/84 schema，并同步文档与执行全量验证。当前不生成/下载 ZIP 诊断包，不含错误码样例与配置存在性布尔导出；真实数据库不可用/Actuator 故障注入、独立日志审查、容器与前端未执行 | 已完成（2026-12-31；证据见变更记录） |
| 2026-12-31 | 阶段 7.8 最近备份时间/过期可见性（后端） | 新增 `operations.backup.status-file`（默认 `data/runtime/last-backup-at`，Compose `app_data` 卷内路径）与 `operations.backup.max-age`（默认 `7d`，范围 `1h`–`365d`）；应用不执行备份，仅只读解析外部备份流程原子写入的单行 UTC ISO-8601 时间戳状态文件（非符号链接普通文件、≤64 字节、不晚于当前时刻）；缺失/不可读/目录/符号链接/非法/多行/超长/未来时间返回不可用且过期，不伪造时间、不创建或修改文件、不返回路径；`GET /api/v1/operations/status` 增加脱敏 `backup` 摘要；无新迁移/路径/错误码，同步配置示例、OpenAPI 快照与文档；真实外部备份脚本/恢复演练/容器卷/前端未执行 | 已完成（2026-12-31；证据见变更记录） |
| 2026-12-29 | 阶段 7.7 受控遗留临时文件清理（后端） | 新增 `operations.cleanup.retention.temp-files`（默认 1d，范围 1h–3650d）；按代码实现修正范围为受控 artifact 根下 UUID 批次目录 `.tmp-*.epub` 与实例标记同目录 `instance-token-*.tmp`（无抓取临时目录）；仅清理受控非符号链接目录内匹配命名且 mtime 早于截止时间的普通文件，不递归、不跟随符号链接、不删除目录/非匹配文件；候选 ID 为确定性不透明 UUID，响应/审计/日志不输出路径或文件名；dry-run 只读，apply 删除前重校验、缺失幂等成功、单项异常计入 `failures`；迁移 `V11` 为 `cleanup_run` 增加两计数列并重建 CHECK（22 列）；同步 OpenAPI/文档并执行全量验证。真实 NAS 磁盘压力/并发写入竞争/容器/独立日志审查未执行 | 已完成（2026-12-29；证据见变更记录） |
| 2026-12-29 | 阶段 7.7 受控遗留临时文件清理（后端） | 新增 `operations.cleanup.retention.temp-files`（默认 1d，范围 1h–3650d），按代码实现修正范围为受控 artifact 根下 UUID 批次目录 `.tmp-*.epub` 与实例标记目录 `instance-token-*.tmp`；仅扫描/重校验删除受控非符号链接目录中匹配命名且 mtime 早于 cutoff 的普通文件，不递归、不跟随符号链接、不删除目录/非匹配文件；候选 ID 为确定性不透明 UUID，响应/审计/日志不输出路径/文件名；dry-run 只读，apply 逐项隔离异常、缺失幂等成功；`V11` 为 `cleanup_run` 增加两计数列并重建 CHECK（22 列、中文注释）；同步 OpenAPI/文档并执行全量验证。真实容器/磁盘压力/并发写入/独立日志审查未执行 | 已完成（2026-12-29；证据见变更记录） |
| 2026-12-29 | 阶段 7.6 用户隐私删除（后端） | 当前登录用户可查看只读删除预检（仅计数，不含邮箱/正文/路径）并显式确认删除本人数据；清理登录令牌、会话、订阅与分组、收藏、过滤规则、投递计划/批次/条目快照/尝试/调度记录/积压释放审计，受控删除本人 EPUB artifact；对 `app_user` 匿名停用并改为不可逆墓碑邮箱，保留实例级审计外键；存在 `BUILDING`/`SENDING` 批次或 artifact 删除失败时拒绝且不改数据；新增 `privacy_deletion_audit`（迁移 `V10`，仅计数/时间/用户 UUID，NO ACTION 外键、中文注释）；共享 FeedSource/FeedEntry/正文与他人数据保持不变；不修改前端；同步文档/OpenAPI 快照并执行全量验证。真实容器/浏览器/独立日志审查未执行 | 已完成（2026-12-29；证据见变更记录） |
| 2026-12-29 | 阶段 7.5 跨窗口积压限速与人工释放（后端） | 在 `delivery.automation.*` 增加每计划最多自动追赶窗口阈值；超过阈值时暂停该计划自动窗口推进（保留原窗口游标、不创建批次、不跳过），持久化挂起状态并排除于自动扫描；提供受认证/CSRF 保护的积压状态读取与显式确认释放 API（`confirmBacklogReviewed=true`），按释放水位继续逐窗口补处理并写审计；不绕过安全门控、不自动重发 `UNCERTAIN`、不改写窗口、不修改前端；同步迁移/文档/OpenAPI 快照并执行全量验证。真实长时间停机/NAS 实测与容器/故障注入未执行 | 已完成（2026-12-29；证据见变更记录） |
| 2026-12-28 | 阶段 7.4 运维状态与指标摘要（后端） | 新增受会话保护的只读 `GET /api/v1/operations/status`：Quartz 运行/作业与触发器计数/最早下次触发、自动任务开关、Feed 源状态/轮询状态/失败来源/过期轮询租约、正文各状态/过期抓取租约、安全门控与当前用户批次计数、SMTP 主机/非占位发件地址布尔值、artifact/临时卷可用与总字节及最近清理审计摘要；仅计数/枚举/时间/布尔，不含邮箱、正文、令牌、凭据、Feed URL 或路径；调度器与容量探测异常降级；无新配置/迁移；OpenAPI 同步为 8 标签/33 路径/40 操作/73 schema；同步 docs/02/03/05/06/10/11/12/13/14/15/16/17、OpenAPI 快照、`README.md`、`DEVELOPMENT.md`。真实磁盘不足/Quartz standby/卷变化故障注入、运维前端、最近备份时间/过期可见性与旧临时文件/隐私删除未执行 | 已完成（2026-12-28；证据见变更记录） |
| 2026-12-28 | 阶段 7.3 数据与 EPUB artifact 清理 dry-run / 保留策略 | 新增 `operations.cleanup.*` 六类独立保留期与默认关闭周期 dry-run Quartz 作业；迁移 `V8` 增加 `delivery_batch.artifact_purged_at` 与 `cleanup_run` 审计表（CHECK/NO ACTION 外键/索引/中文注释）；受认证/CSRF 保护的 `POST /api/v1/operations/cleanup/dry-run`（列出六类候选总数/候选 UUID/截断标志、不改数据、写 DRY_RUN 审计）与 `POST /api/v1/operations/cleanup/apply`（必须 `confirmApply=true` 否则 409 `CLEANUP_CONFIRMATION_REQUIRED`）；按登录令牌→会话→已完成轮询→正文载荷→Feed 条目→终态 artifact 顺序有界清理并隔离异常；正文跳过收藏与 `PLANNED`/`BUILDING`/`READY`/`SENDING`/`UNCERTAIN` 批次引用，条目跳过收藏/任何 `delivery_batch_item` 引用/非终态正文并在同事务先删正文，终态 artifact 在受控目录幂等安全删除文件成功后才清空位置并写 `artifact_purged_at`；响应/审计/日志不含邮箱、token、正文或 artifact 路径；同步 docs/02/03/05/06/10/11/12/13/14/15/16/17、OpenAPI 快照、`.env.example`、`compose.yaml`、`README.md`、`DEVELOPMENT.md`。真实容器/大表规模/磁盘压力、旧临时文件清理、独立日志审查未执行；积压节流/人工释放与运维面板留待后续薄片 | 已完成（2026-12-28；证据见变更记录） |
| 2026-12-28 | 阶段 7.2 恢复作业与备份恢复安全门控 | 迁移 `V7` 创建实例令牌、默认暂停门控与审计事件表；启动时比对本地卷标记文件检测疑似备份恢复并自动暂停/轮换令牌；默认启用 `RecoveryJob` 与启动恢复扫描（报告过期轮询/正文/构建租约，有界将过期/缺失 `SENDING` 保守核对为 `UNCERTAIN`，不自动重发）；持久门控暂停阻断自动计划/构建/发送；新增受认证/CSRF 保护的 `/api/v1/operations/delivery-safety`（GET/pause/resume）与 `/api/v1/operations/recovery/run`；同步 docs/03/05/06/10/11/12/13/14/15/16/17、OpenAPI 快照、`.env.example`、`compose.yaml`、`README.md`、`DEVELOPMENT.md`。真实备份/恢复演练、真实进程重启/misfire、多实例、容器与真实 SMTP/Kindle 未执行；积压节流、清理保留策略与运维面板留待后续薄片 | 已完成（2026-12-28；证据见变更记录） |
| 2026-12-27 | 阶段 7.1 自动投递计划调度薄片 | 新增默认关闭/可暂停的 `delivery.automation.*` 配置与范围校验；迁移 `V6` 增加 `delivery_plan` 下一窗口游标/部分索引与 `delivery_schedule_run` 处理记录；Quartz `DeliveryPlanJob` 仅在显式启用时注册，按持久游标保留原窗口逐窗口补处理（空窗口记录 `WINDOW_EMPTY`、每计划每轮一个窗口），有界构建并仅在显式开启自动发送时发送 `SCHEDULED/READY` 且计划启用的批次；`UNCERTAIN`/终态不自动重发、暂停计划不发送；同步 docs/03/04/05/09/10/12/14/15/16/17、`.env.example`、`README.md`、`DEVELOPMENT.md`。真实进程重启/misfire、多实例、容器与真实 SMTP/Kindle 未执行；恢复/清理/运维面板留待后续薄片 | 已完成（2026-12-27；证据见变更记录） |
| 2026-12-27 | 引入 Swagger/OpenAPI 接口文档 | 后端接入 OpenAPI 3 描述与 Swagger UI；默认关闭，按用户要求显式启用后文档/UI 只读入口允许匿名查看（默认位于 `/api/v1/openapi`、`/api/v1/openapi.yaml`、`/api/v1/openapi/swagger-config`、`/api/v1/swagger-ui.html`、`/api/v1/swagger-ui/**`），业务 API 仍由 `AuthInterceptor`/CSRF 保护；关闭默认静态资源映射并校验 `openapi.*` 路径及 `springdoc.*` 一致性；生成/比对版本化契约快照 `docs/openapi/open-kindle-rss-v1.json`；同步 docs/06、docs/12、docs/14、docs/17 与配置示例，补充配置/安全/集成测试。真实浏览器 Swagger UI、容器/反向代理验证未执行 | 已完成（2026-12-27；证据见变更记录） |

## 待验证项

维护 docs/02-functional-rules.md 中 V-01 至 V-10 的状态。每条记录：验证人、日期、目标版本/环境、步骤、结果、证据位置、对应需求/API/数据模型变更。如无法验证，保持 TBD 并写采用的临时行为及原因。

当前 V-01 至 V-10 均保持 TBD，本任务未改变任何原版行为假设。

## 决策记录

| 日期 | 决策 | ADR | 影响 |
|---|---|---|---|
| 本设计包 | 模块化单体作为部署形态 | decisions/ADR-0001-modular-monolith.md | 单体模块边界 |
| 本设计包 | 处理管线采用持久化状态与幂等步骤 | decisions/ADR-0002-processing-pipeline.md | RSS/正文/调度 |
| 本设计包 | 邮件投递结果保留不确定状态 | decisions/ADR-0003-kindle-delivery.md | 批次/邮件重试 |
| 2026-12-16 | 工程与构建基线 | decisions/ADR-0004-engineering-baseline.md | 构建工具、迁移、前端、HTTP client、EPUB |
| 2026-12-17 | 构建/运行基线同步为 Java 25；无 Docker 的本地测试采用固定版本嵌入式 PostgreSQL 17 | decisions/ADR-0004-engineering-baseline.md（已更新） | POM、`.java-version`、CI、开发文档与测试栈 |
| 2026-12-17 | 后端接入 Lombok：Java 25 显式注解处理、optional 编译期依赖、重打包排除 | decisions/ADR-0004-engineering-baseline.md（已更新） | POM、identity 实体样板代码 |
| 2026-12-17 | 统一 API 错误包络、服务端生成 `X-Request-Id`、内部异常脱敏 | docs/06-api.md（无新增 ADR） | `common.web`、HTTP 错误处理 |
| 2026-12-17 | 允许列表邮箱首次请求 magic link 时创建 ACTIVE 用户；token 只存 SHA-256 哈希；默认 15 分钟 TTL；SMTP 密码支持 `_FILE` | docs/02-functional-rules.md、docs/12-configuration-security.md（无新增 ADR） | `identity`、`mail` 模块、`.env.example`、secret 白名单 |
| 2026-12-17 | 基线 schema 通过 `V2__baseline_comments.sql` 添加中文表/列 `COMMENT`；identity JPA 实体类与字段添加中文 JavaDoc；不修改已提交的 V1 迁移 | docs/05-database.md（无新增 ADR） | `V2` 迁移、`DatabaseMigrationIntegrationTest`、identity 实体 |
| 2026-12-17 | magic link 校验原子消费 token；会话默认 30 天 TTL；Cookie 名 `okr_session`，HttpOnly/SameSite=Lax，HTTPS 公开地址自动加 Secure；只存会话令牌 SHA-256 | docs/06-api.md、docs/12-configuration-security.md（无新增 ADR） | `identity` 应用/持久化/Web、`AppProperties`、`.env.example` |
| 2026-12-17 | 会话校验统一返回 401 `UNAUTHENTICATED`；`/auth/me` 返回用户与会话过期时间并更新 `last_seen_at`；`/auth/logout` 仅撤销当前会话、幂等返回 204 并清除 Cookie | docs/06-api.md、docs/12-configuration-security.md（无新增 ADR） | `identity` 应用/持久化/Web、`UserSessionRepository` |
| 2026-12-18 | magic link 请求在允许列表判断前按 IP/邮箱/全局固定窗口限流；默认 15 分钟 10/3/100 次；429 `RATE_LIMITED` + `Retry-After`；计数为进程内、键只存哈希 | docs/02-functional-rules.md、docs/06-api.md、docs/12-configuration-security.md（无新增 ADR） | `identity` 应用、`RateLimitProperties`、`application.yml`、`.env.example` |
| 2026-12-18 | `/api/v1/**` 默认认证保护，公开端点显式白名单（magic-link/verify/logout）；CSRF 采用由会话令牌 HMAC-SHA256 派生的同步器令牌，只在 `/auth/verify` 与 `/auth/me` JSON 中返回并由 `X-CSRF-Token` 提交，不引入 `okr_csrf` Cookie 或数据库迁移 | docs/03-architecture.md、docs/06-api.md、docs/12-configuration-security.md（无新增 ADR） | `identity.adapter.web` 拦截器/参数解析/Web 配置、`SecurityHeadersFilter`、`AuthController` 响应结构、前端 API 客户端与 `AuthProvider` |
| 2026-12-18 | 允许列表即管理员维护的登录边界；首版无管理员账户/角色、无匿名注册；允许邮箱首次登录自动创建 `ACTIVE` 用户；移除邮箱不立即撤销现有会话，立即撤销需将用户状态置 `DISABLED` | docs/02-functional-rules.md、docs/11-deployment-nas.md、docs/12-configuration-security.md（无新增 ADR） | 运维文档、`.env.example`、前端登录页提示 |
| 2026-12-18 | Compose 基线采用 `web`（非 root nginx 同源托管 + 代理 `/api` 与两个健康端点，绑定 loopback:8080）+ `app`（非 root 后端，仅内部网络）+ `db`（PostgreSQL 17，仅内部网络）；数据卷 `postgres_data`/`app_data`，secret 文件挂载；未在本机 Docker 验证 | docs/11-deployment-nas.md（无新增 ADR） | `compose.yaml`、前后端 Dockerfile、`nginx.conf`、`.dockerignore`、`docs/14`、`docs/16` |
| 2026-12-18 | 阶段 2 后端采用手动发现 upsert 共享 `FeedSource`（不自动订阅）、目录 cursor 分页与参数化 `ILIKE` 搜索、订阅幂等创建（201/200）、`PATCH` 启停/显示名、`DELETE` 仅删个人订阅、批量逐项事务部分成功、状态查询 SQL 统计条目数；`group_id` 暂不开放；未新增数据库迁移 | docs/02-functional-rules.md、docs/06-api.md、docs/07-rss-fetch-content.md（无新增 ADR） | `catalog`、`subscription` 模块、`FeedFetchProperties`、`CatalogProperties`、`application.yml`、`.env.example`、`docs/03`、`docs/05`、`docs/12`、`docs/14`、`docs/16`、`README.md`、`DEVELOPMENT.md` |
| 2026-12-18 | 手动 Feed 发现抓取使用 Apache HttpClient 5 + 连接时 `ValidatingDnsResolver` 二次 IP 校验、禁用自动重定向/重试/Cookie、逐跳重新校验并禁止 HTTPS→HTTP 降级；限制 URL 长度/响应体大小/重定向次数/超时；默认值作为候选配置 | docs/07-rss-fetch-content.md、docs/12-configuration-security.md（无新增 ADR） | `catalog.adapter.fetch`、`FeedUrlPolicy`、`PublicAddressPolicy`、`application.yml`、`.env.example` |
| 2026-12-18 | 阶段 3 采用 Quartz JDBC JobStore（Flyway `V3` 独立 `quartz` schema）；轮询使用条件更新租约、`poll_run` 占位/回写、`v1:` 去重键与 `(feed_source_id, dedupe_key)` 幂等入库；可重试错误指数退避加抖动、永久错误标记 `INVALID`；手动刷新同步受限执行并返回结果摘要；`polling.*` 默认值为候选配置 | docs/04-domain-and-states.md、docs/05-database.md、docs/06-api.md、docs/07-rss-fetch-content.md、docs/10-scheduling-recovery.md、docs/12-configuration-security.md（无新增 ADR） | `ingestion` 模块、`catalog` 轮询端口与条件请求、`PollingProperties`、`V3__quartz_schema.sql`、`application.yml`、`.env.example`、`SubscriptionController` |
| 2026-12-19 | 阶段 4.1 正文抓取委托既有 `FeedFetcher`/`SafeFeedFetcher` 复用 SSRF/重定向/超时/大小限制；仅接受 `text/html`/`application/xhtml+xml`；引入 Readability4J `1.0.8` + Jsoup allowlist 净化与 DOM/字符上限；`article_content` 使用独立租约持有者 ID、`FOR UPDATE SKIP LOCKED` 领取、条件更新回写与指数退避，最大尝试次数后 `UNAVAILABLE`；新增 Quartz `article-fetch-job`、`GET /api/v1/entries/{id}` 与 `POST /api/v1/entries/{id}/content/retry`；正文重试异步入队而非同步抓取；未新增数据库迁移 | docs/02-functional-rules.md、docs/04-domain-and-states.md、docs/05-database.md、docs/06-api.md、docs/07-rss-fetch-content.md、docs/10-scheduling-recovery.md、docs/12-configuration-security.md（无新增 ADR） | `content`、`library` 模块、`ContentFetchProperties`、`pom.xml`（Readability4J）、`application.yml`、`.env.example`、`docs/14`、`docs/16`、`README.md`、`DEVELOPMENT.md` |
| 2026-12-21 | 阶段 4.2 条目列表仅按当前用户订阅关系可见（当前含禁用订阅，待产品确认），按 `(COALESCE(published_at, first_seen_at), id)` 倒序 opaque 游标分页；搜索采用参数化 `ILIKE` 匹配标题/作者/摘要/`READY` 正文纯文本并转义通配符（未建 `tsvector`/GIN）；收藏以 `app.favorite` 复合主键 `ON CONFLICT DO NOTHING` 幂等写入，收藏/取消收藏前按订阅或已有收藏校验可见性，未知/不可见统一 404 `ENTRY_NOT_FOUND`；`GET /api/v1/favorites` 按收藏时间倒序游标分页；新增 `library.*` 候选配置；未新增数据库迁移 | docs/02-functional-rules.md、docs/04-domain-and-states.md、docs/05-database.md、docs/06-api.md、docs/07-rss-fetch-content.md、docs/12-configuration-security.md（无新增 ADR） | `library` 模块、`LibraryProperties`、`application.yml`、`.env.example`、`docs/14`、`docs/16`、`README.md`、`DEVELOPMENT.md` |
| 2026-12-21 | 阶段 4.3 过滤规则首版仅支持 `TITLE/AUTHOR/SUMMARY/BODY` 与 `CONTAINS/NOT_CONTAINS/EQUALS`（`Locale.ROOT` 大小写不敏感，空字段按空字符串，`BODY` 仅用 `READY` 纯文本），`REGEX` 明确拒绝为 400 `UNSUPPORTED_FILTER_OPERATOR`；`subscriptionId` 可空为用户级全局规则，非空必须属于当前用户（含禁用订阅）；创建时 position 追加末尾、列表/评估按 `position ASC, created_at ASC, id ASC`、PATCH 支持显式 `null` 清除作用域；启用规则独立匹配、任意命中即排除（OR 组合，无表达式分组）；`POST /api/v1/filter-rules/preview` 仅只读评估当前用户订阅可见的近期条目（仅接受可选 `limit`，不落库、不评估草稿规则）；新增 `library.filter-value-max` 默认 500；不新增数据库迁移、不使用数据库级联删除（外键保持默认 NO ACTION），删除订阅时在 `SubscriptionService.delete` 的 `@Transactional` 事务内先通过 `SubscriptionDeletionHandler` 业务层端口调用 `FilterRuleSubscriptionCleanup` 删除当前用户限定到该订阅的规则，再删除订阅记录，用户级规则保留 | docs/02-functional-rules.md、docs/04-domain-and-states.md、docs/05-database.md、docs/06-api.md、docs/07-rss-fetch-content.md、docs/12-configuration-security.md（无新增 ADR） | `subscription`、`library` 模块、`SubscriptionDeletionHandler`、`FilterRuleSubscriptionCleanup`、`LibraryProperties`、`application.yml`、`.env.example`、`docs/14`、`docs/16`、`README.md`、`DEVELOPMENT.md` |
| 2026-12-21 | 阶段 5.1 投递计划每用户唯一（`ON CONFLICT (user_id) DO UPDATE` 保留主键并递增 `plan_version`，写入服务端白名单 `schedule_config.windowPolicy=DAILY_V1` 与 `rule_version`），Kindle 邮箱/IANA 时区/整秒本地时间/白名单调度配置全部服务端校验，API 只返回脱敏邮箱；窗口策略集中于版本化 `DeliveryWindowPolicy.DAILY_V1`（本地日界半开窗口，DST 重叠取较早偏移、跳空顺延，`COALESCE(published_at, first_seen_at)` 归属）；只读 `POST /api/v1/delivery/preview` 仅扫描启用订阅来源、通过 `library.application` 端口与 `FilterRuleService.evaluate` 复用规则语义、优先 `READY` 净化 HTML 否则安全摘要、估算/截断汇总、不落库不发送邮件；新增 `delivery.max-items/max-candidates/max-epub-bytes` 候选配置；未新增数据库迁移 | docs/02-functional-rules.md、docs/03-architecture.md、docs/04-domain-and-states.md、docs/05-database.md、docs/06-api.md、docs/10-scheduling-recovery.md、docs/12-configuration-security.md（无新增 ADR） | `delivery` 模块、`library` 窗口查询端口与过滤评估记录 `FilterEvaluation`/`FilterCandidateEvaluation`、`DeliveryProperties`、`application.yml`、`.env.example`、`docs/14`、`docs/16`、`README.md`、`DEVELOPMENT.md` |
| 2026-12-21 | 阶段 5.2 批次创建时同事务写入 `PLANNED` 批次与不可变 `delivery_batch_item` 快照，迁移 `V4` 增加 `content_source`（`FULL_TEXT`/`SUMMARY`）并保持 V1–V3 原样；手动 `Idempotency-Key` UUID 映射 `trigger_request_id`（201/200 重放），自动批次按 `(user_id, window_start, window_end, plan_version)` 部分唯一键幂等，冲突返回既有批次不重算；候选与内容来源复用 5.1 预览同一选择器；构建租约以 `FOR UPDATE SKIP LOCKED` 领取 `PLANNED` 或过期 `BUILDING`，续租/完成/失败按状态与 `lease_owner` 条件更新；取消按用户隔离与可取消状态条件更新并清除租约，已取消幂等、`SENDING`/`SENT`/`UNCERTAIN` 409；列表按 `(created_at DESC, id DESC)` 游标分页（默认 20/最大 100）；新增 `delivery.batch-page-size-default/max` 与 `delivery.build-lease-duration`（2m，10s–1h）；不生成 EPUB/不伪造 `READY`/不发送邮件/不使用数据库级联删除 | docs/02-functional-rules.md、docs/03-architecture.md、docs/04-domain-and-states.md、docs/05-database.md、docs/06-api.md、docs/10-scheduling-recovery.md、docs/12-configuration-security.md（无新增 ADR） | `V4__delivery_batch_item_content_source.sql`、`delivery` domain/application/persistence/web、`DeliveryProperties`、`application.yaml`、`.env.example`、`docs/14`、`docs/16`、`README.md`、`DEVELOPMENT.md` |
| 2026-12-22 | 阶段 5.3 由 JDK `java.util.zip` + StAX 自行生成确定性 EPUB 3（`mimetype` 首项 STORED、`META-INF/container.xml`、EPUB 3.0 OPF、nav、CSS、纯净 PNG 封面（模板 `v4` 起替换 SVG 以规避 Kindle E016，模板 `v5` 起为 1200x1600 并补充 EPUB 2 兼容 cover 元数据与 nav landmarks）与按快照 `ordinal` 排版的章节；ZIP 时间与 `dcterms:modified` 稳定），EPUBCheck `5.4.0` 仅作 test/验收依赖；`FULL_TEXT` 重新按 allowlist 净化并仅允许安全 http/https 链接，`<img>` 转为占位文本，`SUMMARY` 输出安全纯文本并标注“摘要（正文未取得）”；单章超限按块拆分，ZIP 条目/总字节超限以稳定错误码失败；迁移 `V5` 为 `delivery_batch` 增加 `epub_size_bytes`/`epub_generator_version`/`epub_template_version`（CHECK 与中文注释）；`buildNext` 在租约内生成、续租、写入 `<batchId>/<随机尝试>.epub` 受控 artifact（原子写、路径/符号链接防护、读取校验大小与 SHA-256）并条件 `markReady`，失败/取消/租约丢失清理本次产物；`GET /api/v1/delivery/batches/{id}/download` 按当前用户授权（404/409/410 语义、`application/epub+zip`、`Cache-Control: private, no-store`、安全 `Content-Disposition`）且不泄露存储路径；新增 `delivery.artifact-directory`、`epub.max-chapter-chars`、`epub.max-zip-entries` 配置；不发送邮件、不使用数据库级联删除 | docs/02-functional-rules.md、docs/03-architecture.md、docs/04-domain-and-states.md、docs/05-database.md、docs/06-api.md、docs/08-epub.md、docs/10-scheduling-recovery.md、docs/12-configuration-security.md（无新增 ADR） | `V5__delivery_batch_epub_metadata.sql`、`epub` 模块、`delivery` 构建/下载/存储、`EpubProperties`、`DeliveryProperties`、`SecurityHeadersFilter`、`DeliveryController`、`pom.xml`、`application.yaml`、`.env.example`、`compose.yaml`、`.gitignore`、`docs/14`、`docs/16`、`README.md`、`DEVELOPMENT.md` |
| 2026-12-24 | 阶段 6 后端通过显式 `POST /api/v1/delivery/batches/{id}/send` 发送 `READY` 批次：行锁事务内登记 `delivery_attempt`（`CREATED→SENDING`、自增 `attempt_no`、`recipient_hash` 为规范化 Kindle 邮箱 UTF-8 的 SHA-256）与批次发送租约（复用 `lease_owner`/`lease_until`，新增 `delivery.send-lease-duration` 默认 2m、10s–1h，不新增迁移），事务外复核 artifact 大小/SHA-256 构造 UTF-8 纯文本邮件与 `application/epub+zip` 附件并调用 `mail.application.MailSender`；`MailMessage` 保持四参兼容并支持可选 `MailAttachment` 与 SMTP Message-ID，`SmtpMailSender` 用 `MimeMessageHelper` 发送、拒绝头字段 CR/LF/控制字符、校验安全附件文件名/MIME，异常仅保留稳定错误码（未配置/认证拒绝/明确拒绝/准备失败→`FAILED`/`REJECTED`，超时/断连/未知运行时→`UNCERTAIN`/`UNKNOWN`）；租约过期或缺失的 `SENDING` 核对为 `UNCERTAIN`/`UNKNOWN`（`SMTP_RESULT_UNKNOWN`）且不自动重发；`SENT`/`FAILED`/`UNCERTAIN` 必须 `confirmResend=true` 克隆全部不可变条目快照创建新 `MANUAL`/`PLANNED` 批次（新 `trigger_request_id`、`resent_from_batch_id` 指向原批次），同步构建并尝试发送、原批次状态不变；API/错误/日志/尝试记录不泄露完整邮箱、正文、附件字节、artifact 路径或 SMTP secret；无自动重试、无 Quartz 自动发送 | docs/02-functional-rules.md、docs/03-architecture.md、docs/04-domain-and-states.md、docs/05-database.md、docs/06-api.md、docs/09-kindle-delivery.md、docs/12-configuration-security.md、docs/14-testing.md、docs/16-acceptance.md（无新增 ADR） | `delivery` 发送服务/存储/控制器/领域、`mail` 附件/消息/SMTP 适配器、`DeliveryProperties`、`application.yaml`、`.env.example`、测试 `SmtpMailSenderTest`/`DeliverySendIntegrationTest`/`DeliverySmtpDeliveryIntegrationTest`/`DeliveryPropertiesTest`、`README.md`、`DEVELOPMENT.md` |
| 2026-12-27 | 跨阶段任务接入 springdoc `2.10.3` OpenAPI 3.1 与 Swagger UI：默认 `OPENAPI_ENABLED=false`；显式启用后按用户要求文档/UI 只读入口匿名可查看（默认 `/api/v1/openapi`、`/api/v1/swagger-ui.html` 及派生 YAML/配置/资源），业务 API 仍受 `/api/v1/**` 会话与 CSRF 保护；关闭默认静态资源映射，启动校验 `openapi.*` 安全路径与 `springdoc.*` 一致性；契约快照纳入版本控制并由集成测试比对；无迁移、无前端改动 | docs/06-api.md、docs/12-configuration-security.md、docs/14-testing.md（无新增 ADR） | `OpenApiProperties`、`OpenApiConfiguration`、`OpenApiSpringdocAlignmentConfiguration`、`IdentityWebConfiguration`、`AppConfiguration`、`application.yaml`、`pom.xml`、`.env.example`、`.gitignore`、`docs/openapi/open-kindle-rss-v1.json`、OpenAPI 测试、`README.md`、`DEVELOPMENT.md` |
| 2026-12-27 | 按用户要求“查看 Swagger 不需要登录”：仅在 `OPENAPI_ENABLED=true` 时由 `OpenApiProperties.getAnonymousViewPatterns()` 生成文档/UI 只读路径并从认证拦截排除；默认关闭仍保持安全基线，其他 `/api/v1/**` 业务端点与写操作 CSRF 规则不变 | docs/06-api.md、docs/12-configuration-security.md（无新增 ADR） | `OpenApiProperties`、`IdentityWebConfiguration`、`OpenApiIntegrationTest`、`OpenApiCustomPathIntegrationTest` |
| 2026-12-27 | 补全 Swagger/OpenAPI 控制器与模型注解：全部控制器增加 `@Tag`/`@Operation`（唯一 `operationId`、中文摘要/说明）/`@Parameter`，全部 API 模型及字段增加 `@Schema` 说明，重名请求模型拆分独立 schema 名并隐藏过滤规则 PATCH 内部字段；同步版本化契约快照为 26 paths/33 operations/57 schemas | docs/06-api.md、docs/14-testing.md（无新增 ADR） | `AuthController`、`CatalogController`、`EntryController`、`FavoriteController`、`FilterRuleController`、`SubscriptionController`、`DeliveryController`、`ApiError`/`ApiErrorResponse`、`EntrySummary`/`EntryDetailView`、`ArticleContentView`、`FilterRuleView`/`FilterPreview*`、`SubscriptionView`/`SubscriptionBulkService`、`PollOutcome`、`DeliveryPlanView`/`DeliveryPreview*`/`DeliveryBatch*`/`DeliveryAttemptView`、OpenAPI 测试与快照 |

| 2026-12-27 | 阶段 7.1 自动投递计划调度薄片：`delivery.automation.*` 默认关闭，自动发送须显式同时开启且要求调度启用；`delivery_plan` 持久化下一窗口游标（首次启用/重新启用/规则变化重算、其他编辑保留、禁用清空），`V6` 新建 `delivery_schedule_run` 记录 `BATCH_CREATED`/`BATCH_EXISTING`/`WINDOW_EMPTY`；Quartz `DeliveryPlanJob` 仅显式启用时注册，misfire `NEXT_WITH_REMAINING_COUNT`，按游标保留原窗口逐窗口补处理且每计划每轮最多一个窗口；有界构建并仅自动发送 `SCHEDULED/READY` 且计划仍启用的批次，`UNCERTAIN`/终态不重发；不新增公开 API/迁移级联删除 | docs/03-architecture.md、docs/04-domain-and-states.md、docs/05-database.md、docs/10-scheduling-recovery.md、docs/12-configuration-security.md（无新增 ADR） | `DeliveryAutomationProperties`、`DeliveryAutomationService`、`DeliveryScheduleConfiguration`、`DeliveryPlanJob`、`DeliveryScheduleRun`/`DeliveryScheduleOutcome`、`JdbcDeliveryScheduleRunStore`、`JdbcDeliveryPlanStore`、`JdbcDeliveryBatchStore`、`DeliveryBatchService`、`DeliveryCandidateSelector`、`V6__delivery_schedule_cursor_and_run.sql`、`application.yaml`、`.env.example`、docs/14/16/17、`README.md`、`DEVELOPMENT.md` |
| 2026-12-28 | 阶段 7.2 恢复作业与备份恢复安全门控：`V7` 新建 `runtime_instance_state`/`delivery_safety_state`/`delivery_safety_event`，门控默认暂停 `INITIAL_SAFE_DEFAULT`，人工恢复须 `confirmBacklogReviewed=true` 且实例无 `SENDING` 批次，暂停/恢复写审计与全局 `UNCERTAIN`/`SENDING` 快照；启动时以数据库随机实例令牌与本地卷标记文件比对检测疑似备份恢复（`BACKUP_RESTORE_SUSPECTED`），不匹配/缺失/损坏时暂停并轮换令牌/重写文件，日志不输出令牌；`RecoveryJob` 默认启用注册持久任务，`RecoveryStartupRunner` 启动时先核对标记再执行一次恢复扫描且异常隔离，恢复扫描仅报告过期 `POLLING`/`FETCHING`/`BUILDING` 租约、有界将过期/缺失租约 `SENDING` 核对为 `UNCERTAIN`/`UNKNOWN`（`SMTP_RESULT_UNKNOWN`）并清租约，不调用 `MailSender`、不自动重发；门控暂停只阻断自动计划扫描/构建/发送，手动端点不受影响；公开运维 API 放 `operations` 模块并通过 `delivery.application` DTO 协作，保持模块边界 | docs/03-architecture.md、docs/05-database.md、docs/06-api.md、docs/10-scheduling-recovery.md、docs/11-deployment-nas.md、docs/12-configuration-security.md、docs/13-observability-backup.md、docs/14-testing.md、docs/16-acceptance.md（无新增 ADR） | `DeliverySafetyProperties`、`OperationsRecoveryProperties`、`DeliverySafetyService`/`DeliverySafetyStore`/`JdbcDeliverySafetyStore`、`DeliverySafetyStatus`/`DeliveryBatchCounts`/`StaleSendingBatch`、`DeliverySafetyState`/`DeliverySafetyEvent`/`DeliverySafetyPauseReason`/`DeliverySafetyEventType`、`DeliveryAutomationService`、`DeliveryBatchStore`/`JdbcDeliveryBatchStore`、`FeedSourcePollStore`/`ArticleContentStore` 计数查询、`operations` 模块（`RecoveryService`/`RecoveryReport`、`RecoveryJob`、`RecoveryScheduleConfiguration`、`RecoveryStartupRunner`、`OperationsController`）、`V7__delivery_safety_gate_and_runtime_instance.sql`、`AppConfiguration`/`application.yaml`/`.env.example`/`compose.yaml`、OpenAPI 测试与快照、docs/14/16/17、`README.md`、`DEVELOPMENT.md` |
| 2026-12-31 | 阶段 7.9 脱敏运维诊断摘要：新增受会话保护、只读的 `GET /api/v1/operations/diagnostics`（本项目候选端点，无新迁移/配置/错误码）；应用名称/构建版本（`build-info` 优先、JAR manifest 回退、否则 `unknown`）/Java 运行时版本、JDBC metadata 数据库可达性与产品名称/版本、Flyway 仅版本化迁移的当前版本/已应用数/待应用数/是否最新、liveness/readiness 探针状态码与既有 `OperationsStatus` 摘要；不读取聚合健康/不连接外部 SMTP，不返回邮箱、正文、token、凭据、完整 URL 查询参数、连接串/主机/用户名/密码、路径或异常消息；各观测点独立隔离异常并安全降级，日志仅记异常类名；当前仅摘要 API，ZIP 诊断包、错误码样例与配置存在性布尔导出未实现；原版诊断包格式/导出范围仍为 TBD |
| 2026-12-31 | 阶段 7.8 最近备份时间/过期可见性：新增 `operations.backup.*`（默认状态文件 `data/runtime/last-backup-at`、`max-age=7d` 范围 `1h`–`365d`，均为本项目候选配置）；应用不执行备份，仅只读解析外部备份流程原子写入的单行 UTC ISO-8601 时间戳；仅接受受控路径中的普通非符号链接文件、UTF-8 1–64 字节且不晚于当前时刻，缺失/不可读/目录/符号链接/非法/多行/超长/未来时间降级为 `available=false` 且 `overdue=true`，不伪造时间、不创建或修改文件、不返回路径，异常日志只记异常类名；`GET /api/v1/operations/status` 新增 `backup` 字段（`available`/`lastBackupAt`/`ageSeconds`/`maxAgeSeconds`/`overdue`），无新迁移/路径/错误码；原版备份状态来源与阈值仍为 TBD，该字段不代表备份可用或恢复演练通过 |
| 2026-12-29 | 阶段 7.7 受控遗留临时文件清理：按代码证据修正原文档“抓取临时目录”范围为内存抓取后仅有的两类受控应用临时文件（artifact `<batchUuid>/.tmp-*.epub` 与实例标记目录 `instance-token-*.tmp`）；新增本项目候选保留期 `operations.cleanup.retention.temp-files` 默认 1d（1h–3650d）；`TempFileCleanupStore`/`FilesystemTempFileCleanupStore` 仅扫描/重校验删除受控非符号链接目录中的匹配普通文件且 mtime 早于 cutoff，不递归、不跟随符号链接、不删除目录/非匹配文件，候选 ID 由受控相对位置确定性派生为不透明 UUID 且不输出路径/文件名；dry-run 只读，apply 逐项隔离异常、缺失幂等成功；`V11` 为 `cleanup_run` 增加 `temp_file_candidates`/`temp_file_affected` 并重建三个 CHECK（22 列、中文注释）；响应/审计/日志不泄露路径、文件名、邮箱、令牌或正文 | docs/02-functional-rules.md、docs/03-architecture.md、docs/05-database.md、docs/06-api.md、docs/10-scheduling-recovery.md、docs/11-deployment-nas.md、docs/12-configuration-security.md、docs/13-observability-backup.md、docs/14-testing.md（无新增 ADR） | `OperationsCleanupProperties`、`CleanupRunReport`、`OperationsCleanupService`、`JdbcCleanupAuditStore`、`TempFileCleanupStore`/`TempFileCleanupCandidate`/`FilesystemTempFileCleanupStore`、`V11__cleanup_temp_file_audit.sql`、`OperationsController` Swagger 描述、`application.yaml`/`.env.example`/`compose.yaml`、`FilesystemTempFileCleanupStoreTest`、`OperationsCleanupPropertiesTest`、`CleanupIntegrationTest`、`DatabaseMigrationIntegrationTest`、`OpenApiIntegrationTest` 与快照 |
| 2026-12-29 | 阶段 7.5 跨窗口积压限速与人工释放：`delivery.automation.max-backlog-windows` 默认 3（1–365，本项目候选）；到期未处理窗口数超过阈值且未被释放水位覆盖时挂起计划并保留原窗口（不建批次/不写 `delivery_schedule_run`/不跳过/不占后续扫描），`V9` 持久化 `backlog_hold_since`/`backlog_released_through`（CHECK 要求启用且游标存在）并新建 `delivery_backlog_release` 审计表（计划版本/释放水位/到期窗口数/操作者/时间，NO ACTION 外键）；释放 API 必须显式 `confirmBacklogReviewed=true`，未确认 409，未配置计划 404，未挂起幂等不写审计；释放只解除计划积压挂起、不解除实例级安全门控/不发送或重发批次，释放后仍按原窗口逐窗口补处理；仅改邮箱保留积压状态，规则变更/禁用/重启用清空 | docs/02-functional-rules.md、docs/05-database.md、docs/06-api.md、docs/10-scheduling-recovery.md、docs/12-configuration-security.md、docs/14-testing.md（无新增 ADR） | `V9__delivery_backlog_hold_and_release.sql`、`DeliveryBacklogService`/`DeliveryBacklogStatus`/`DeliveryBacklogReleaseStore`/`JdbcDeliveryBacklogReleaseStore`、`DeliveryPlan`/`DeliveryPlanStore`/`JdbcDeliveryPlanStore`、`DeliveryWindowPolicy`、`DeliveryAutomationService`/`DeliveryAutomationRunResult`、`DeliveryAutomationProperties`、`OperationsController`、`application.yaml`、`.env.example`、OpenAPI 快照与测试 |
| 2026-12-28 | 阶段 7.3 数据与 EPUB artifact 清理 dry-run / 保留策略：`V8` 为 `delivery_batch` 增加 `artifact_purged_at`（CHECK 仅终态且 `artifact_location IS NULL`）并新建 `cleanup_run` 审计表（模式/触发/操作者 NO ACTION 外键/批量/起止/六类候选与受影响计数/失败数，CHECK 保证 dry-run 受影响为 0、受影响不超过候选、人工/周期操作者一致性、周期仅 dry-run）；`operations.cleanup.*` 默认关闭周期作业且周期仅 dry-run，显式启用注册持久化 `operations/cleanup-job`；清理 API 受认证/CSRF 保护，`apply` 必须显式 `confirmApply=true`；清理正文/条目在事务内重新校验收藏/批次引用/非终态正文保护并在同事务先删正文再删条目，artifact 只处理终态批次且仅在受控目录安全删除普通文件成功后清空位置并写清理时间；审计/响应/日志仅含计数与 UUID，不泄露邮箱/token/正文/路径；无新增 ADR，V-01 至 V-10 无变化 | docs/03-architecture.md、docs/05-database.md、docs/06-api.md、docs/10-scheduling-recovery.md、docs/13-observability-backup.md、docs/14-testing.md、docs/16-acceptance.md（无新增 ADR） | `OperationsCleanupProperties`、`CleanupJob`/`CleanupScheduleConfiguration`、`OperationsCleanupService`、`CleanupRunReport`/`CleanupCategoryResult`/`CleanupMode`/`CleanupTrigger`/`CleanupAuditRecord`/`CleanupAuditStore`、`JdbcCleanupAuditStore`、`ArtifactCleanupCandidate`、`EpubArtifactStore.deleteIfPresent`、`ArticleContentStore`/`FeedEntryStore`/`DeliveryBatchStore`/`LoginTokenStore`/`SessionStore`/`PollRunStore` 清理端口、`V8__cleanup_retention_and_audit.sql`、`AppConfiguration`/`application.yaml`/`.env.example`/`compose.yaml`、OpenAPI 测试与快照、`CleanupIntegrationTest`/`CleanupQuartzSchedulingIntegrationTest`/`CleanupScheduleConfigurationTest`/`OperationsCleanupPropertiesTest`、docs/14/16/17、`README.md`、`DEVELOPMENT.md` |

## 变更记录

### 2027-01-01 — 前端单页 SPA：纸张与墨绿设计系统、认证页改造与核心业务/运维页面接入（前端）

**完成内容：**

- 设计系统与应用壳：重写 `open-kindle-rss-frontend/src/index.css` 为米白纸张背景、墨绿侧栏/主色、宋体标题、暖琥珀强调与响应式断点；新增 `BrandMark`、`PageHeader`、`StatusPill`，改造 `AppLayout`（墨绿侧栏、顶部搜索、⌘K 聚焦、退出登录，保留原展示当前登录用户行为）与 `main.tsx` 主题；登录/验证页改为同一纸张与墨绿风格；删除旧 `SystemStatusPage.tsx` 与 `api/health.ts`。
- 单页路由与 API 层：`/` 文章库、`/subscriptions` 订阅管理、`/delivery` 投递与批次、`/rules` 过滤规则、`/settings` 系统设置，登录/验证页独立；`api/client.ts` 保留会话 Cookie、`X-CSRF-Token`、401 会话过期事件、`Retry-After`、统一错误包络与 204 处理，并新增 `apiDownload`、`buildHttpError`、`apiRequest` 等；新增 `api/query.ts`、`catalog.ts`、`subscriptions.ts`、`entries.ts`、`filterRules.ts`、`delivery.ts`、`operations.ts` 对接后端既有 API；`utils/format.ts`/`status.ts` 提供来源首字、状态与时间格式化。
- 页面功能：文章库（列表/搜索/来源与时间筛选/收藏/详情抽屉/正文重试）；订阅管理（订阅卡片与条目数/启停/发现 Feed 模态框/订阅来源/删除/刷新）；投递与批次（计划编辑时提示后端不回传完整邮箱并强制重输完整 Kindle 邮箱、只读候选预览、批次列表与详情、创建/取消、显式发送与重发二次确认、受保护 EPUB 下载与 blob 文件名处理）；过滤规则（列表/新建/编辑/启停/删除 204/规则预览，`subscriptionId: null` 表示全局，`REGEX` 不在前端类型中）；系统设置（运维状态与诊断、安全门控暂停/确认核查后恢复、积压释放确认、缓存清理必须先 dry-run 再勾选确认 apply、隐私删除预检与勾选确认后展示报告并返回登录、恢复扫描手动确认）。所有写操作沿用会话 Cookie 与 `X-CSRF-Token`，页面隐藏不作为权限边界，不新增后端 API/迁移/配置，不接入未实现能力（批量订阅 UI、ZIP 诊断包、自动重试 UI、未读/含图片筛选等）。
- 测试基础设施与页面测试：新增 `src/test/fixtures.ts`（v7 批次、运维/清理/隐私/恢复报告等 API 视图 fixtures）与 `src/test/helpers.tsx`（`jsonResponse`、`mockFetch` 自动处理 `/api/v1/auth/me`、`renderApp`）；新增 5 个页面测试文件：`LibraryPage.test.tsx`（列表/收藏 PUT+CSRF/详情抽屉）、`SubscriptionsPage.test.tsx`（订阅与条目数/PATCH 启停 +CSRF/发现 Feed 与订阅 POST）、`DeliveryPage.test.tsx`（计划保存强制完整邮箱与完整请求体/重发勾选门控与 `{ confirmResend: true }`/EPUB 下载）、`RulesPage.test.tsx`（全局规则 POST `subscriptionId: null` +CSRF/预览/启停/删除 204）、`SettingsPage.test.tsx`（运维状态与暂停/恢复/恢复扫描/清理 dry-run 先决与勾选门控/隐私删除勾选与返回登录）。所有测试 mock `fetch`，不依赖真实后端、真实登录邮箱或 SMTP。

**实际执行的验证：**

- `cd open-kindle-rss-frontend && npm run lint` → 0 错误 0 警告（oxlint）。
- `cd open-kindle-rss-frontend && npm run test` → `Test Files 7 passed (7)`、`Tests 20 passed (20)`（Vitest 5.1.2 + Testing Library + jsdom；`App.test.tsx` 4 项 + `api/client.test.ts` 5 项 + 5 个页面测试 11 项）。
- `cd open-kindle-rss-frontend && npm run build` → `tsc -b && vite build` 成功；产物 `dist/index.html` 0.60 kB、`dist/assets/index-*.css` 36.20 kB（gzip 7.71 kB）、`dist/assets/index-*.js` 900.87 kB（gzip 287.31 kB）；Vite 输出 chunk 超过 800 kB 的体积警告（未做代码分割）。
- `cd open-kindle-rss-frontend && npm run format:check` → `All matched files use Prettier code style!`。
- `git diff --check` 与敏感信息扫描见提交前检查（未读取或修改 `.env`，未输出/提交真实登录邮箱、SMTP 密钥或路径）。

**未验证或阻塞：**

- 真实浏览器 E2E、页面手工验收、响应式视觉验收、无障碍检查与真实后端/API 联调未执行（本机无 Docker，且不接触真实登录邮箱/SMTP）；组件测试仅覆盖关键加载、写操作请求体/CSRF 与确认门控，不等同于完整 E2E。
- `npm run test` 运行期间出现 jsdom `Not implemented: navigation to another Document` 提示（EPUB 下载测试触发）与 Ant Design 6 弃用属性 stderr 警告（`Drawer width`、`Alert message`、`Modal maskClosable`），不影响测试通过；本次未扩大范围修改。
- `npm run build` 存在单 chunk 体积警告（约 900.87 kB），未做动态导入/代码分割；真实部署与 nginx 下静态资源缓存/压缩验证未执行。
- `docs/design-preview.html` 为未跟踪预览文件，是否保留入库待用户确认；本次未修改后端代码、数据库迁移或配置，也未修改既有 `docs/design-preview.html`。
- 既有阻塞未变化：本机无 Docker（Compose/容器/独立 PostgreSQL/HTTPS 反向代理未验证）；真实 v6 批次复检、真实 NAS/备份恢复演练、进程重启/misfire 等仍待后续；原版 V-01 至 V-10 仍全部 TBD。

**TBD/ADR 变化：** 无新增 ADR；前端视觉设计令牌与页面布局为本项目候选实现（依据用户确认的 `docs/design-preview.html` 与「纸张与墨绿」风格），非原版已验证事实，原版 UI 行为仍 TBD。前端仅消费既有 API，无 API/数据模型/配置变化。

**遗留问题：** 用户需检查本次前端改动并决定是否提交；`docs/design-preview.html` 是否保留待确认；真实浏览器/后端联调、E2E 与容器部署待环境就绪后补执行；构建 chunk 体积警告与测试中的 Ant Design 弃用警告可在后续专项处理。

**下一阶段入口条件：** 用户检查并提交本次前端改动（含既有文档更新与 `docs/design-preview.html` 取舍）；真实浏览器/后端联调与容器验证需目标环境（Docker 或可达测试后端）后执行；后续如扩展未实现能力（批量订阅、ZIP 诊断包、自动重试等）需先确认范围与验收条件。

### 2027-01-01 — 正文图片受限抓取、批次图片快照与 EPUB 模板 `v7`（后端）

**完成内容：**

- 迁移 `V12__article_and_batch_images.sql`：新增 `app.article_image`（`feed_entry_id`/`image_ordinal` 复合主键、`source_url` 条目内唯一、`content_hash CHAR(64)`、`media_type` 仅 `image/jpeg`/`image/png`、`width`/`height`/`size_bytes`/`payload` CHECK、`created_at`、索引、中文表列注释、外键 NO ACTION）与 `app.delivery_batch_item_image`（`batch_id`/`feed_entry_id`/`image_ordinal` 复合主键、引用 `delivery_batch_item` 的 NO ACTION 外键、同类 CHECK/中文注释/索引）。已应用 `V1`–`V11` 不修改。
- 正文图片抓取：新增 `ArticleImage`/`ArticleImageFetcher`/`ArticleImageQuery`/`JdbcArticleImageQuery`/`SafeArticleImageFetcher`；`ArticleContentService` 提升 `processor_version=v2`，从净化 HTML 提取去重绝对 HTTP(S) 图片地址（限长 2048、拒绝控制字符/空白/反斜杠/相对/非 HTTP(S)），按 `content.fetch.images-enabled`（默认 true）与 `max-images-per-article`（默认 8，1–50）、`max-image-bytes`（默认 2 MiB，1024–2097152）、`max-total-image-bytes-per-article`（默认 6 MiB，不小于单图上限且≤64 MiB）、`max-image-pixels`（默认 16,000,000，1–100,000,000）配置；`SafeArticleImageFetcher` 委托 `FeedFetcher` 复用 SSRF/DNS/重定向/TLS/超时/响应体限制，仅接受 `image/jpeg`/`image/png` 并核对实际编码格式，先读宽高拒绝超像素图片，再在内存中保守重编码为无原始元数据的 JPEG/PNG，以重编码字节 SHA-256 命名；单张失败/超限/SSRF/畸形只跳过该图，不阻断正文 `READY`。
- 持久化与清理：`JdbcArticleContentStore.markReady` 同事务替换写入 `article_image`；`resetForRetry` 手动重试清空旧图，`purgeCleanupEligible` 正文保留期清理与 `JdbcFeedEntryStore.deleteCleanupEligible` 条目删除同步删除图片；单用户隐私删除不删除共享 `article_image`。
- 批次快照与重发：`DeliveryBatchService` 创建批次时仅复制 `FULL_TEXT` 条目的图片到 `delivery_batch_item_image`（`SUMMARY` 不携带图片）；`DeliveryBatchSendService.resend` 克隆图片快照并映射新 `batchId`；`JdbcDeliveryPrivacyDeletionStore` 先删批次图片快照再删 `delivery_batch_item`；`DeliveryBatchBuildService` 仅向 EPUB 生成器传递快照图片。
- EPUB 模板 `v7`：新增 `EpubImage`，`EpubArticle`/`DeliveryBatchItem` 增加兼容图片字段；`DefaultEpubGenerator` 模板版本提升为 `v7`，校验图片哈希/MIME/字节一致性与按内容哈希去重写入 `EPUB/images/<hash>.<jpg|png>`、登记 OPF manifest，图片计入 `max-zip-entries`，生成保持确定性字节；`EpubHtmlRenderer` 按原始 `src` 精确匹配快照 `source_url` 输出 `../images/<hash>.<ext>`，未匹配/失败显示可读占位；`EpubValidator` 校验 manifest 图片 MIME、所有 `EPUB/images/*` 已登记、XHTML `<img>` 仅本地有效路径并拒绝远程/越界/未登记/哈希冲突。旧 `v1`–`v6` 产物不自动重建。
- 配置与文档：`ContentFetchProperties` 新增图片配置与启动范围校验，`application.yaml` 与 `.env.example` 增加 `CONTENT_FETCH_IMAGES_ENABLED`/`CONTENT_FETCH_MAX_IMAGES_PER_ARTICLE`/`CONTENT_FETCH_MAX_IMAGE_BYTES`/`CONTENT_FETCH_MAX_TOTAL_IMAGE_BYTES_PER_ARTICLE`/`CONTENT_FETCH_MAX_IMAGE_PIXELS`；同步 `docs/02`/`05`/`06`/`07`/`08`/`12`/`14`/`16`/`17`、`README.md`、`DEVELOPMENT.md`；无新增 API/错误码/OpenAPI schema/邮件主题变化。
- 测试：新增 `ContentFetchPropertiesTest`（2 项）、`SafeArticleImageFetcherTest`（3 项）；扩展 `ArticleContentIntegrationTest`（7 项，含图片持久化/重试清除/数量与总字节上限/图片失败仍 `READY`）、`DefaultEpubGeneratorTest`（6 项，模板 `v7`/图片去重/映射/占位/哈希冲突/确定性/ZIP 上限）、`EpubCheckValidationTest`（真实 PNG 内嵌通过 EPUBCheck 5.4.0）、`DeliveryBatchIntegrationTest`（5 项，图片快照不可变与源图删除后仍生成）、`DeliverySendIntegrationTest`（5 项，重发克隆快照）、`PrivacyDeletionIntegrationTest`（3 项，删除本人批次快照保留共享源图）、`CleanupIntegrationTest`（3 项，清理/条目删除同步删图）；`DatabaseMigrationIntegrationTest` 扩展至 13 项断言 `V1`–`V12`、两表列/约束/注释/NO ACTION 外键；`OperationsDiagnosticsIntegrationTest` 迁移版本更新为 12；所有集成测试清理顺序同步先删图片子表。

**实际执行的验证：**

- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 337, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（2027-01-01T11:36:18+08:00，嵌入式 PostgreSQL 17.12.0，无外网依赖）。
- 定向验证通过：`SafeArticleImageFetcherTest` 3、`ContentFetchPropertiesTest` 2、`DefaultEpubGeneratorTest` 6、`EpubCheckValidationTest` 1、`ArticleContentIntegrationTest` 7、`DeliveryBatchIntegrationTest` 5、`DeliverySendIntegrationTest` 5、`PrivacyDeletionIntegrationTest` 3、`CleanupIntegrationTest` 3；`DatabaseMigrationIntegrationTest`/`OperationsDiagnosticsIntegrationTest` 定向通过。
- `git diff --check` 与新增行敏感信息扫描结果见提交前检查（不含 `.env`、真实 SMTP 密钥、日志或临时样本）。
- 真实 `v7` 含图片批次（2027-01-01，使用临时测试类与嵌入式 PostgreSQL 17.12.0，执行后临时类/日志已删除；`.env` 仅通过进程环境注入，未输出/改写/提交密钥）：发现 `https://www.tmtpost.com/rss.xml` 标题“钛媒体：引领未来商业与生活新知”/`zh-CN`；因源站 RSS 当时返回空 `channel`（HTTP 200、0 `<item>`，原始 curl 复核一致），将当前钛媒体首页 19 篇真实文章链接写入同一源后运行真实正文/图片抓取：正文 `READY=19`，`article_image` 48 张（45 `image/jpeg` 共 6,020,592 字节、3 `image/png` 共 147,504 字节，16 篇含图），批次 `959d25f0-de41-43e0-9d98-1c7013da3266`（19 条全 `FULL_TEXT`，48 张图片快照），生成 `open-kindle-rss-2026-12-31-959d25f0.epub`（5,434,703 字节，SHA-256 `17f8cd8188f679fbf0af6210fa0803e382ee4831a4eb405bfb08ca0e51be8554`，模板 `v7`/`epub3-java-1`，ZIP 71 项、19 章、45 个去重正文图片文件、图片字节 6,055,320）；EPUBCheck `5.4.0` `fatal=0/error=0/warning=0`；真实 `SmtpMailSender` 发送输出 `SEND_BATCH_STATUS=SENT`、`SEND_ATTEMPT_STATUS=ACCEPTED`、Message-ID `<769463695.2.1798775071371@mac>`。

**未验证或阻塞：**

- 2027-01-01 用户在目标 Kindle 实机确认真实 `v7` 批次：图片能正常加载、清晰度可以、排版正常；此前“待用户确认”的设备端图片显示/排版验证已完成。未单独量化设备端图片压缩/转换细节，也未对全部 45 个去重图片逐页截图核验。
- 源站 `https://www.tmtpost.com/rss.xml` 在本次验证时刻返回 HTTP 200 的空 `channel`（无 `<item>`），本次真实批次使用同一源的当前首页文章链接验证文章/图片/EPUB/SMTP 链路；RSS 条目恢复情况与上游行为待后续复核，非本次代码修改引入。
- 真实恶意图片/解码炸弹、DNS rebinding、出站防火墙策略、超大图片压力样本未实测；原版图片行为与长期兼容性仍属 V-07/V-08 TBD。
- 此前真实 `v5`/`v6` 批次复检与 Kindle 设备接收确认仍待完成（`v6` 批次尚未单独重新生成/发送）；容器/Compose、NAS 部署、真实备份恢复演练、进程重启/misfire 等既有阻塞项未变化。

**TBD/ADR 变化：** 正文图片抓取/重编码/内嵌实现为本项目候选默认（`images-enabled=true`、JPEG/PNG、数量/大小/像素上限），非原版已验证事实；原版图片语义仍 TBD；2027-01-01 目标 Kindle 实机反馈已确认当前 `v7` 图片加载、清晰度与排版正常。无新 ADR。

**遗留问题：** 用户此前提出“后期替换多个封面”仍待需求确认，本任务未修改封面功能。真实 `v7` 批次已通过 SMTP 发送并经用户在目标 Kindle 实机确认图片正常加载、清晰度可以、排版正常；不主动提交代码（当前仅 `docs/02`/`08`/`09`/`14`/`16`/`17`、`README.md`、`DEVELOPMENT.md` 的真实批次验证与实机反馈文档更新未提交）。后续若 Kindle 出现图片压缩或极端尺寸兼容问题，再据实机证据调整模板/重编码策略。

**下一阶段入口条件：** 用户检查本任务文档记录并提交；当前图片实机验证已完成，无需因本次反馈修改重编码/模板；RSS 上游空条目恢复后再验证完整 RSS 条目→v7 图片链路，后续如反馈极端布局/压缩问题再行回归调整。

### 2026-12-31 — 真实 RSS 全链路、响应字符集修复与模板 `v6` 列表结构修复（后端）

**问题与结论：**

- 为验证真实抓取→正文→EPUB→SMTP 链路，对 `https://www.tmtpost.com/rss.xml` 执行真实发现/订阅/轮询/正文抓取/批次/构建/发送。真实响应 `Content-Type: text/xml;charset=UTF-8` 经 `SafeFeedFetcher` 规范化时丢失 `charset`，Rome 按 US-ASCII 解码导致中文损坏；修复后保留并规范化完整参数（如 `text/xml; charset=UTF-8`），不改变响应体与错误脱敏边界。
- 真实 `v5` EPUB 经 EPUBCheck `5.4.0` 校验发现 2 个 `RSC-005` 错误：`chapter-0012.xhtml` 与 `chapter-0016.xhtml` 中列表 `<ul>` 直接包含 `<span>`（非法内容模型）。`EpubHtmlRenderer` 新增 `renderList`：`ul`/`ol` 仅输出 `li` 直接子元素，将直接落入列表的非 `li` 元素/文本归并到 `li`，跳过空白/空渲染并递归处理嵌套列表；模板版本提升为 `v6`。既有 `v1`–`v5` 产物不自动重建。

**完成内容：**

- `SafeFeedFetcher`：新增 `normalizeResponseContentType`，在构造响应时保留 `Content-Type` 的 `charset` 等参数并规范化输出；`SafeFeedFetcherTest` 增加 `text/xml;charset=UTF-8` 与 `text/html; charset=gbk` 用例；`RomeFeedParserTest` 增加 `text/xml; charset=UTF-8` 中文 RSS 解析用例。
- `EpubHtmlRenderer`/`DefaultEpubGenerator`：修复列表直接子元素结构，`TEMPLATE_VERSION` 由 `v5` 提升为 `v6`（`GENERATOR_VERSION` 保持 `epub3-java-1`）；`DefaultEpubGeneratorTest` 断言 `v6` 并新增非法列表子元素归并回归用例；`EpubCheckValidationTest` 输入加入 `<ul><span></span><li>合法项</li><span>补充文本</span></ul>`，真实 EPUBCheck 校验通过。
- 同步更新 `docs/02`/`06`/`07`/`08`/`09`/`10`/`12`/`14`/`15`/`16`/`17`、`README.md`、`DEVELOPMENT.md`；无迁移/API/配置/错误码/OpenAPI/邮件主题变化；前端未修改。

**验证证据：**

- 定向验证：`JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B -Dtest=SafeFeedFetcherTest,RomeFeedParserTest test` → `Tests run: 13, Failures: 0, Errors: 0, Skipped: 0`、`BUILD SUCCESS`（2026-12-31T23:08:15+08:00）；`-Dtest=DefaultEpubGeneratorTest,EpubCheckValidationTest` → `Tests run: 6, Failures: 0, Errors: 0, Skipped: 0`、`BUILD SUCCESS`，EPUBCheck 0 fatal/error/warning。
- 全量验证：`cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 327, Failures: 0, Errors: 0, Skipped: 0`、`BUILD SUCCESS`、`Finished at: 2026-12-31T23:13:07+08:00`（macOS arm64、Java 25、嵌入式 PostgreSQL 17.12.0）。
- 真实 RSS 全链路：使用临时测试类（执行后删除）与嵌入式 PostgreSQL 17.12.0，项目 `.env` 仅通过进程环境注入、不输出/不改写/不提交。源 `https://www.tmtpost.com/rss.xml`（标题 `钛媒体：引领未来商业与生活新知`、站点 `http://www.tmtpost.com`、语言 `zh-CN`）首次轮询 `SUCCESS`、HTTP 200、`entriesSeen=19`、`entriesInserted=19`；正文抓取 `READY=19`；预览/批次 19 条、`FULL_TEXT=19`；窗口 `2026-12-30T15:00:00Z`–`2026-12-31T15:00:00Z`（计划 `Asia/Shanghai`、本地 `23:00:00`、`at=2026-12-30T23:30:00+08:00`）。批次 `ecf08376-a0a9-4844-a6e6-7d3294b219ce`，EPUB `open-kindle-rss-2026-12-30-ecf08376.epub`（125,846 字节，SHA-256 `7e7952aa92ac592b6780816a04b49fe7948d5b2ae81f8cd2b910dfaae107b4b1`，模板 `v5`，ZIP 26 项、19 章、无 SVG、PNG 封面 1200x1600）。真实发送输出 `SEND_BATCH_STATUS=SENT`、`SEND_ATTEMPT_STATUS=ACCEPTED`、SMTP Message-ID `<1838057990.2.1798729751365@mac>`；临时测试类与发送日志已清理。
- 真实 `v5` EPUB 复检：EPUBCheck `5.4.0` 报告 2 个 `RSC-005`（`chapter-0012.xhtml(74,18)`、`chapter-0016.xhtml(74,18)` 的 `span` 不允许直接位于列表内）；修复后的 `v6` 已通过自动化与 EPUBCheck 测试，但尚未用该真实 19 篇数据重新生成/发送以复检。
- 静态检查：`git diff --check` → `DIFF_CHECK=0`；对未提交改动新增行执行私钥/云密钥/明文密码与 secret 模式扫描 → `ADDED_SENSITIVE_HITS=0`；`git status --short` 仅含预期 20 个文件（13 个文档/说明文件 + 7 个代码/测试文件），无 `.env`、临时测试类或日志改动。

**未验证或阻塞：**

- SMTP `ACCEPTED` 仅证明服务器接受，真实 19 篇 `v5` 批次是否在目标 Kindle 收到/正常展示 19 篇文章与封面尚未由用户确认；该 `v5` 文件含上述 2 个 `RSC-005` 错误。
- 修复后的 `v6` 尚未重新生成并发送真实 19 篇批次；是否重发需用户确认。`v6` 改动未提交，与用户此前提交的 v5 代码分开保留。
- 真实字符集修复目前仅覆盖 UTF-8/GBK 自动化与 tmtpost UTF-8 实网；其他编码站点、长期 Kindle 兼容性、v5 封面可见性的确切原因仍待验证。
- 多封面替换仍仅为待需求确认项，本任务未实现，未修改相关代码/配置/数据库/API。

**TBD/ADR 变化：** 无新增 ADR；响应字符集保留与列表规范化均属于实现缺陷修复，不改变原版行为假设；V-01 至 V-10 仍全部 TBD。

**下一阶段入口条件：** 用户检查并提交本任务；确认目标 Kindle 是否收到真实 19 篇批次，以及是否需要重新发送模板 `v6` 修正版；多封面替换待需求明确后再排期。

### 2026-12-31 — 实机反馈：Kindle 未显示封面，模板 `v5` 提升封面尺寸并补充兼容元数据（非原版事实）

**问题与结论：**

- `v4` 经真实 SMTP 发送后，用户反馈“很好，就是没有封面”：Kindle 已恢复可正常阅读与可重排（不再触发 E016 固定版式），字号问题解决；遗留问题为 Kindle 未显示封面。
- `v4` 的封面是 600x800 PNG，仅在 OPF manifest 通过 EPUB 3 `properties="cover-image"` 声明，未输出 EPUB 2 兼容 `<meta name="cover" content="cover-image"/>`，nav 也没有 `landmarks`。Kindle Send-to-Kindle 对仅 EPUB 3 封面声明的识别可能不可靠，且 600x800 小于常见 1200x1600 推荐封面尺寸；这些属于本项目兼容性候选修复，未取得 Amazon 明确文档保证，实际效果以设备复测为准。

**完成内容：**

- `EpubCoverImage`：确定性 PNG 封面由 600x800 提升为 1200x1600（24 位 RGB、8 位深度、色彩类型 2），继续使用内置 5x7 点阵字形与 JDK `Deflater`，不依赖系统字体/AWT、不访问网络/磁盘、无脚本/外链/渐变，同标题输出相同字节。
- `DefaultEpubGenerator`：OPF metadata 增加 EPUB 2 兼容声明 `<meta name="cover" content="cover-image"/>` 指向同一 manifest 项；`EPUB/nav.xhtml` 增加隐藏 `landmarks`（`cover` -> `text/cover.xhtml`、`toc` -> `nav.xhtml`）；保留 `dc:language=zh-CN`、`image/png` 封面与 `cover.xhtml` 的 PNG 引用、正文 `1.25em` 与其余 v4 行为。`TEMPLATE_VERSION` 由 `v1` 提升为 `v5`（`v2` 字号、`v3` 语言、`v4` PNG 替换 SVG、`v5` 封面尺寸与兼容元数据），`GENERATOR_VERSION` 保持 `epub3-java-1`；既有 `v1`–`v4` 批次记录与 artifact 不自动重建，后续新构建/重新生成使用 `v5`。
- 测试与文档：`DefaultEpubGeneratorTest` 断言模板版本 `v5`、`<meta name="cover" content="cover-image"/>`、nav 含 `epub:type="landmarks"`/`cover`/`toc`、PNG `ImageIO` 解码尺寸 1200x1600；同步 `docs/02`、`docs/06`、`docs/08`、`docs/12`、`docs/14`、`docs/16`、`docs/17`（`docs/04` 的 PNG 封面定义已覆盖 v4 起的 PNG，无新增字段）。无迁移/API/配置/错误码/OpenAPI/邮件主题变化；前端未修改。

**验证证据：**

- 定向验证：`cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B -Dtest=DefaultEpubGeneratorTest,EpubCheckValidationTest test` → `Tests run: 5, Failures: 0, Errors: 0, Skipped: 0`、`BUILD SUCCESS`（2026-12-31T22:22:07+08:00），EPUBCheck 0 fatal/error/warning。
- 全量验证：`cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 324, Failures: 0, Errors: 0, Skipped: 0`、`BUILD SUCCESS`、`Finished at: 2026-12-31T22:23:22+08:00`（macOS arm64、Java 25、嵌入式 PostgreSQL 17.12.0）。
- 真实 SMTP 复测：使用临时测试类（发送后删除）加载项目 `.env` 仅作为进程环境、不输出/修改/提交其内容，生成 `v5` 测试 EPUB `open-kindle-rss-2026-12-30-0a0eef7d.epub`（7,223 字节，SHA-256 `ad29372d412c558372552322f56f929733e87a93242c369b0767357979977fc0`；ZIP 条目无 `.svg`，`cover.png` 10,435 字节、PNG 魔数 `89504e470d0a1a0a`、1200x1600、8 位 RGB，OPF 含 `zh-CN`、`image/png` cover-image 与 legacy cover 元数据，nav 含 landmarks，正文 `font-size: 1.25em`，`mimetype=application/epub+zip` 且为首项），通过真实 `SmtpMailSender` 发送到用户的 Kindle 邮箱，进程输出 `SEND_RESULT=SUCCESS`、SMTP Message-ID `<1934422463.2.1798727021350@mac>`；临时测试类与发送日志已清理。
- 静态检查：`git diff --check` → `DIFF_CHECK=0`；对本次未提交改动新增行执行私钥/云密钥/明文密码与 secret 模式扫描 → `ADDED_SENSITIVE_HITS=0`；`git status --short` 仅含预期文档改动（代码 `v5` 已提交于 `51aa698`，本次工作区为 `docs/02`/`06`/`08`/`12`/`14`/`16`/`17`），无 `.env`、临时测试类或日志改动。

**未验证或阻塞：**

- 目标 Kindle 上 `v5` 封面可见性：用户反馈“好像是封面”，已初步确认 v5 封面在设备端可见；未显示封面的确切原因（尺寸、legacy 元数据或 Send-to-Kindle 对个人文档的封面处理策略）尚未被单独证明。
- 后续需求（尚未开始）：用户提出后期希望替换/使用多个封面；需先确认封面来源/上传方式、多封面的选择或轮换规则、尺寸格式与存储安全约束，再拆分为独立后端任务，当前不修改生产。

**TBD/ADR 变化：** 无新增 ADR；PNG 封面尺寸与兼容元数据均非原版事实，简体中文候选默认语言 `zh-CN`、来源语言自动识别/配置、V-01 至 V-10 无变化。原版 EPUB 封面行为仍 TBD。

**下一阶段入口条件：** 用户检查并提交本任务；多封面替换列为后续待需求确认项，不纳入本任务。

### 2026-12-31 — 实机反馈 E016：SVG 封面替换为确定性 PNG（模板 `v4`，非原版事实）

**问题与结论：**

- `v3` 测试书发送后，用户收到 Amazon 通知（错误代码 E016）：文档格式与 Kindle 流式布局不兼容，无法启用布局调节，按原始布局推送（效果类似 PDF，无法调整字号或页面内文本排版）。该通知证明此前“PDF”实为 Amazon Send-to-Kindle 对不兼容内容的固定版式回退，本项目发送的附件始终是合法 `application/epub+zip` EPUB。
- Amazon Send-to-Kindle E016 官方排障列表明确要求移除 SVG 图片（以及大表格、音视频、数学公式、含线性渐变图片、嵌套脚注等）。生成器章节内容已移除 SVG，唯一 SVG 是封面 `EPUB/images/cover.svg`（同时作为 `cover-image` 与 `cover.xhtml` 的 `<img>`），属于示例书实际包含的 E016 触发元素。

**完成内容：**

- 新增 `epub.adapter.EpubCoverImage`：纯 JDK 生成 600x800、24 位 RGB PNG，使用内置 5x7 点阵字形绘制 “OPEN KINDLE RSS” 与日期，JDK `Deflater` 编码，不依赖系统字体或 AWT、不访问网络、不写磁盘，同标题输出相同字节。
- `DefaultEpubGenerator`：封面条目由 `EPUB/images/cover.svg` 改为 `EPUB/images/cover.png`，OPF `cover-image` 改为 `href="images/cover.png"`、`media-type="image/png"`，`cover.xhtml` 引用 `../images/cover.png`；不再输出任何 SVG 图片。`TEMPLATE_VERSION` 由 `v1` 提升为 `v4`（`v2` 字号、`v3` 语言、`v4` PNG 封面替换 SVG），`GENERATOR_VERSION` 保持 `epub3-java-1`；保留 `dc:language=zh-CN` 与 `book.css` 正文 `1.25em`；既有 `v1`–`v3` 批次记录与 artifact 不自动重建，后续新构建/重新生成使用 `v4`。
- 测试与文档：`DefaultEpubGeneratorTest` 断言模板版本 `v4`、ZIP 条目为 `cover.png`、OPF 为 `image/png` 且不含 SVG/`cover.svg`、封面 XHTML 引用 PNG、PNG 签名与 ImageIO 可解码 600x800 尺寸；`DeliveryEpubIntegrationTest` 同步 ZIP 条目断言；同步 `docs/02`、`docs/04`、`docs/06`、`docs/08`、`docs/12`、`docs/14`、`docs/16`、`docs/17`。无迁移/API/配置/错误码/OpenAPI/邮件主题变化；前端未修改。

**验证证据：**

- 全量验证：`cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 324, Failures: 0, Errors: 0, Skipped: 0`、`BUILD SUCCESS`、`Finished at: 2026-12-31T22:18:34+08:00`（macOS arm64、Java 25、嵌入式 PostgreSQL 17.12.0）；`DefaultEpubGeneratorTest` 的 PNG 签名/600x800 ImageIO 解码断言与 `EpubCheckValidationTest` 的 EPUBCheck 0 错误/警告断言通过。
- 真实 SMTP 复测：使用临时测试类（发送后删除）加载项目 `.env` 仅作为进程环境、不输出/修改/提交其内容，生成 `v4` 测试 EPUB `open-kindle-rss-2026-12-30-5ef920a0.epub`（5,075 字节，SHA-256 `706923c6c07dbd850e4f2bf58cac66359f5aa70797b8a6eb42f4eb888567f126`；ZIP 条目仅含 `cover.png`、无 `.svg`，`cover.png` 3,270 字节、PNG 魔数 `89504e470d0a1a0a`，OPF 语言 `zh-CN`/`cover-image` 为 `image/png`，正文 `font-size: 1.25em`，`mimetype=application/epub+zip`），通过真实 `SmtpMailSender` 发送到用户的 Kindle 邮箱，进程输出 `SEND_RESULT=SUCCESS`、SMTP Message-ID `<58299647.2.1798726730694@mac>`；临时测试类与发送日志已清理。
- 静态检查：`git diff --check` → `DIFF_CHECK=0`；对 diff 新增行执行私钥/云密钥/明文密码与 secret 模式扫描 → `ADDED_SENSITIVE_HITS=0`；`git status --short` 仅含本任务预期改动（EPUB 生成器、新增 `EpubCoverImage`、生成器/投递集成测试与 `docs/02`/`04`/`06`/`08`/`12`/`14`/`16`/`17`），无 `.env`、临时测试类或日志改动。

**未验证或阻塞：**

- `v4` 实机结果：用户反馈“很好，就是没有封面”，确认已恢复为可正常阅读的可重排电子书（不再为固定版式，字号问题解决），但 Kindle 未显示封面；由模板 `v5` 继续处理封面可见性（见上一条变更记录）。
- 若仍收到 E016，后续再评估其余兼容性排查项（如 `toc.ncx`、`convert` 邮件主题、Kindle Previewer 本地转换）并保留实测证据后再改动，当前不将未经证实的推测写入生产。

**TBD/ADR 变化：** 无新增 ADR；简体中文候选默认语言 `zh-CN` 与 PNG 封面均非原版事实，来源语言自动识别/配置、V-01 至 V-10 无变化。原版 EPUB 排版行为仍 TBD。

**下一阶段入口条件：** 本条目已由模板 `v5`（封面尺寸与元数据兼容修复）接续；等待 `v5` 封面设备实测结果后统一检查并提交本任务。

### 2026-12-31 — 实机反馈：Kindle 固定版式（PDF）回退与字号问题修复（模板 `v3`，非原版事实）

**问题与结论：**

- 用户反馈 Kindle 收到的测试书显示为 PDF/固定版式且字体很小。核查发送链路：邮件附件始终为 `application/epub+zip` 的 `.epub`，生成物是合法 EPUB 3（EPUBCheck 0 错误/警告），PDF 并非本系统生成或发送，而是 Kindle Send-to-Kindle 在 EPUB 转换判定不兼容时保留原版式/回退产生的固定版式结果。
- 生成器原将 OPF `dc:language` 固定为 `und`，各 XHTML 也写 `xml:lang="und"`/`lang="und"`；`und` 是 Kindle 个人文档转换的常见失败原因（可能触发退信或不可重排等可读性问题），且与中文内容不符。

**完成内容：**

- `DefaultEpubGenerator` 新增候选默认语言 `zh-CN`，写入 `dc:language`、nav/cover/chapter 的 `xml:lang` 与 `lang`；目标内容可能包含英文来源，语言自动识别或可配置留待后续需求，当前为本项目候选默认。
- 保留 2026-12-31 字号调整：`book.css` 正文 `font-size: 1.25em`、`line-height: 1.6`，元信息 `0.9em`，不引入固定 px。
- `TEMPLATE_VERSION` 由 `v1` 提升为 `v3`（`v2` 为字号调整、`v3` 为语言元数据修复），`GENERATOR_VERSION` 保持 `epub3-java-1`；既有 `v1`/`v2` 批次记录与 artifact 不自动重建，后续新构建/重新生成使用 `v3`。
- 测试与文档：`DefaultEpubGeneratorTest` 断言模板版本 `v3`、`dc:language` 为 `zh-CN` 及文档语言属性；同步 `docs/02`、`docs/08`、`docs/14`、`docs/17`。无迁移/API/配置/错误码/OpenAPI 变更；邮件附件 MIME、文件名与主题格式不变；前端未修改。

**验证证据：**

- 定向验证：`./mvnw -B -Dtest=DefaultEpubGeneratorTest,EpubCheckValidationTest test` → `Tests run: 5, Failures: 0, Errors: 0, Skipped: 0`、`BUILD SUCCESS`（2026-12-31T22:11:12+08:00）；EPUBCheck 识别语言 `zh-CN` 且 0 fatal/error/warning。
- 全量验证：`cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 324, Failures: 0, Errors: 0, Skipped: 0`、`BUILD SUCCESS`、`Finished at: 2026-12-31T22:11:44+08:00`（macOS arm64、Java 25、嵌入式 PostgreSQL 17.12.0）。
- 真实 SMTP 复测：使用临时测试类（发送后删除）加载项目 `.env` 仅作为进程环境、不输出/修改/提交其内容，生成 `v3` 测试 EPUB `open-kindle-rss-2026-12-30-4f271dee.epub`（4,490 字节，SHA-256 `b77d75b28b992de529ecc19895afc75874b4ceb95c09295aded154ce526e4a55`，`mimetype=application/epub+zip`，OPF 语言 `zh-CN`，正文 `font-size: 1.25em`），通过真实 `SmtpMailSender` 发送到用户的 Kindle 邮箱，进程输出 `SEND_RESULT=SUCCESS`、SMTP Message-ID `<1551373349.2.1798726320711@mac>`；临时测试类与发送日志已清理。
- 静态检查：`git diff --check` → `DIFF_CHECK=0`；对 diff 新增行执行私钥/云密钥/明文密码与 secret 模式扫描 → `ADDED_SENSITIVE_HITS=0`；`git status --short` 仅含本任务预期 6 个修改文件（EPUB 生成器、测试与 `docs/02`/`docs/08`/`docs/14`/`docs/17`），无 `.env`、临时测试类或日志改动。

**未验证或阻塞：**

- `v3` 实测结果：用户收到 Amazon E016 通知（格式与 Kindle 流式布局不兼容、按原始布局推送），说明仅修改语言元数据未解决固定版式回退；因此确认 `v3` 无法通过可重排验证，后续由模板 `v4` 替换 SVG 封面继续处理（见上一条变更记录）。已向用户说明本项目发送的是 `application/epub+zip` 的 `.epub`，PDF/固定版式来自 Kindle Send-to-Kindle 的转换回退；WhereMyLife 当前默认推送 `EPUB 电子杂志`（历史上曾使用 MOBI/POBI）。
- 按 Amazon E016 官方排障说明，生成器唯一的 SVG 图片为封面 `cover.svg`，故 `v4` 改为内置确定性 PNG 封面；`toc.ncx`、`convert` 邮件主题或 Kindle Previewer 本地转换等仍仅为未验证候选，待 `v4` 实测结果决定是否评估。

**TBD/ADR 变化：** 无新增 ADR；语言默认值 `zh-CN` 为本项目候选，来源语言自动识别/配置、V-01 至 V-10 无变化。原版 EPUB 排版行为仍 TBD。

**下一阶段入口条件：** 本条目已由模板 `v4`（PNG 封面替换 SVG）接续；等待 `v4` 设备实测结果后统一检查并提交本任务。

### 2026-12-31 — 实机反馈：EPUB 默认字号可读性调整（模板 `v2`，非原版事实）

**完成内容：**

- 实机反馈：首封真实 SMTP 发送的测试 EPUB 已由用户确认在目标 Kindle 收到，但正文默认字号偏小。
- 生成器：`DefaultEpubGenerator.BOOK_CSS` 中 `body` 增加 `font-size: 1.25em`（保留 `line-height: 1.6`、相对单位与设备字号缩放能力，不引入固定 px），元信息样式保持 `0.9em`；`TEMPLATE_VERSION` 由 `v1` 提升为 `v2`，`GENERATOR_VERSION` 保持 `epub3-java-1`。既有已构建批次保留其记录版本与 artifact，不自动重建；后续新构建/重新生成产物使用 `v2`。
- 测试与文档：`DefaultEpubGeneratorTest` 断言返回模板版本 `v2`、`book.css` 正文 `font-size: 1.25em` 与元信息 `0.9em`；同步 `docs/08`（模板版本与实机字体调整说明）、`docs/14`（测试覆盖描述）与 `docs/17`。无数据库迁移、API、配置、错误码或 OpenAPI 变更；前端未修改。

**验证证据：**

- 全量验证：`cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 324, Failures: 0, Errors: 0, Skipped: 0`、`BUILD SUCCESS`、`Finished at: 2026-12-31T22:00:07+08:00`（macOS arm64、Java 25、嵌入式 PostgreSQL 17.12.0）。
- 真实 SMTP 复测：使用临时测试类（发送后删除）加载项目 `.env` 仅作为进程环境、不输出/修改/提交其内容，生成 `v2` 测试 EPUB `open-kindle-rss-2026-12-30-1f7821cd.epub`（4,474 字节，SHA-256 `b9ddfe83006ef1b23bf3e56af38536442e84bf809ad35fd051602e54b1310804`），通过真实 `SmtpMailSender` 发送到用户的 Kindle 邮箱，进程输出 `SEND_RESULT=SUCCESS`、SMTP Message-ID `<162110480.2.1798725651597@mac>`；测试日志与临时类已清理，仓库工作区仅含本任务预期 5 个修改文件。
- 静态检查：`git diff --check` → `DIFF_CHECK=0`；对 diff 新增行执行私钥/云密钥/明文密码与 secret 模式扫描 → `ADDED_SENSITIVE_HITS=0`；`git status --short` 仅含本任务预期 5 个修改文件（EPUB 生成器、测试与 3 份文档），无 `.env`、临时测试类或日志残留。

**未验证或阻塞：**

- 目标 Kindle 上 `v2` 字号的实际显示舒适度与目录/章节/中文排版仍待用户实机复核；EPUBCheck 对 `v2` 产物通过自动化测试，但未单独在设备端验证其他阅读设置（出版商字体、夜间模式等）。
- 本次仅调整默认字号，未实现用户可配置字号/主题；原版 EPUB 排版行为仍为 TBD。

**TBD/ADR 变化：** 无新增 ADR；V-01 至 V-10 无变化；默认字号 `1.25em` 为本项目候选实现，待用户设备反馈后决定是否调整。

**下一阶段入口条件：** 用户确认 `v2` 测试书字号可接受后检查并提交本任务；若仍需调整，按新反馈只改变 CSS 并递增模板版本。

### 2026-12-31 — 阶段 7.9 后端：脱敏运维诊断摘要（OPS-04/AC-11/SEC-04）

**完成内容：**

- 只读摘要 API：`OperationsController` 新增受全局会话保护、无需 CSRF、不修改状态的 `GET /api/v1/operations/diagnostics`（`operationId=getOperationsDiagnostics`，补齐 Swagger `@Operation`/`@ApiResponse`）；不公开 Actuator 明细端点，OpenAPI 匿名登录白名单不覆盖该业务端点。`OperationsDiagnosticsService.diagnosticsForUser(userId)` 聚合 `observedAt`（UTC）、`application`（名称/构建版本/Java 版本）、`database`（JDBC metadata 可达性与产品名称/版本）、`migrations`（Flyway 版本化迁移当前版本/已应用数/待应用数/是否最新）、`health`（liveness/readiness 探针状态码）及 `status`（复用既有 `OperationsStatusService.statusForUser` 脱敏状态摘要，按当前用户隔离批次计数）。
- 端口与适配器：`operations.application` 新增 `ApplicationInfoProvider`/`ApplicationInfo`、`DatabaseStatusReader`/`DatabaseStatusSummary`、`MigrationStatusReader`/`MigrationStatusSummary`、`HealthStatusReader`/`HealthStatusSummary`、`OperationsDiagnostics`；适配器新增 `BuildApplicationInfoProvider`（优先 `BuildProperties`，回退 JAR manifest 版本，否则 `unknown`）、`JdbcDatabaseStatusReader`（仅读取 JDBC metadata 产品名/版本，不输出连接串/主机/用户名/密码/数据库名）、`FlywayMigrationStatusReader`（仅统计有版本的迁移并返回当前版本/计数/是否最新，不输出脚本路径/SQL/异常消息）、`ActuatorHealthStatusReader`（仅读取 liveness/readiness 探针状态码，不调用聚合健康 `health()`，避免查看诊断时触发邮件健康检查与外部 SMTP 连接）。`pom.xml` 的 `spring-boot-maven-plugin` 增加 `build-info` execution，使测试与 JAR 可读取构建版本 `0.1.0-SNAPSHOT`。
- 脱敏与异常隔离：各观测点独立捕获异常并安全降级（应用信息回退 `unknown`，数据库 `available=false` 且产品信息为 `null`，迁移 `available=false`/`upToDate=false` 且计数为 0，健康状态码为 `UNKNOWN`，既有状态为 `null`），异常日志仅记录异常类名；响应不含邮箱、正文、token、凭据、完整 URL 查询参数、JDBC 连接串/主机/用户名/密码、数据库名、迁移/存储/备份状态文件路径、健康明细/组件信息或异常消息。无新数据库迁移、配置项或错误码；不生成/下载 ZIP 诊断包，不提供错误码样例，也不导出配置存在性布尔值；不触发抓取、邮件、清理或任何状态写入；前端按用户要求未修改。
- 测试与 OpenAPI：新增 `JdbcDatabaseStatusReaderTest`（2 项）、`FlywayMigrationStatusReaderTest`（2 项）、`ActuatorHealthStatusReaderTest`（2 项，验证不调用聚合健康）、`OperationsDiagnosticsServiceTest`（1 项，验证各观测点独立降级）、`OperationsDiagnosticsIntegrationTest`（1 项，嵌入式 PostgreSQL 17.12.0 + MockMvc，验证未认证 401、授权 200 内容、脱敏与只读；`@BeforeEach` 清理共享测试备份状态文件以隔离测试顺序），`OpenApiIntegrationTest` 扩展断言诊断路径/模型/`cookieSession` 安全声明；`docs/openapi/open-kindle-rss-v1.json` 刷新为 8 标签/38 路径/45 操作/84 schema（新增 `OperationsDiagnostics`、`ApplicationInfo`、`DatabaseStatusSummary`、`MigrationStatusSummary`、`HealthStatusSummary`）。
- 文档：同步 `docs/02`（新增 7.9 候选实现段）、`03`（operations 端口/适配器与控制器）、`06`（诊断端点、响应字段、脱敏与未实现范围、快照计数）、`10`（新增 §19 阶段 7.9 范围）、`11`（部署后诊断使用方式）、`12`（新增 7.9 安全与只读实现段）、`13`（§7 诊断包实现说明）、`14`（7.9 测试段）、`15`（阶段 7 进度）、`16`（新增 §10.13 覆盖表）、`17`、`README.md`、`DEVELOPMENT.md`。

**验证证据：**

- 定向测试：`cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B -q -Dtest='JdbcDatabaseStatusReaderTest,FlywayMigrationStatusReaderTest,ActuatorHealthStatusReaderTest,OperationsDiagnosticsServiceTest,OperationsDiagnosticsIntegrationTest,OpenApiIntegrationTest' test` → `EXIT=0`。
- 全量验证：`cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 324, Failures: 0, Errors: 0, Skipped: 0`、`BUILD SUCCESS`、`Finished at: 2026-12-31T21:42:35+08:00`；运行环境为 macOS arm64、Java 25、嵌入式 PostgreSQL 17.12.0。
- OpenAPI 快照核对：Python 读取 `docs/openapi/open-kindle-rss-v1.json` 输出 `8 38 45 84`，存在 `/api/v1/operations/diagnostics` 且 `security=[{'cookieSession': []}]`。
- 静态检查：`git diff --check` → `DIFF_CHECK=0`；对修改/未跟踪的非 `.env` 文件与 diff 执行私钥/云密钥/明文密码模式扫描 → `HITS 0`；`git status --short` 仅包含 7.9 预期后端源码/测试、`pom.xml`、OpenAPI 快照与文档，无 `.env` 变更。

**未验证或阻塞：**

- 本机无 Docker：Compose 构建/启动、容器内 `build-info` 与配置路径、`app_data` 卷权限、Linux x86_64 与远程 CI 未执行；测试仅在 macOS arm64 嵌入式 PostgreSQL 17.12.0 运行。
- 未执行真实数据库短暂不可用/连接失败、Actuator 探针故障注入、真实外部 SMTP 连接验证（仅以单元测试断言不调用聚合健康/邮件健康）、独立日志审查与真实浏览器/前端验证。
- `GET /api/v1/operations/diagnostics` 当前仅为脱敏摘要 API：ZIP 诊断包生成/下载、错误码样例与配置是否存在布尔导出尚未实现；不替代真实备份/恢复与故障演练。
- 阶段 7 其余阻塞继续存在：运维前端页面；真实备份/恢复演练、真实时间推进、真实进程重启/Quartz misfire、长时间关机跨多日积压与多实例集群；真实 NAS 磁盘压力与故障注入；真实外部 SMTP/Kindle 实机投递与设备阅读；原版 V-01 至 V-10 全部 TBD；远端开发数据库 PostgreSQL 16.3 已有 V1–V3，未应用 V4–V11。

**TBD/ADR 变化：** 无新增 ADR；V-01 至 V-10 无变化。诊断摘要端点、健康仅读取探针、降级默认值均为本项目候选实现，原版诊断包格式、内容范围与导出方式仍为 TBD。

**下一阶段入口条件：** 用户检查并提交本阶段未提交改动；继续阶段 7/8 前需确认是否需要 ZIP 诊断包、错误码样例与配置存在性布尔导出，以及运维前端页面范围；真实 NAS/容器环境就绪后补执行备份/恢复、重启/misfire、长时间关机、故障注入与真实 SMTP/Kindle 验证。

### 2026-12-31 — 阶段 7.8 后端：最近备份时间/过期可见性（OPS-04/SEC-04）

**完成内容：**

- 配置与只读读取：新增 `OperationsBackupProperties`（`operations.backup.status-file`，`OPERATIONS_BACKUP_STATUS_FILE` 默认 `data/runtime/last-backup-at`，Compose 注入 `app_data` 卷内 `/var/lib/open-kindle-rss/runtime/last-backup-at`；`operations.backup.max-age`，`OPERATIONS_BACKUP_MAX_AGE` 默认 `7d`，范围 `1h`–`365d`），启动校验路径非空/不超过 1024 字符/不含空字符与范围；应用不执行备份、不创建或修改状态文件。`operations.application` 新增 `BackupStatusReader` 端口与 `BackupStatusSummary`（`available`/`lastBackupAt`/`ageSeconds`/`maxAgeSeconds`/`overdue`）；`operations.adapter.storage.FileBackupStatusReader` 使用 `NOFOLLOW_LINKS` 仅接受普通非符号链接文件、UTF-8 1–64 字节、去首尾空白后无换行的单行 UTC ISO-8601 时间且不晚于当前时刻，距离不超过 `max-age` 时 `overdue=false`，超过或任一安全/解析条件不满足时降级为不可用且过期，不伪造时间、不返回路径或内容，异常日志只记异常类名。
- 状态聚合与 OpenAPI：`OperationsStatus` 新增 `backup` 字段并更新 `@Schema`；`OperationsStatusService` 聚合 `BackupStatusReader.readStatus()`；`OperationsController` Swagger 描述与 `docs/openapi/open-kindle-rss-v1.json` 同步（新增 `BackupStatusSummary`，8 标签/37 路径/44 操作/79 schema）；无新增 API 路径/错误码/数据库迁移，状态端点仍受全局会话保护且只读。
- 测试：新增 `OperationsBackupPropertiesTest`（3 项：默认值、路径空值/超长/空字符、最大间隔空值/下界/上界）与 `FileBackupStatusReaderTest`（4 项：单行时间读取与 `ageSeconds`、恰好等于最大间隔不算过期与超过 1 秒即过期、缺失不创建文件/目录、非法/空/多行/未来/超长/目录/符号链接降级且 `toString()` 不含路径）；`PostgresIntegrationTest` 增加独立临时备份状态文件配置；`OperationsStatusIntegrationTest` 扩展为 3 项，增加缺失不伪造且不创建文件、近期备份可用且不泄露路径、超期备份过期且文件内容不变，并断言响应不含状态文件路径/文件名。全量验证：`cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 316, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（总耗时 `26.553 s`，完成于 `2026-12-31T21:31:45+08:00`）；`OpenApiIntegrationTest` 更新快照后再运行通过；`git diff --check` 与敏感词/凭据/私钥/绝对路径/邮箱模式扫描通过（排除本地 `.env`）。
- 文档：同步 docs/02（新增 7.8 候选实现段）、03（operations 模块与 `BackupStatusReader`/`FileBackupStatusReader`）、06（状态响应 `backup` 字段与错误码说明）、10（新增 §18 阶段 7.8 范围并更新 §14 说明）、11（备份流程说明与 `app_data` 状态文件）、12（新增 7.8 配置与安全实现段）、13（备份流程与 7.8 可见性实现段）、14（7.8 测试段）、15（阶段 7 进度）、16（OPS-04 行更新并新增 §10.12 覆盖表）、17、`README.md`、`DEVELOPMENT.md`、`.env.example`、`compose.yaml`、`application.yaml`；前端按用户要求未修改。

**未验证或阻塞：**

- 本机无 Docker：Compose 构建/启动、`app_data` 卷挂载与备份状态文件权限、容器内 `OPERATIONS_BACKUP_STATUS_FILE` 路径验证未执行；测试仅在 macOS arm64 嵌入式 PostgreSQL 17.12.0 与 JUnit 临时目录运行。
- 未执行真实外部备份脚本原子写入时间戳、真实 `pg_dump`/NAS 快照/恢复演练、真实时间跨天过期观察、独立日志审查与运维前端页面；`backup` 字段仅反映外部写入的成功备份时间记录，不代表备份可用或恢复演练通过。
- 阶段 7 其余未完成项：运维前端页面；远端开发数据库为 PostgreSQL 16.3，已有 V1–V3，未应用 V4–V11；原版 V-01 至 V-10 仍全部 TBD。

**TBD/ADR 变化：** 无新增 ADR；V-01 至 V-10 无变化。`operations.backup.status-file` 默认路径、文件格式与 `max-age=7d` 均为本项目候选约定，原版备份状态来源/阈值未验证。

**下一阶段入口条件：** 用户检查并提交本阶段未提交改动；阶段 7 剩余运维前端页面实现前需确认界面范围与无敏感信息展示约束；阶段 8 前需确认真实 NAS/容器环境并补真实备份写入/恢复演练、进程重启/misfire、长时间关机积压演练与真实浏览器/前端页面验证。

### 2026-12-29 — 阶段 7.7 后端：受控遗留临时文件清理（OPS-03/AC-12/SEC-01/SEC-04）

**完成内容：**

- 范围修正与配置：按现有代码证据，Feed 与正文抓取均在内存处理，没有“抓取临时目录”或磁盘抓取临时文件；受控应用临时文件仅两类：`FilesystemEpubArtifactStore.store` 在 artifact 根下 `<batchUuid>/` 使用 `Files.createTempFile(directory, ".tmp-", ".epub")`，`DeliverySafetyService.writeMarkerFile` 在实例标记文件同目录使用 `Files.createTempFile(parent, "instance-token-", ".tmp")`。新增 `operations.cleanup.retention.temp-files`（`OPERATIONS_CLEANUP_RETENTION_TEMP_FILES`，默认 `1d`，范围 `1h`–`3650d`，本项目候选值；原版语义仍 TBD），接入 `OperationsCleanupProperties`、`application.yaml`、`.env.example` 与 `compose.yaml`。
- 端口与适配器：新增 `delivery.application.TempFileCleanupStore`（只读统计/列出候选与重校验删除）与 `TempFileCleanupCandidate`（不透明候选 UUID、`scope=ARTIFACT|INSTANCE_MARKER`、服务端内部相对位置，`toString()` 脱敏），以及 `delivery.adapter.storage.FilesystemTempFileCleanupStore`；仅扫描受控根目录中 UUID 命名批次子目录内 `.tmp-*.epub` 与实例标记同目录 `instance-token-*.tmp`，要求受控目录非符号链接、目标为普通非符号链接文件且修改时间早于 cutoff；拒绝/跳过符号链接、非 UUID 批次目录、非普通文件、非匹配命名与目录；不递归、不跟随符号链接；候选 ID 由受控相对位置确定性派生，按 mtime 升序与候选 ID 排序后截取 `batch-size`；dry-run 只读。删除前重新校验候选 ID 与 scope/相对位置一致、目录与普通文件属性及修改时间，文件已不存在视为幂等成功，非法/篡改/越界/非匹配/I/O 失败返回 false。
- 清理编排与审计：`OperationsCleanupService` 在终态 artifact 后追加 `tempFiles` 类别，dry-run 统计/列出候选不删除文件；apply 逐项重校验删除，单项 false 或异常计入该类别 `failedCount` 与总 `failures` 且不中断其他候选；`CleanupRunReport` 增加 `tempFiles`。`JdbcCleanupAuditStore` 扩展为 22 列读写（`findLatest()` 汇总纳入 `temp_file_candidates`/`temp_file_affected`）。迁移 `V11__cleanup_temp_file_audit.sql` 为 `cleanup_run` 增加两列（先 `DEFAULT 0` 兼容既有行后再移除默认值），重建非负、受影响不超过候选、dry-run 受影响为 0 三个 CHECK，补充表/列中文注释；V1–V10 保持不变。响应、审计与日志仅含计数、不透明 UUID、模式/类别/错误类名，不含路径、文件名、邮箱、令牌或正文。`OperationsController` 两个清理端点 Swagger 描述同步为数据、artifact 与受控临时文件；无新增路径、错误码或 schema。
- 文档与 OpenAPI：同步 docs/02（新增 7.7 候选实现段并修正过时表述）、03（operations 模块与 `TempFileCleanupStore` 依赖）、05（V11 与 `cleanup_run` 22 列/CHECK/注释）、06（七类清理与临时文件安全规则）、10（新增 §17 阶段 7.7 范围）、11、12、13、14（7.7 测试段）、15、16（新增 §10.11 覆盖表）、17、`README.md`、`DEVELOPMENT.md` 与 OpenAPI 快照（仍为 8 标签/37 路径/44 操作/78 schema，仅 `tempFiles` 属性与描述变化）；前端按用户要求未修改。

**测试与验证：**

- 定向：`OperationsCleanupPropertiesTest`（3 项，含 temp-files 默认/边界/非法）、`FilesystemTempFileCleanupStoreTest`（2 项）、`CleanupIntegrationTest`（3 项，新增临时文件 dry-run/apply/截断/保护/脱敏场景）、`DatabaseMigrationIntegrationTest`（13 项，覆盖 V1–V11 与 `cleanup_run` 22 列/CHECK/中文注释）与 `OpenApiIntegrationTest`（3 项）全部通过；OpenAPI 快照已用 `-Dopenapi.updateSnapshot=true` 刷新后再跑一致性校验。
- 全量验证：`cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 308, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（总耗时 `23.217 s`，完成时间 `2026-12-29T23:05:50+08:00`）；较阶段 7.6（305 项）净增 3 项（`FilesystemTempFileCleanupStoreTest` 2 项及 `CleanupIntegrationTest` 新增 1 项；既有属性/迁移/OpenAPI 用例在既有方法内扩展断言未增项）。覆盖既有全部单测/集成测试、ArchUnit、OpenAPI、EPUBCheck 5.4.0、本地 GreenMail SMTP sink、V1–V11 迁移断言与本阶段新增测试。
- `git diff --check` 通过无空白错误；对改动及新增文件执行敏感词/路径泄漏扫描（排除本地 `.env` 与测试占位值），确认未引入真实凭据、本地 `.env`、私钥、生产令牌或临时文件绝对路径输出。

**未验证或阻塞：**

- 本机无 Docker：Compose 构建/启动、容器卷权限与容量变化、独立 PostgreSQL 容器执行 `V11` 升级未执行；测试仅在 macOS arm64 嵌入式 PostgreSQL 17.12.0 与 JUnit 临时目录运行。
- 未执行真实 NAS 磁盘压力/空间不足、并发构建写入或崩溃遗留临时文件竞争、真实 `pg_dump` 备份/恢复演练与独立日志审查；清理仅识别受控两类命名，不匹配命名的历史遗留文件不在自动清理范围。
- 阶段 7 其余未完成项：运维前端页面、最近备份时间/过期可见性数据来源；远端开发数据库为 PostgreSQL 16.3，已有 V1–V3，未应用 V4–V11；原版 V-01 至 V-10 仍全部 TBD。

**TBD/ADR 变化：** 无新增 ADR；V-01 至 V-10 无变化。`operations.cleanup.retention.temp-files` 默认 1d、受控临时文件识别范围、确定性候选 ID 派生与跳过特殊文件策略均为本项目候选决策，原版临时文件保留期与清理语义未验证。

**下一阶段入口条件：** 用户检查并提交本阶段未提交改动；继续阶段 7 其余薄片（运维前端页面或最近备份时间可见性）前需确认候选范围与验收证据；阶段 8 前需确认真实 NAS/容器环境并补真实备份恢复、进程重启/misfire、长时间关机积压演练、真实浏览器/前端页面与真实备份副本过期处理。

### 2026-12-29 — 阶段 7.6 后端：用户隐私删除（OPS-02/OPS-03/AC-11/SEC-01/SEC-04）

**完成内容：**

- 预检与显式确认 API：`OperationsController` 新增受全局会话保护的只读 `GET /api/v1/operations/privacy/deletion-preview`（无需 CSRF，仅返回当前用户登录令牌/会话/订阅与分组/过滤规则/收藏/投递计划/批次/条目快照/尝试/自动调度记录/积压释放审计、将解除的跨用户重发关联与 artifact 文件计数，不含邮箱/姓名/正文/令牌/路径，不修改数据或文件）与受会话+CSRF 保护的 `POST /api/v1/operations/privacy/delete`（请求体 `DeleteMyPersonalDataRequest` 必须显式 `confirmDelete=true`，缺失/`false`/`null` 返回 409 `PRIVACY_DELETION_CONFIRMATION_REQUIRED` 且不修改数据）；新增 `PrivacyDeletionPreview`/`PrivacyDeletionReport`/`DeleteMyPersonalDataRequest`（字段/@Schema 中文说明齐全）。
- 编排、锁顺序与拒绝语义：`UserPrivacyDeletionService.deleteForUser` 在单事务内先调用 `DeliveryPrivacyDeletionStore.lockAndSummarize`（`JdbcDeliveryPrivacyDeletionStore` 按 `delivery_plan`→`delivery_batch` 行 `FOR UPDATE` 锁并统计），存在 `BUILDING`/`SENDING` 批次返回 409 `PRIVACY_DELETION_IN_PROGRESS` 且不改数据；随后通过 `UserAccountStore.lockActiveById`（`AppUserRepository.findByIdForUpdate`，仅 `ACTIVE` 返回 true）悲观锁定当前用户并串行化同一用户并发删除，重复/已停用账号返回 401 `UNAUTHENTICATED`；非 `ACTIVE` 用户不进入删除。
- artifact 只读预检与保守失败语义：`EpubArtifactStore.isDeletable`/`FilesystemEpubArtifactStore.isDeletable` 复用越界路径/符号链接/目录/可读性检查；删除前先对全部受控位置只读预检，任一不可安全删除返回 409 `PRIVACY_DELETION_ARTIFACT_FAILED` 且不改数据库或文件；全部通过后才逐个 `deleteIfPresent` 并执行数据库删除；若预检后在极端删除 I/O 失败，数据库事务回滚但此前已删除文件不会自动恢复（需人工排查，文档已明确）。
- 显式依赖顺序清理与跨用户关联：按 `filter_rule`→`favorite`→`subscription`→`user_feed_group`→投递数据→`login_token`→`user_session` 显式删除（不使用数据库级联删除），新增 identity/subscription/library application 端口计数/删除实现；`JdbcDeliveryPrivacyDeletionStore.deleteAllForUser` 先 `UPDATE` 解除其他用户批次指向当前用户批次的 `resent_from_batch_id` 并记录解除数量、清空本人批次间重发引用，再删 `delivery_schedule_run`（`user_id` 为本人或 `batch_id` 引用本人批次）、`delivery_backlog_release`（`user_id` 或 `actor_user_id` 为本人）、`delivery_attempt`、`delivery_batch_item`、`delivery_batch`、`delivery_plan`。
- 账号墓碑化与共享数据保护：`app_user` 不物理删除，而是不可逆匿名停用墓碑（清空 `display_name`、`email_normalized` 改为 `deleted+<uuid>@deleted.invalid`、状态 `DISABLED`、保留 UUID 行以维持 `delivery_safety_state`/`delivery_safety_event`/`cleanup_run`/`delivery_backlog_release` 等实例级审计的 NO ACTION 外键）；共享 `feed_source`/`feed_entry`/`article_content` 与其他用户数据保持不变；当前会话随删除失效，原邮箱再次请求 magic link 仍按既有允许邮箱语义返回统一 202 且不创建令牌/不恢复旧账号。
- 迁移与脱敏审计：新增 `V10__privacy_deletion_audit.sql` 新建 `app.privacy_deletion_audit`（17 列：`id`、`user_id` 唯一 NO ACTION 外键、`deleted_at` 与 14 个非负 `INT` 计数含 `delivery_resend_links_unlinked`；CHECK `ck_privacy_deletion_audit_counts`、唯一键 `uq_privacy_deletion_audit_user`、索引 `idx_privacy_deletion_audit_deleted_at (deleted_at DESC)`、表/列中文注释）；`JdbcPrivacyDeletionAuditStore` 在删除同一事务内写入仅含用户 UUID、删除时间与计数的记录；响应、日志与审计均不含邮箱、姓名、正文、令牌或路径。
- 文档与 OpenAPI：同步 docs/02、03、05（`privacy_deletion_audit` 17 列与 §6 删除语义）、06（两个端点/错误码/schema 与计数）、10（新增 §16 阶段 7.6 范围）、11、12、13、14、15、16（新增 10.10 覆盖节）、17、`README.md`、`DEVELOPMENT.md`、OpenAPI 快照（8 标签/37 路径/44 操作/78 schema）；前端按用户要求未修改。

**测试与验证：**

- 定向：`PrivacyDeletionIntegrationTest`（3 项）、`OpenApiIntegrationTest`（3 项）、`DatabaseMigrationIntegrationTest`（13 项，覆盖 `V1`–`V10` 与 `privacy_deletion_audit` 17 列/唯一键/非负 CHECK/中文注释/NO ACTION 外键/索引）与 `FilesystemEpubArtifactStoreTest`（4 项，含 `isDeletable`）共 23 项通过（`./mvnw -B -Dtest=... test`）。
- 全量验证：`cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 305, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（总耗时 `23.551 s`，完成时间 `2026-12-29T22:55:26+08:00`）；较阶段 7.5（300 项）净增 5 项（`PrivacyDeletionIntegrationTest` 3 项及 `FilesystemEpubArtifactStoreTest`/`DatabaseMigrationIntegrationTest` 扩展用例与断言）。覆盖既有全部单测/集成测试、ArchUnit、OpenAPI、EPUBCheck 5.4.0、本地 GreenMail SMTP sink、`V1`–`V10` 迁移与本阶段新增测试。
- `git diff --check` 通过无空白错误；对改动及新增文件执行敏感词/凭据扫描（排除既有文档说明与测试占位值），确认未引入真实凭据、本地 `.env`、私钥或生产令牌。

**未验证或阻塞：**

- 本机无 Docker：Compose 构建/启动、容器卷权限与容量变化、独立 PostgreSQL 容器执行 `V10` 升级未执行；测试仅在 macOS arm64 嵌入式 PostgreSQL 17.12.0 运行。
- 未在真实浏览器/前端检查隐私删除交互（前端按用户要求未修改）；未执行独立日志审查、真实外部 SMTP/TLS、Kindle 实机投递与真实多实例并发删除压力。
- 未执行真实备份恢复演练与历史数据库/文件备份副本中个人数据的过期清理；在线隐私删除不影响既有备份副本，需按备份保留/轮换策略处理。
- 阶段 7 其余未完成项：运维前端页面、旧临时文件（抓取临时目录）清理、最近备份时间/过期可见性数据来源；远端开发数据库为 PostgreSQL 16.3，已有 V1–V3，未应用 V4–V10；原版 V-01 至 V-10 仍全部 TBD。

**TBD/ADR 变化：** 无新增 ADR；V-01 至 V-10 无变化。隐私删除 API/错误码、`delivery_backlog_release` 按 `user_id OR actor_user_id` 删除、`delivery_schedule_run` 同用户归属与跨用户兜底、`app_user` 匿名停用墓碑化、artifact 预检与极端删除中 I/O 失败语义均为本项目候选决策，原版账户关闭与历史备份保留策略未验证。

**下一阶段入口条件：** 用户检查并提交本阶段未提交改动；继续阶段 7 其余薄片（旧临时文件清理、运维前端页面或最近备份时间可见性）前需确认候选范围与验收证据；阶段 8 前需确认真实 NAS/容器环境并补真实备份恢复、进程重启/misfire、长时间关机积压演练、真实浏览器/前端页面与真实备份副本过期处理。

### 2026-12-29 — 阶段 7.5 后端：跨窗口积压限速与人工释放（AC-11/OPS-02/AC-08/SEC-01/SEC-04）

**完成内容：**

- 配置与窗口计数：`DeliveryAutomationProperties` 新增 `delivery.automation.max-backlog-windows`（`DELIVERY_AUTOMATION_MAX_BACKLOG_WINDOWS`，默认 `3`，范围 `1`–`365`，启动校验），`application.yaml` 与 `.env.example` 同步；`DeliveryWindowPolicy.countDueWindows(windowEnd, localTime, zone, now)` 按计划时区统计从原窗口终点起已到期的连续未处理窗口数（`DAILY_V1` 按本地日期边界差 O(1) 计算，不跳过或改写窗口）。
- 自动调度挂起与恢复：`DeliveryAutomationService.processPlanWindow` 在事务内锁计划行后，到期窗口数超过阈值且当前窗口终点未被 `backlog_released_through` 覆盖时调用 `DeliveryPlanStore.markBacklogHold` 写入 `backlog_hold_since` 并保留原窗口游标，不创建批次、不写 `delivery_schedule_run`、不跳过；本轮继续执行有界构建/可选自动发送。已挂起计划由 `findDueSchedules` 排除，不占后续扫描配额也不重复写日志；新挂起日志包含 `decision=BACKLOG_HOLD`/`pendingWindows`/`maxBacklogWindows`，运行摘要与 `DeliveryAutomationRunResult`（9 字段，保留旧 8 参兼容构造器）增加 `heldBacklogPlans`，日志不含邮箱/正文/路径。
- 持久化（迁移 `V9`）：`V9__delivery_backlog_hold_and_release.sql` 为 `app.delivery_plan` 增加可空 `backlog_hold_since`/`backlog_released_through` 与 CHECK `ck_delivery_plan_backlog_state`（任一非空时须 `enabled = true AND next_window_end IS NOT NULL`），新建 `app.delivery_backlog_release` 审计表（7 列：`id`/`user_id`/`plan_version`/`released_through`/`pending_windows`/`actor_user_id`/`released_at`；CHECK `plan_version > 0`/`pending_windows > 0`；两个用户外键保持 NO ACTION；索引 `(user_id, released_at DESC)`；表/列中文注释）。
- 计划保存与推进语义：`JdbcDeliveryPlanStore.upsert` 在 `enabled=true` 且调度规则未变时保留游标与积压挂起/释放状态（仅改邮箱不能绕过人工确认），规则变化/禁用/重新启用时清空；`advanceSchedule` 在推进后的新窗口终点晚于 `backlog_released_through` 时清除该水位；`findDueSchedules` 排除已挂起计划。
- 人工释放与 API：新增 `DeliveryBacklogReleaseStore`/`JdbcDeliveryBacklogReleaseStore`、`DeliveryBacklogStatus` 与 `DeliveryBacklogService`；`OperationsController` 新增受全局会话保护的只读 `GET /api/v1/operations/delivery-backlog`（无 CSRF）与受会话+CSRF 保护的 `POST /api/v1/operations/delivery-backlog/release`（`{"confirmBacklogReviewed": boolean}`）；未确认（缺失/`false`/`null`）先返回 409 `DELIVERY_BACKLOG_CONFIRMATION_REQUIRED`，未配置计划 404 `DELIVERY_PLAN_NOT_FOUND`，未处于挂起时幂等 200 不写审计；实际释放事务内锁计划、写 `backlog_released_through=now`、清 `backlog_hold_since`、追加审计并返回脱敏摘要；释放不解除实例级安全门控、不发送/重发任何批次，后续仍按原窗口逐轮逐窗口补处理。模型字段全部带 `@Schema` 中文说明，契约快照更新为 8 标签/35 路径/42 操作/75 schema。
- 文档同步：docs/02、03、05、06、10、11、12、13、14、15、16（新增 10.9 覆盖节）、17、`README.md`、`DEVELOPMENT.md`、OpenAPI 快照与 `.env.example`；前端按用户要求未修改。

**测试与验证：**

- 定向：`DeliveryAutomationPropertiesTest`（5 项）、`DeliveryWindowPolicyTest`（8 项）、`DatabaseMigrationIntegrationTest`（12 项，覆盖 `V1`–`V9` 与 `delivery_backlog_release` 7 列/CHECK/中文注释/NO ACTION 外键/索引及 `delivery_plan` 积压状态 CHECK）、`DeliveryBacklogIntegrationTest`（4 项）与 `OpenApiIntegrationTest`（3 项）共 32 项通过（`./mvnw -B -Dtest=... test`）；同时运行 `DeliveryAutomationIntegrationTest` 保持通过。
- 全量验证：`cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 300, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（总耗时 `22.831 s`，完成时间 `2026-12-29T22:37:26+08:00`）；较阶段 7.4（293 项）净增 7 项（`DeliveryBacklogIntegrationTest` 4 项，其余为 `DeliveryAutomationPropertiesTest`/`DeliveryWindowPolicyTest`/`DatabaseMigrationIntegrationTest` 的扩展断言与用例）。覆盖既有全部单测/集成测试、ArchUnit、OpenAPI、EPUBCheck 5.4.0、本地 GreenMail SMTP sink、`V1`–`V9` 迁移与本阶段新增测试。
- `git diff --check` 通过无空白错误；对改动执行敏感词/内部值扫描（排除既有 OpenAPI 测试断言与文档说明），确认未引入真实凭据、本地 `.env` 或测试会话值。

**未验证或阻塞：**

- 本机无 Docker：Compose 构建/启动、容器卷权限与容量变化、独立 PostgreSQL 容器执行 `V9` 升级与故障注入未执行；测试仅在 macOS arm64 嵌入式 PostgreSQL 17.12.0 运行。
- 未执行真实长时间关机/跨多日积压与人工释放、真实进程重启/崩溃、Quartz misfire 实测、多实例集群或数据库短暂不可用；释放后逐窗口补处理仅由同一 `now` 的集成测试覆盖。
- 未在真实浏览器/前端检查积压状态与释放交互（前端按用户要求未修改）；未执行独立日志审查、真实外部 SMTP/TLS 与 Kindle 实机投递。
- 阶段 7 其余未完成项：运维前端页面、旧临时文件（抓取临时目录）清理与用户隐私删除、最近备份时间/过期可见性数据来源；远端开发数据库为 PostgreSQL 16.3，已有 V1–V3，未应用 V4–V9；原版 V-01 至 V-10 仍全部 TBD。

**TBD/ADR 变化：** 无新增 ADR；V-01 至 V-10 无变化。`max-backlog-windows` 默认 3、积压挂起/释放 API、错误码 `DELIVERY_BACKLOG_CONFIRMATION_REQUIRED` 与释放水位语义均为本项目候选默认值，原版积压限速与人工释放交互未验证。

**下一阶段入口条件：** 用户检查并提交本阶段未提交改动；继续阶段 7 后续（旧临时文件/隐私删除清理或运维前端页面）前需确认候选范围与验收证据；阶段 8 前需确认真实 NAS/容器环境并补真实备份恢复、进程重启/misfire、长时间关机积压演练与前端页面。

### 2026-12-28 — 阶段 7.4 后端：运维状态与指标摘要（OPS-04/AC-11/SEC-04）

**完成内容：**

- 运维状态聚合：`OperationsStatusService.statusForUser(userId)` 只读汇总 `OperationsStatus`（`observedAt`、`scheduler`、`automation`、`feeds`、`content`、`deliverySafety`、`mail`、`storage`、`latestCleanup`）；复用 `DeliverySafetyService.statusForUser` 返回实例门控与当前会话用户批次计数（按用户隔离）；不抓取外网、不发送邮件、不执行清理、不修改门控或业务状态。
- 模块端口扩展：`catalog.application.FeedSourcePollStore.statusSummary(now)` 由 `JdbcFeedSourcePollStore` 单条 SQL 统计源总数、`ACTIVE`/`DISABLED`/`INVALID`、`IDLE`/`POLLING`/`RETRY_WAIT`、`failure_count > 0` 来源数及 `POLLING` 且租约过期/缺失数；`content.application.ArticleContentStore.statusSummary(now)` 由 `JdbcArticleContentStore` 统计各正文状态与 `FETCHING` 过期/缺失租约数；`operations.application.CleanupAuditStore.findLatest()` 由 `JdbcCleanupAuditStore` 只读最新 `cleanup_run` 并汇总候选/受影响总数（无记录为空）。
- 调度器与存储探测：`operations.application.SchedulerStatusReader`/`SchedulerStatus` 由 `operations.adapter.scheduler.QuartzSchedulerStatusReader` 查询 Quartz `Scheduler` 是否已启动、未关闭且非 standby、已注册作业/触发器数及最早 `nextFireTime`，异常或缺失时降级 `running=false`/零计数并只记录异常类名；`operations.application.StorageStatusReader`/`StorageStatusSummary`/`StorageVolumeStatus` 由 `operations.adapter.storage.FileStoreStorageStatusReader` 通过 `Files.getFileStore` 只读探测 `delivery.artifact-directory` 与 `java.io.tmpdir` 所在卷，目标不存在时沿父目录查找、不创建目录、不返回路径，读取失败返回 `available=false`/0。
- SMTP 配置存在性：`mail.application.MailConfigurationStatus`/`MailConfigurationStatusProvider` 由 `SmtpMailConfigurationStatusProvider` 仅判断 `JavaMailSenderImpl.host` 非空且 `app.mail-from-address` 非默认占位 `no-reply@example.invalid`，只返回布尔值，不读取/返回主机、用户名、密码或发件地址，不发起真实连接。
- API/OpenAPI 与文档：`OperationsController` 新增带完整 `@Operation` 中文说明的只读 `GET /api/v1/operations/status`（受全局会话保护、不需要 CSRF），新增模型全部字段具备 `@Schema` 说明；契约快照更新为 8 标签/33 路径/40 操作/73 schema；无新配置、无新迁移（`V1`–`V8` 不变）。同步 docs/02、03、05、06、10、11、12、13、14、15、16（新增 10.8 覆盖节）、17、`README.md`、`DEVELOPMENT.md`。

**测试与验证：**

- 定向：`OperationsStatusIntegrationTest`（2 项）、`QuartzSchedulerStatusReaderTest`（2 项）、`SmtpMailConfigurationStatusProviderTest`（2 项）与 `OpenApiIntegrationTest`（3 项）共 9 项通过（`./mvnw -B -Dtest=... test`）。
- 全量验证：`cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 293, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（总耗时 `22.508 s`，完成时间 `2026-12-28T21:18:11+08:00`）；较阶段 7.3（287 项）净增 6 项（`OperationsStatusIntegrationTest` 2、`QuartzSchedulerStatusReaderTest` 2、`SmtpMailConfigurationStatusProviderTest` 2；`OpenApiIntegrationTest` 在既有方法内扩展断言未增项）。覆盖既有全部单测/集成测试、ArchUnit、OpenAPI、EPUBCheck 5.4.0、本地 GreenMail SMTP sink、`V1`–`V8` 迁移断言与本阶段新增测试。

**未验证或阻塞：**

- 本机无 Docker：Compose 构建/启动、容器卷容量/权限、独立 PostgreSQL 容器与故障注入未执行；未在真实浏览器/前端页面验证运维状态展示（前端按用户要求未修改）。
- 未执行真实 Quartz standby/关闭运行态切换、真实 NAS 磁盘不足/临时目录容量变化、数据库短暂不可用或真实进程重启/崩溃；调度器与存储降级仅由单元测试与临时目录模拟覆盖。
- 未执行真实备份/恢复演练与独立日志审查；最近备份时间/备份是否过期仍无持久数据来源，当前状态摘要不包含且不伪造该字段。
- 阶段 7 其余未完成项：跨窗口积压限速/人工释放策略、旧临时文件（抓取临时目录）清理与用户隐私删除；远端开发数据库为 PostgreSQL 16.3，已有 V1–V3，未应用 V4–V8；真实外部 SMTP/Kindle 实机与浏览器验证未执行；原版 V-01 至 V-10 仍全部 TBD。

**TBD/ADR 变化：** 无新增 ADR；V-01 至 V-10 无变化。运维状态摘要字段与容量/调度器降级策略为本项目候选实现，原版监控面板/提示阈值未验证。

**下一阶段入口条件：** 用户检查并提交本阶段未提交改动；进入阶段 7 后续（跨窗口积压节流/人工释放或旧临时文件/隐私删除清理）前需确认其候选默认值/验收证据；阶段 8 前需确认真实 NAS/容器环境并补真实备份恢复、进程重启/故障注入与前端页面。

### 2026-12-28 — 阶段 7.3 后端：数据与 EPUB artifact 清理 dry-run / 保留策略（OPS-03）

**完成内容：**

- 配置：新增 `OperationsCleanupProperties` 绑定 `operations.cleanup.*` 并接入 `AppConfiguration`、`application.yaml`（`OPERATIONS_CLEANUP_*`）、`.env.example` 与 `compose.yaml`：`enabled=false`、`schedule-interval=24h`（1h–7d）、`initial-delay=1m`（0–1h）、`batch-size=100`（1–1000），六类独立保留期 `login-tokens`/`sessions`/`poll-runs` 30d、`article-contents` 180d、`feed-entries` 365d、`artifacts` 90d，范围均 1h–3650d，启动时校验。`PostgresIntegrationTest` 覆盖 `operations.cleanup.enabled=false`。
- 迁移：新增 `V8__cleanup_retention_and_audit.sql`，为 `delivery_batch` 增加可空 `artifact_purged_at` 与 `ck_delivery_batch_artifact_purged`（仅 `SENT`/`PARTIAL`/`FAILED`/`CANCELLED` 终态且 `artifact_location IS NULL`），新建 `app.cleanup_run` 审计表（20 列、模式/触发/计数/操作者/周期 dry-run CHECK、`actor_user_id` NO ACTION 外键、`idx_cleanup_run_started_at` 索引与全部表/列中文注释）。
- 清理端口与实现：`LoginTokenStore`/`SessionStore`/`PollRunStore` 增加过期/已完成计数、候选查询与按批删除；`ArticleContentStore`/`FeedEntryStore` 增加带收藏、任何状态 `delivery_batch_item` 引用、非终态正文保护条件的候选统计/查询与事务内清理（正文清空载荷置 `UNAVAILABLE`/`CONTENT_RETENTION_EXPIRED` 并清 `feed_entry.content_hash`；条目锁行后先删 `article_content` 再删 `feed_entry`）；`DeliveryBatchStore` 增加终态 artifact 候选查询与条件 `markArtifactPurged`（清 `artifact_location`、写 `artifact_purged_at`）；`EpubArtifactStore`/`FilesystemEpubArtifactStore` 增加幂等 `deleteIfPresent`（非法/越界/绝对/符号链接/目录/I/O 失败返回 false，缺失视为成功）。
- 运维编排与调度：`OperationsCleanupService` 实现 `dryRunManual`/`dryRunScheduled`/`applyManual`，逐类别隔离异常并写审计；`JdbcCleanupAuditStore` 写入 `app.cleanup_run`；`CleanupScheduleConfiguration` 默认不注册，仅在 `operations.cleanup.enabled=true` 时注册持久化 Quartz `operations/cleanup-job`/`cleanup-trigger`（组 `operations`、`NEXT_WITH_REMAINING_COUNT`）；`CleanupJob` 带 `@DisallowConcurrentExecution` 且只做 dry-run；`OperationsController` 新增受认证/CSRF 保护的 `POST /api/v1/operations/cleanup/dry-run` 与 `POST /api/v1/operations/cleanup/apply`（`CleanupApplyRequest` 必须 `confirmApply=true`，否则 409 `CLEANUP_CONFIRMATION_REQUIRED`），为新增请求/响应模型补齐 Swagger 注解并刷新契约快照（8 标签/32 路径/39 操作/64 schema）。
- 文档：同步 docs/02、03、05、06、10、11、12、13、14、15、16、17、`README.md`、`DEVELOPMENT.md`、`.env.example`、`compose.yaml`；`docs/16` 新增 10.7 阶段 7.3 覆盖节（OPS-03/SEC-01/SEC-04/AC-11/AC-12）。

**测试与验证：**

- 定向：`OperationsCleanupPropertiesTest`（3 项）、`CleanupScheduleConfigurationTest`（2 项）、`CleanupIntegrationTest`（2 项）、`CleanupQuartzSchedulingIntegrationTest`（1 项）、`FilesystemEpubArtifactStoreTest`（3 项）均通过。
- 全量验证：`cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 287, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（总耗时 `23.091 s`，完成时间 `2026-12-28T21:06:17+08:00`）；覆盖既有全部单测/集成测试、ArchUnit、OpenAPI、EPUBCheck 5.4.0、本地 GreenMail SMTP sink、`V1`–`V8` 迁移断言与本阶段新增/扩展测试（277 → 287，净增 10 项：`OperationsCleanupPropertiesTest` 3、`CleanupScheduleConfigurationTest` 2、`CleanupIntegrationTest` 2、`CleanupQuartzSchedulingIntegrationTest` 1、`FilesystemEpubArtifactStoreTest` 扩展 1、`DatabaseMigrationIntegrationTest` 扩展 1；`QuartzSchedulingIntegrationTest` 与 `OpenApiIntegrationTest` 在既有测试方法内扩展断言未增项）。

**未验证或阻塞：**

- 本机无 Docker：Compose 构建/启动、容器网络、卷权限、独立 PostgreSQL/容器验证与 `OPERATIONS_CLEANUP_*` 注入未执行。
- 未执行真实大规模数据量下的清理查询计划/锁等待、NAS 归档卷磁盘压力、旧临时文件清理（抓取临时目录）与用户隐私删除演练；未做独立日志审计。
- 未执行真实进程重启/崩溃、Quartz misfire 实测、真实备份/恢复演练、多实例集群、数据库短暂不可用；阶段 7.3 仅用嵌入式 PostgreSQL 17.12.0 与临时 artifact 目录模拟。
- 阶段 7 其余未完成项：跨窗口积压限速/人工释放、运维状态/指标面板；前端按用户要求未修改，阶段 2–7.3 页面未接入；远端开发数据库为 PostgreSQL 16.3，已有 V1–V3，未应用 V4–V8；真实外部 SMTP/Kindle 实机与浏览器验证未执行；原版 V-01 至 V-10 仍全部 TBD。

**TBD/ADR 变化：** 无新增 ADR；V-01 至 V-10 无变化。`operations.cleanup.*` 默认值与清理规则仍为本项目候选实现，原版保留期/清理语义未验证。

**下一阶段入口条件：** 用户检查并提交本阶段未提交改动；进入阶段 7 后续（积压节流/人工释放或运维状态/指标面板）前需确认其候选默认值/验收证据；阶段 8 前需确认真实 NAS/容器环境并补真实备份恢复、进程重启/故障注入验证与前端页面。


### 2026-12-28 — 阶段 7.2 后端：恢复作业、备份恢复安全门控与运维 API

**完成内容：**

- **配置**：新增 `DeliverySafetyProperties`（`delivery.safety.instance-marker-file`，默认 `data/runtime/instance-token`，非空/≤1024 字符/不含 NUL）与 `OperationsRecoveryProperties`（`operations.recovery.enabled` 默认 `true`、`schedule-interval` 默认 `5m` 10s–24h、`initial-delay` 默认 `30s` 0–1h、`batch-size` 默认 `100` 1–1000）接入 `AppConfiguration`、`application.yaml`、`.env.example` 与 `compose.yaml`（marker 位于 `app_data` 卷 `/var/lib/open-kindle-rss/runtime/instance-token`，注入 `OPERATIONS_RECOVERY_*`）。
- **数据库迁移 `V7__delivery_safety_gate_and_runtime_instance.sql`**：`app.runtime_instance_state`（`id=1` 单例、数据库随机实例令牌 `UUID`）、`app.delivery_safety_state`（`id=1` 单例、默认暂停 `INITIAL_SAFE_DEFAULT`，暂停原因/暂停时间/最近恢复时间与操作者约束，`last_resumed_by_user_id` NO ACTION 外键）、`app.delivery_safety_event`（`INITIAL_PAUSED`/`BACKUP_RESTORE_DETECTED`/`MANUAL_PAUSE`/`MANUAL_RESUME` 事件、操作者 NO ACTION 外键、暂停原因、`UNCERTAIN`/`SENDING` 全局计数快照、`(occurred_at DESC)` 索引、互斥 CHECK），迁移插入默认暂停单例行与初始 `INITIAL_PAUSED` 事件；三表与全部列带中文 `COMMENT`。
- **安全门控与审计**：`DeliverySafetyService` 持久化实例级门控，事务内锁门控行更新状态并追加审计事件与当时全局 `UNCERTAIN`/`SENDING` 计数快照；暂停/恢复幂等，人工暂停/恢复记录操作者用户 ID，系统事件不记录操作者；暂停只阻断自动计划扫描、自动构建与自动发送（`DeliveryAutomationService` 先检查 `isAutomationPaused()`，暂停时记录 `AUTO_DELIVERY_PAUSED` 并返回空结果），手动批次/发送端点不受影响。
- **疑似备份恢复检测**：`verifyInstanceMarker()` 在数据库无令牌时初始化随机 UUID 并原子写入本地标记文件；数据库与文件令牌一致返回 `MATCHED` 不轮换；文件缺失/损坏/非法或令牌不一致判定 `BACKUP_RESTORE_SUSPECTED`，暂停门控（`BACKUP_RESTORE_SUSPECTED`）、写入 `BACKUP_RESTORE_DETECTED` 审计与积压快照、轮换数据库令牌并原子重写本地文件；日志不输出令牌、邮箱、正文或 secret。
- **恢复作业与启动恢复**：`RecoveryService.run(now)` 通过 application 端口统计过期/缺失 `POLLING` 源、`FETCHING` 正文与 `BUILDING` 批次（仅报告，不改写状态），按 `batch-size` 上限跨用户查询过期/缺失租约 `SENDING` 批次并逐个调用既有 `DeliveryBatchStore.reconcileStaleSending` 将当前 `SENDING` 尝试转 `UNKNOWN`（`SMTP_RESULT_UNKNOWN`）、批次转 `UNCERTAIN` 并清租约，不调用 `MailSender`、不自动重发 `UNCERTAIN` 或终态批次，单个扫描/批次异常隔离并计入 `failures`；`RecoveryScheduleConfiguration` 在默认启用的 `operations.recovery.enabled=true` 下注册持久化 Quartz 作业 `operations/recovery-job` 与固定间隔触发器 `operations/recovery-trigger`（`NEXT_WITH_REMAINING_COUNT`、`RecoveryJob` 带 `@DisallowConcurrentExecution`），显式关闭不注册；`RecoveryStartupRunner` 启动时先核对实例标记再执行一次恢复扫描，异常隔离不阻断就绪。
- **运维 API**：`OperationsController` 提供 `GET /api/v1/operations/delivery-safety`、`POST /api/v1/operations/delivery-safety/pause`、`POST /api/v1/operations/delivery-safety/resume`（请求体可选 `{"confirmBacklogReviewed":true}`）与 `POST /api/v1/operations/recovery/run`，均受全局会话与 CSRF 保护；`resume` 未显式确认返回 409 `DELIVERY_SAFETY_CONFIRMATION_REQUIRED`、存在 `SENDING` 批次返回 409 `DELIVERY_SAFETY_SENDING_IN_PROGRESS` 且状态不变；`GET` 批次计数仅统计当前用户、响应不含邮箱/正文/artifact 路径；`operations` 模块仅依赖 `delivery.application` DTO，保持 ArchUnit 边界。
- **OpenAPI 与文档**：`OperationsController` 与 `DeliverySafetyStatus`/`DeliveryBatchCounts`/`RecoveryReport`/`ResumeDeliveryAutomationRequest` 补齐注解，契约快照更新为 8 标签/30 路径/37 操作/61 schema；同步 docs/03/05/06/10/11/12/13/14/15/16/17、`README.md`、`DEVELOPMENT.md`。

**测试与验证：**

- 新增 `DeliverySafetyPropertiesTest`（2 项）、`OperationsRecoveryPropertiesTest`（3 项）、`RecoveryScheduleConfigurationTest`（3 项）、`DeliverySafetyIntegrationTest`（1 项）、`DeliverySafetyStartupIntegrationTest`（1 项，独立嵌入式 PostgreSQL 17.12.0）、`RecoveryIntegrationTest`（2 项，独立嵌入式 PostgreSQL 17.12.0）；`DatabaseMigrationIntegrationTest` 扩展至 10 项覆盖 `V7`；`QuartzSchedulingIntegrationTest` 增加 `recovery-job`/`recovery-trigger` 断言；`DeliveryAutomationAutoSendIntegrationTest` 扩展至 6 项增加暂停门控阻止自动窗口/构建/发送断言；`OpenApiIntegrationTest` 更新为 8 标签并刷新 `docs/openapi/open-kindle-rss-v1.json`。
- 全量验证：`cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 277, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（总耗时 `20.795 s`，完成时间 `2026-12-28T20:35:52+08:00`）；覆盖既有全部单测/集成测试、ArchUnit、OpenAPI、EPUBCheck 5.4.0、本地 GreenMail SMTP sink、`V1`–`V7` 迁移断言与本阶段新增/扩展测试（263 → 277，净增 14 项：12 项新测试类 + `DeliveryAutomationAutoSendIntegrationTest` 扩展 1 项 + `DatabaseMigrationIntegrationTest` 扩展 1 项；`QuartzSchedulingIntegrationTest` 与 `OpenApiIntegrationTest` 在既有测试方法内扩展断言未增项）。

**未验证或阻塞：**

- 本机无 Docker：Compose 构建/启动、容器网络、卷权限、挂载 marker 文件与独立 PostgreSQL 容器验证未执行。
- 未执行真实进程重启/崩溃、Quartz misfire 实测、真实 `pg_dump` 恢复/换 NAS/仅恢复数据库或仅恢复卷场景演练、数据库短暂不可用；自动化测试仅使用嵌入式 PostgreSQL 与模拟重启/文件变化。
- 真实外部 SMTP/TLS 与 Kindle 实机投递/设备阅读、真实公网 Feed/文章抓取、nginx/HTTPS 反向代理、浏览器 Swagger UI 与前端 E2E、远程 CI、Linux x86_64/Windows 未执行；独立日志审查未执行。
- 阶段 7 未完成项：跨窗口积压限速/人工释放、artifact 清理 dry-run 与保留策略、运维状态/指标面板；前端按用户要求未修改，阶段 2–6/7.1/7.2 页面未接入；远端开发数据库为 PostgreSQL 16.3，已有 V1–V3，未应用 V4–V7。

**TBD/ADR 变化：** 无新增 ADR；将恢复后默认暂停、疑似备份恢复检测、人工确认核查恢复与有界保守核对语义作为本项目候选默认值记录在 docs/10/12/13；原版 V-01 至 V-10 仍全部 TBD。

**下一阶段入口条件：** 阶段 7 余下薄片（积压节流/人工释放、artifact 清理 dry-run 与保留策略、运维状态/指标面板）需先明确限速/保留默认值与验收证据；阶段 8 前需确认真实 NAS/容器环境、完成真实备份恢复与进程重启验证并补前端页面；进入本阶段后续前用户需检查本阶段未提交改动。

### 2026-12-27 — 阶段 7.1 后端：自动投递计划调度薄片

**完成内容：**

- **默认关闭配置与启动校验**：新增 `DeliveryAutomationProperties`（`delivery.automation.*`，环境变量 `DELIVERY_AUTOMATION_*`）并注册到 `AppConfiguration`；默认 `enabled=false`、`auto-send-enabled=false`，`schedule-interval=1m`（10s–24h）、`initial-delay=30s`（0–1h）、`plan-batch-size=20`（1–500）、`build-batch-size=10`（1–100）、`send-batch-size=5`（1–100）；`auto-send-enabled=true` 要求 `enabled=true`。关闭时手动投递/发送 API 行为不变，前端与公开 API 未改。
- **持久窗口游标与处理记录（迁移 `V6`）**：`V6__delivery_schedule_cursor_and_run.sql` 在 `app.delivery_plan` 增加可空 `next_window_start`/`next_window_end`（CHECK 同时为空或同时存在且有效区间）及部分索引 `idx_delivery_plan_due_schedule`；新增 `app.delivery_schedule_run` 记录 `BATCH_CREATED`/`BATCH_EXISTING`/`WINDOW_EMPTY`、关联批次与处理时间，含唯一键 `(user_id, plan_version, window_start, window_end)`、索引、两个 NO ACTION 外键与全部中文注释，不使用数据库级联删除。`JdbcDeliveryPlanStore` 增加 `lockByUserId`、`findDueSchedules`、`initializeSchedule`、`advanceSchedule`；保存计划时首次启用/重新启用/时区/本地时间/策略变化重新计算下一窗口，已启用计划其他编辑保留游标，禁用清空游标并继续递增 `plan_version`；已存在但无游标的启用计划首次自动扫描初始化到下一个本地日边界，不回填历史窗口。
- **Quartz 作业与配置**：`DeliveryScheduleConfiguration` 仅在 `delivery.automation.enabled=true` 时注册持久化作业 `delivery/delivery-plan-job` 与固定间隔触发器 `delivery/delivery-plan-trigger`（`initial-delay` 后开始，misfire `NEXT_WITH_REMAINING_COUNT`）；`DeliveryPlanJob` 带 `@DisallowConcurrentExecution`，只调用 `DeliveryAutomationService.runDue()`。默认配置不登记作业或触发器。
- **调度编排与补跑语义**：`DeliveryAutomationService.run(now)` 扫描最多 `plan-batch-size` 个到期/未初始化计划；每个计划在事务内锁行，每轮最多推进一个待处理窗口：按持久化的原窗口调用 `DeliveryBatchService.createScheduledForWindow`（校验窗口符合当前策略与本地时间，复用原候选规则语义），新建或命中既有自动批次，写入 `delivery_schedule_run`，再按 `plan_version` 与窗口终点条件推进游标。空窗口也写入 `WINDOW_EMPTY` 后推进，不静默跳过；misfire/关机补跑保留原计划窗口而不改成当前日，长停机通过后续轮次逐窗口补处理（当前节流候选：每计划每轮一个窗口）。日志记录 `userId`、`planVersion`、窗口起止、计划触发/实际开始时间、`lateSeconds`、`misfireRecovery`、`decision=PRESERVE_PLANNED_WINDOW`、结果/批次 ID、错误码或异常类名，不输出邮箱、标题、正文、artifact 路径、附件字节或 secret。
- **有界自动构建与可选自动发送**：每轮窗口处理后按 `build-batch-size` 有界调用既有 `DeliveryBatchBuildService.buildNext`，保留租约/过期回收/失败清理语义；仅 `auto-send-enabled=true` 时按 `send-batch-size` 通过 `JdbcDeliveryBatchStore.findReadyScheduledForAutoSend` 查询 `SCHEDULED/READY` 批次（JOIN 当前 `enabled=true` 的计划，避免暂停计划遗留批次占满窗口），发送前再次确认计划存在且启用后调用既有 `DeliveryBatchSendService.send(userId, batchId, false)`。`UNCERTAIN`/`SENT`/`FAILED` 不自动重发或重试，并发状态变化/取消按既有 409 跳过并记录；自动发送默认关闭且自动调度本身默认关闭。
- **测试与文档**：新增 `DeliveryAutomationPropertiesTest`（4 项）、`DeliveryScheduleRunTest`（2 项）、`DeliveryScheduleConfigurationTest`（2 项）、`DeliveryAutomationDefaultIntegrationTest`（1 项）、`DeliveryAutomationIntegrationTest`（5 项）、`DeliveryAutomationAutoSendIntegrationTest`（5 项，mock `MailSender`）、`DeliveryQuartzSchedulingIntegrationTest`（1 项，独立嵌入式 PostgreSQL 17.12.0）；扩展 `DatabaseMigrationIntegrationTest` 至 9 项（`V1`–`V6`、游标列/CHECK/部分索引、新表列类型/长度/可空/表与列中文注释/outcome 与 batch CHECK/唯一键/两个 NO ACTION 外键）、`DeliveryPlanTest` 游标校验、`QuartzSchedulingIntegrationTest` 默认关闭不存在作业断言、各投递集成测试清理顺序（先删 `delivery_schedule_run`）与 `PostgresIntegrationTest` 不再覆盖 `delivery.automation.*`。同步 `.env.example`、`docs/03/04/05/09/10/12/14/15/16/17`、`README.md`、`DEVELOPMENT.md`；未修改前端与 OpenAPI 契约（无公开 API 变化）。

**验收 ID 映射：**

- AC-11（Quartz 持久化与自动计划调度自动化部分；真实重启/misfire 故障注入阻塞）：`DeliveryQuartzSchedulingIntegrationTest` 验证显式启用时持久化作业/触发器写入 `quartz.qrtz_*`；`QuartzSchedulingIntegrationTest` 验证默认关闭不注册；`DeliveryAutomationIntegrationTest` 覆盖默认关闭、补跑保留原窗口、单窗口节流、游标初始化/条件推进、暂停计划跳过、多用户隔离；`DeliveryAutomationPropertiesTest` 与 `DeliveryScheduleConfigurationTest` 覆盖配置范围/启用校验与注册条件；真实进程重启、Quartz misfire 实测、多实例与容器未执行。
- AC-07（自动构建与可选自动发送后端自动化部分；真实 SMTP/前端/原版语义未验证）：`DeliveryAutomationIntegrationTest` 验证空窗口记录、批次创建/命中与有界构建；`DeliveryAutomationAutoSendIntegrationTest` 验证自动发送默认关闭、仅显式开启时发送 `SCHEDULED/READY`（`SENT`）、`UNCERTAIN` 不重发、`FAILED` 不重试、暂停计划不发送与 `send-batch-size=1` 跨用户有界发送；mock `MailSender` 无真实外部邮件；V-06/V-07/V-08/V-10 仍 TBD。
- AC-08（同窗口幂等与 `V6` 迁移自动化部分）：`DeliveryAutomationIntegrationTest` 验证同一窗口重复扫描命中 `BATCH_EXISTING` 不重复建批；`DatabaseMigrationIntegrationTest`（9 项）覆盖 `V6` 新列/索引/表/约束/外键/注释及既有 V1–V5 迁移断言。
- OPS-02（自动发送默认关闭、暂停计划不发送、`UNCERTAIN` 不自动重发自动化部分；恢复后人工核查流程阻塞）：`DeliveryAutomationDefaultIntegrationTest` 验证默认关闭无自动作业/副作用；`DeliveryAutomationAutoSendIntegrationTest` 验证暂停计划跳过与 READY 批次不发送、`UNCERTAIN` 不重发、`FAILED` 不重试；备份恢复后自动投递默认暂停的持久机制、`RecoveryJob`、人工积压核查与真实恢复演练未实现。
- SEC-04（配置/日志脱敏自动化部分；独立日志审查未执行）：`DeliveryAutomationIntegrationTest` 捕获日志断言包含 `PRESERVE_PLANNED_WINDOW`/`misfireRecovery=true`/`lateSeconds` 且不含收件邮箱、标题、正文、artifact 路径；`DeliveryAutomationPropertiesTest` 校验启动错误不含 secret；编译/测试未访问真实外部 SMTP。

**实际执行的验证：**

- 环境：macOS arm64，`JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home`；嵌入式 PostgreSQL 17.12.0；前端未修改，未重跑前端检查。
- 定向测试（最终新增测试首次执行）：`cd open-kindle-rss-backend && JAVA_HOME=<jdk25> ./mvnw -B -Dtest=DeliveryAutomationIntegrationTest,DeliveryAutomationAutoSendIntegrationTest,QuartzSchedulingIntegrationTest,DeliveryQuartzSchedulingIntegrationTest test` → `Tests run: 12, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（含默认关闭不存在投递作业、显式启用持久化注册、日志捕获与自动发送终态保护）。
- 全量验证：`cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 263, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（总耗时 `20.317 s`，完成时间 `2026-12-27T17:21:04+08:00`）；覆盖既有全部单测/集成测试、ArchUnit、Swagger/OpenAPI、EPUBCheck 5.4.0、本地 GreenMail SMTP sink、`V1`–`V6` 迁移断言与 22 项本阶段新增/扩展测试。
- 静态检查：`git diff --check` 无输出；敏感值扫描（真实 `.env` 被忽略，仓库 diff/新增文件中无真实 secret 或测试会话值）0 命中；未修改 OpenAPI 公开契约，因此未运行快照更新。

**未验证或阻塞：**

- 本机无 Docker：Compose/容器启动、独立 PostgreSQL 容器、卷权限与 nginx/HTTPS 反向代理未执行。
- 未执行真实进程重启、Quartz misfire 实测、NAS 关机跨多日补跑、多实例集群、数据库短暂不可用与备份/恢复演练；当前补跑/空窗口/节流行为为自动化测试与候选策略，V-06/V-07/V-08/V-10 原版语义仍 TBD。
- 未连接真实外部 SMTP 或 Kindle 邮箱，未验证真实设备阅读与独立日志审查；自动发送测试仅使用 mock `MailSender`。
- 阶段 7 剩余：独立 `RecoveryJob`、备份恢复后自动投递默认暂停持久标记与人工核查流程、跨窗口积压限速/人工释放、artifact 清理 dry-run 与保留策略、运维状态/指标面板、故障注入与恢复演练；前端按用户要求未修改。

**TBD/ADR 变化：** 无新增 ADR；自动计划默认关闭、`auto-send-enabled` 依赖 `enabled`、窗口游标保留/重置规则、misfire 按原窗口逐窗口补跑、空窗口记录 `WINDOW_EMPTY`、每计划每轮一个窗口及自动发送范围均为本项目候选默认值，非原版事实；V-01 至 V-10 无变化；新增迁移 `V6`，不使用数据库级联删除、不引入微服务或消息代理。

**下一步入口条件：** 用户检查并提交本阶段改动后，可继续阶段 7 下一薄片（备份恢复后默认暂停自动投递的持久机制与人工核查、`RecoveryJob`、积压节流）或清理 dry-run/保留策略与运维状态/指标；启用自动计划前需在目标环境确认 `DELIVERY_AUTOMATION_ENABLED`、时间同步、Quartz 持久表备份与人工积压检查流程，真实 SMTP/Kindle 验收仍为阶段 6/8 阻塞项。

### 2026-12-27 — 跨阶段任务：OpenAPI 3 描述与 Swagger UI（默认关闭、文档匿名只读、控制器/模型注解与版本化契约）

**完成内容：**

- **依赖与生成方式**：后端 `pom.xml` 引入 `org.springdoc:springdoc-openapi-starter-webmvc-ui:2.10.3`（与 Spring Boot 3.5.16 兼容，不引入新基础设施），由现有 Spring MVC 控制器/DTO 生成 OpenAPI 3.1.0 描述并提供 Swagger UI；无新增数据库迁移、无数据库级联删除、前端不变。
- **默认关闭与匿名只读入口**：新增 `OpenApiProperties`（`openapi.enabled` 默认 `false`，对应 `OPENAPI_ENABLED`；`openapi.api-docs-path` 默认 `/api/v1/openapi`，`OPENAPI_API_DOCS_PATH`；`openapi.swagger-ui-path` 默认 `/api/v1/swagger-ui.html`，`OPENAPI_SWAGGER_UI_PATH`）并注册到 `AppConfiguration`；`application.yaml` 让 `springdoc.api-docs.*`/`springdoc.swagger-ui.*` 仅引用 `openapi.*`。关闭时 OpenAPI/Swagger 入口均不挂载并返回 404。按用户补充要求“查看 swagger 不需要登录”，显式启用后由 `OpenApiProperties.getAnonymousViewPatterns()` 生成仅包含文档与 UI 只读路径的拦截排除列表（默认 `/api/v1/openapi`、`/api/v1/openapi/**`、`/api/v1/openapi.yaml`、`/api/v1/swagger-ui.html`、`/api/v1/swagger-ui/**`），并由 `IdentityWebConfiguration` 仅在这些路径上跳过 `AuthInterceptor`，因此匿名可读取 `GET /api/v1/openapi`、`/api/v1/openapi.yaml`、`/api/v1/openapi/swagger-config`、`/api/v1/swagger-ui.html`（302 到 `/api/v1/swagger-ui/index.html`）与 `/api/v1/swagger-ui/**`；其他 `/api/v1/**` 业务端点（包括写接口）仍要求有效 `okr_session` 会话与既有 CSRF 校验，响应沿用 `/api/**` 的 `Cache-Control: no-store` 与安全响应头。`spring.web.resources.add-mappings: false` 关闭 Spring Boot 默认静态资源映射，`/webjars/swagger-ui/**`、`/swagger-ui.html`、`/swagger-ui/**`、`/v3/api-docs` 及 `/v3/api-docs/swagger-config` 仍返回 404；无数据库迁移。
- **路径与配置一致性校验**：`OpenApiProperties` 启动时校验两路径必须不同、位于 `/api/v1/` 下、由 `[A-Za-z0-9._-]` 安全路径段组成且不得包含空白/查询串/`..` 遍历/尾斜杠/重复斜杠；新增 `OpenApiSpringdocAlignmentConfiguration` 启动时校验实际生效的 `springdoc.api-docs.enabled/path`、`springdoc.swagger-ui.enabled/path` 与 `openapi.enabled` 及受控路径一致，拒绝通过独立 `SPRINGDOC_*` 配置开启或改路径到 `/api/v1/` 之外（不一致即启动失败，错误信息不含 secret）；匿名只读排除路径随 `openapi.*` 配置动态推导（自定义 UI 路径时同目录 `swagger-ui/**` 资源同样只读开放，不影响其他路径）。
- **契约内容与元数据**：新增 `OpenApiConfiguration`（仅 `openapi.enabled=true` 时生效），设置标题 `Open Kindle RSS API`、版本 `v1`、相对站点根 server `/`（不随请求 Host/测试地址变化）、Cookie 安全方案 `cookieSession`（`apiKey`/`in: cookie`/`name: okr_session`）和认证/CSRF 说明；`OpenApiCustomizer` 为除 `magic-link`/`verify`/`logout` 外的受保护操作声明 `cookieSession` 安全要求，为受保护 `POST`/`PUT`/`PATCH`/`DELETE` 操作声明必填 `X-CSRF-Token` 请求头参数，为公开 `logout` 声明可选 CSRF 头（携带会话 Cookie 时必填），公开 `magic-link`/`verify` 不声明 CSRF 参数；移除内部 `session` 查询参数及 `AuthenticatedSession`/`UserAccount` 内部 schema，不包含 Actuator 端点或任何完整邮箱/secret 样例值。
- **控制器/模型注解**：按用户要求统一补全 Swagger 注解。全部 7 个业务控制器（`AuthController`、`CatalogController`、`EntryController`、`FavoriteController`、`FilterRuleController`、`SubscriptionController`、`DeliveryController`）使用 `@Tag` 分组；33 个操作使用 `@Operation` 声明唯一 `operationId`、中文摘要与说明；路径/查询/幂等键参数使用 `@Parameter` 说明；所有公开 API 请求/响应模型及字段使用 `@Schema` 说明（不写入完整邮箱、凭据或内部实现细节）。重名请求模型通过 `@Schema(name=...)` 拆分为独立 schema：`FilterRuleCreateRequest`、`FilterRuleUpdateRequest`、`FilterRulePreviewRequest`、`SubscriptionCreateRequest`、`SubscriptionUpdateRequest`、`DeliveryPreviewRequest`；过滤规则 PATCH 内部 `subscriptionIdPresent` 通过 `@Schema(hidden=true)` 隐藏。`ApiError`/`ApiErrorResponse`、`EntrySummary`/`EntryDetailView`、`ArticleContentView`、`FilterRuleView`/`FilterPreview*`、`SubscriptionView`/`BulkResult`、`PollOutcome`、`DeliveryPlanView`/`DeliveryPreview*`/`DeliveryBatch*`/`DeliveryAttemptView` 等模型均已补充说明。
- **版本化契约快照**：生成并纳入 `docs/openapi/open-kindle-rss-v1.json`（`.gitignore` 增加 `!docs/openapi/open-kindle-rss-v1.json` 例外，避免被用户级 `*.json` 全局忽略规则漏提交）；当前包含 26 个路径、33 个操作、57 个 schema（拆分重名请求模型后较初版增加 3 个独立 schema）。`OpenApiIntegrationTest` 匿名读取并断言运行时 OpenAPI JSON 与快照深度相等，断言每个操作有标签/唯一 `operationId`/摘要/说明/参数说明、每个公开 schema 及字段有说明、重名请求模型独立且内部字段隐藏，并断言快照文本不含 `password`/`secret`/示例邮箱或测试会话值；契约有意变更时显式以 `-Dopenapi.updateSnapshot=true` 更新并审查差异。
- **配置示例与文档**：`.env.example` 增加默认 `OPENAPI_ENABLED=false` 与两条注释路径；同步 `docs/06-api.md`（新增第 9 节）、`docs/12-configuration-security.md`（配置表与默认关闭 Swagger 安全基线）、`docs/14-testing.md`、`docs/15-implementation-roadmap.md`、`docs/17-implementation-status.md`、`README.md`、`DEVELOPMENT.md`；前端按用户要求未修改。
- **测试**：新增 `OpenApiPropertiesTest`（4 项）、`OpenApiSpringdocAlignmentConfigurationTest`（3 项）、`OpenApiDisabledIntegrationTest`（1 项）、`OpenApiIntegrationTest`（3 项，其中文档测试扩展控制器/模型注解断言）与 `OpenApiCustomPathIntegrationTest`（1 项，嵌入式 PostgreSQL 17.12.0 + MockMvc，不访问外网），覆盖默认关闭 404、启用后匿名读取文档/配置/YAML/UI 重定向/资源、业务端点与写请求未登录仍 401、自定义路径匿名只读、默认公开路径 404、安全头与 `no-store`、契约元数据/认证/CSRF 声明、7 个控制器标签与全部操作/参数/模型/字段说明完整、重名请求模型拆分与内部字段隐藏、内部参数与 schema 移除以及运行期契约与版本化快照一致。

**验收 ID 映射：**

- SEC-01（文档/UI 按用户要求匿名只读、默认关闭无入口、业务端点仍认证自动化通过；容器/反向代理未验证）：`OpenApiDisabledIntegrationTest` 验证默认关闭时文档与默认公开路径均 404；`OpenApiIntegrationTest`/`OpenApiCustomPathIntegrationTest` 验证显式启用后文档、YAML、`swagger-config`、UI 重定向与静态资源可匿名读取，默认 `/webjars/swagger-ui/**`、`/swagger-ui/**`、`/v3/api-docs` 仍 404，业务端点 `/api/v1/auth/me`、`/api/v1/catalog/feeds`、`/api/v1/entries`、`/api/v1/filter-rules`、`/api/v1/delivery/batches` 及 `POST /api/v1/filter-rules` 未登录仍 401 `UNAUTHENTICATED`；`OpenApiPropertiesTest` 与 `OpenApiSpringdocAlignmentConfigurationTest` 验证不能配置到 `/api/v1/` 之外、默认关闭时不产生匿名排除模式或通过独立 `springdoc.*` 开关绕过。
- SEC-04（契约/配置不泄露敏感值自动化通过；独立日志审查未执行）：`OpenApiPropertiesTest`/`OpenApiSpringdocAlignmentConfigurationTest` 拒绝非法路径与独立 springdoc 绕过且错误信息不含 secret；`OpenApiIntegrationTest` 断言版本化契约不含 `password`、`secret`、示例邮箱或测试会话值，契约不包含内部会话参数/schema；未执行真实部署日志审查。
- SEC-05（契约标注与既有会话/CSRF 策略一致；登录限流未改动）：`OpenApiIntegrationTest` 断言受保护操作声明 `cookieSession`、受保护写操作与 `logout` 声明 `X-CSRF-Token`（`logout` 非必填，其余必填）、公开 `magic-link`/`verify` 不声明；实际拦截行为沿用既有 `TwoUserIsolationIntegrationTest`/`SessionAuthIntegrationTest` 证据，本任务未修改限流或 Cookie/CSRF 实现。

**实际执行的验证：**

- 环境：macOS arm64，`JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home`；本任务未修改前端，因此未重跑前端 lint/test/build。
- 快照生成：`cd open-kindle-rss-backend && JAVA_HOME=<jdk25> ./mvnw -B -Dtest=OpenApiPropertiesTest,OpenApiSpringdocAlignmentConfigurationTest,OpenApiDisabledIntegrationTest,OpenApiIntegrationTest,OpenApiCustomPathIntegrationTest -Dopenapi.updateSnapshot=true test` → `Tests run: 12, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（更新契约快照并验证自定义路径与匿名只读入口）。
- 全量验证：`cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `BUILD SUCCESS`，`Tests run: 241, Failures: 0, Errors: 0, Skipped: 0`（总耗时 `18.437 s`）；集成测试使用嵌入式 PostgreSQL 17.12.0，既有 EPUBCheck `5.4.0` 校验继续通过（未带 `-Dopenapi.updateSnapshot`，验证运行时契约与快照一致）。领域枚举 `FilterField`/`FilterOperator` 不添加 Swagger 注解，保持 `library.domain` 仅依赖 Java/领域/`common`，`ModuleArchitectureTest` 7 项通过。
- 静态检查：`git diff --check` 无输出；契约快照扫描（`password`、`secret`、示例邮箱、测试会话值）均 0 命中；`git check-ignore -v docs/openapi/open-kindle-rss-v1.json` 命中 `.gitignore:60` 的放行规则且 `git status` 可见该快照；旧项目名/旧包名扫描除 `docs/17-implementation-status.md` 说明性/历史记录外无残留，Java `package` 声明无 `com.kindlerss` 等旧包名；secret 扫描仅命中被 `.gitignore` 忽略的本机 `.env`（未纳入版本控制）与 `.env.example` 占位注释，无真实 secret 进入版本控制；前端未修改，未重跑前端检查（沿用阶段 1 证据）。

**未验证或阻塞：**

- 本机无 Docker：Compose/容器启动、独立 PostgreSQL 容器与真实服务进程 HTTP 验证未执行。
- 未在真实浏览器中加载 Swagger UI，未经 nginx/HTTPS 反向代理验证重定向、静态资源加载、Cookie/CSRF 与 CSP 行为（当前以 MockMvc 检查 HTML/JS/资源响应与匿名/业务认证边界）；远程 CI、Linux/macOS x86_64 profile 与 Windows 未执行。
- Swagger UI 不会自动派生 `X-CSRF-Token`，通过 UI 调用受保护写请求仍需有效会话并手工提供；未执行浏览器内写请求验证。
- 原版 V-01 至 V-10 均保持 TBD，本任务未改变任何原版行为假设；阶段 6 实机 SMTP/Kindle 与阶段 7 自动调度/恢复阻塞仍保持。

**TBD/ADR 变化：** 无新增 ADR；新增依赖 `org.springdoc:springdoc-openapi-starter-webmvc-ui:2.10.3`（生成 OpenAPI 3.1.0 与 Swagger UI，仅由显式 `openapi.enabled` 启用且必须位于 `/api/v1/` 受控命名空间；默认关闭，显式启用后文档/UI 只读入口按用户要求允许匿名查看，业务 API 仍需会话与 CSRF）与相关安全配置默认值为本项目候选设计，非原版事实；V-01 至 V-10 无变化；未新增迁移、微服务、消息代理或数据库级联删除。

**下一步入口条件：** 用户检查并提交本任务后，可在有浏览器的环境开启 `OPENAPI_ENABLED=true` 直接匿名访问 Swagger UI 验证页面加载（无需登录），并确认未登录调用业务接口仍返回 401；验证后恢复 `OPENAPI_ENABLED=false`。或继续处理阶段 7（Quartz `DeliveryPlanJob` 自动调度/自动构建/自动发送与 misfire/重启恢复）及阶段 6 实机 SMTP/Kindle 阻塞项。

### 2026-12-24 — 阶段 6 后端：手动 SMTP 发送、投递尝试状态机与显式重发审计

**完成内容：**

- **发送编排与状态机**：新增 `DeliveryBatchSendService`、`DeliveryBatchSendClaim`、`DeliveryBatchSendReconcileOutcome`、`DeliveryBatchSendResult`。`POST /api/v1/delivery/batches/{id}/send`（`DeliveryController`）要求有效会话与 `X-CSRF-Token`，按当前用户隔离；可选请求体 `{ "confirmResend": boolean }`。仅 `READY` 批次可在原批次上发送：事务内 `claimReadyForSend` 行锁批次、插入 `delivery_attempt`（`attempt_no` 递增、`CREATED→SENDING`、写入规范化 Kindle 邮箱 UTF-8 的 SHA-256 `recipient_hash`）、批次条件转 `SENDING` 并写入发送租约（复用 `delivery_batch.lease_owner`/`lease_until`，时长取 `delivery.send-lease-duration`，默认 2m、10s–1h；阶段 6 不新增迁移）；事务外校验 artifact 文件名/哈希/大小元数据，并从受控目录读取字节后复核实际大小与 SHA-256，失败记尝试 `REJECTED`、批次 `FAILED`（`DELIVERY_EPUB_UNAVAILABLE`）且不调用 `MailSender`。发送成功写 `ACCEPTED`/`SENT`/`sent_at` 并清空错误码/租约；SMTP 明确拒绝/认证失败/未配置/邮件准备失败映射 `REJECTED`/`FAILED` 与 `MAIL_SEND_REJECTED`/`MAIL_NOT_CONFIGURED`/`MAIL_SEND_FAILED`；超时/断连/未知运行时异常或未归类投递异常映射 `UNKNOWN`/`UNCERTAIN` 与 `MAIL_SEND_UNCERTAIN`/`SMTP_RESULT_UNKNOWN`。发送端点对已执行结果返回 200 批次详情以显式呈现状态/错误码，不伪装 `SENT`。
- **显式重发与过期租约保护**：`SENT`/`FAILED`/`UNCERTAIN` 批次不允许隐式重发，必须 `confirmResend=true`；服务先确认投递计划仍存在，再克隆原不可变 `delivery_batch_item` 快照创建新的 `MANUAL`/`PLANNED` 批次（新 `trigger_request_id`、`resent_from_batch_id` 指向原批次，保留窗口/时区/计划版本），同步调用 `DeliveryBatchBuildService.buildOwnedNow` 构建后尝试发送；发送成功/发送后失败或不确定返回 201 新批次详情，构建失败返回 201 新批次 `FAILED`（无 attempt），原批次状态不变。`JdbcDeliveryBatchStore` 扩展 `claimOwnedBuildable`、`claimReadyForSend`、`reconcileStaleSending`、`finishSend` 并向 `createManual` INSERT 写入 `resent_from_batch_id`；租约有效/缺失 `SENDING` 请求分别返回 409 `DELIVERY_BATCH_SEND_IN_PROGRESS`/`DELIVERY_BATCH_SEND_UNCERTAIN`，过期或缺失租约核对时将当前 `SENDING` 尝试转 `UNKNOWN`（`SMTP_RESULT_UNKNOWN`）、批次转 `UNCERTAIN` 并清租约，不自动重发；其他不可发送状态返回 409 `DELIVERY_BATCH_NOT_SENDABLE`，未确认重发返回 409 `DELIVERY_BATCH_RESEND_CONFIRMATION_REQUIRED`，未知/他人批次 404 `DELIVERY_BATCH_NOT_FOUND`，未配置计划 404 `DELIVERY_PLAN_NOT_FOUND`。
- **邮件内容与 SMTP 适配器**：新增 `MailAttachment` record（校验安全文件名/无路径分隔符与控制字符/合法 MIME/EPUB `.epub` 后缀/非空字节并防御性拷贝），`MailMessage` 由 record 改为 final class，保留无附件四参构造，支持可选附件与发送后记录 `smtpMessageId`（去除首尾空白、仅接受 ≤998 可打印非控制字符），`toString()` 不输出完整收件地址、正文或附件字节。`SmtpMailSender` 使用 `MimeMessageHelper` UTF-8 纯文本与 MIME 附件发送，拒绝发件/收件/主题中的 CR/LF/ISO 控制字符与超长头字段，异常分类为稳定错误码且错误消息/日志不包含收件地址、正文、附件或 SMTP secret。`DeliveryBatchSendService` 构造主题 `"Open Kindle RSS delivery <YYYY-MM-DD> (<n> item|items)"`（日期取 `windowEnd` 在批次时区的本地日）与仅含日期、批次 ID、条目数、时区/帮助提示的正文，附件 MIME 为 `application/epub+zip`。
- **配置与脱敏**：`DeliveryProperties` 新增 `sendLeaseDuration`（`delivery.send-lease-duration`，环境变量 `DELIVERY_SEND_LEASE_DURATION`，默认 `2m`，校验范围 `10s`–`1h`），`application.yaml` 与 `.env.example` 同步；响应尝试视图保持 `id/attemptNo/status/startedAt/finishedAt/smtpMessageId/errorCode/sanitizedDetail`，不返回 `recipient_hash`、完整邮箱、正文快照、附件字节、artifact 位置或租约持有者。
- **测试**：新增 `SmtpMailSenderTest`（6 项）、`DeliverySendIntegrationTest`（5 项，嵌入式 PostgreSQL 17.12.0 + MockMvc + mock `MailSender`）、`DeliverySmtpDeliveryIntegrationTest`（1 项，真实装配 `SmtpMailSender` + 动态端口 GreenMail SMTP sink，关闭 STARTTLS/AUTH，不访问外部 SMTP/真实 Kindle）；扩展 `DeliveryPropertiesTest` 发送租约校验；修复 5 个既有投递集成测试的数据清理顺序（先置空 `resent_from_batch_id` 再删除批次）。
- **文档同步**：更新 `docs/02`、`docs/03`、`docs/04`、`docs/05`、`docs/06`、`docs/09`、`docs/12`、`docs/14`、`docs/16`、`docs/17`、`README.md`、`DEVELOPMENT.md`、`.env.example`；前端按用户要求未修改。

**验收 ID 映射：**

- AC-10（发送结果分类与本地 SMTP sink 自动化通过；真实 SMTP/独立日志审查阻塞）：`SmtpMailSenderTest` 覆盖 EPUB 附件/Message-ID、未配置、头注入、附件校验、认证/拒绝/准备失败与超时/断连/未知异常分类及错误不泄露测试 secret；`DeliverySendIntegrationTest` 覆盖 `SENT`/`FAILED`/`UNCERTAIN` 与 `ACCEPTED`/`REJECTED`/`UNKNOWN` 映射、错误码、响应脱敏、租约/权限前置条件；`DeliverySmtpDeliveryIntegrationTest` 通过动态端口本地 GreenMail 真实 SMTP sink 验证接收 EPUB 附件文件名/MIME/字节与记录一致、Message-ID 写入 `delivery_attempt.smtp_message_id`；未连接真实外部 SMTP 或 Kindle 邮箱，未执行独立日志审查。
- AC-07（发送/重发后端自动化部分通过；Quartz 自动发送、前端与实机未验证）：`DeliverySendIntegrationTest` 验证 artifact 复核失败不调用发送器、发送成功/失败/不确定结果落库、显式重发克隆不可变快照并保留原批次；`DeliverySmtpDeliveryIntegrationTest` 验证实际投递附件与受控 artifact 字节一致；Quartz `DeliveryPlanJob` 自动调度/自动发送和 V-10 语义仍 TBD。
- SEC-01（发送/重发授权隔离自动化通过；容器/反向代理未验证）：`DeliverySendIntegrationTest` 验证未认证 401、缺失 CSRF 403、跨用户 404、响应不泄露完整 Kindle 邮箱/`recipient_hash`/正文/artifact 路径/异常内部信息；`DeliverySmtpDeliveryIntegrationTest` 验证发送响应不泄露收件地址或 artifact 路径。
- SEC-04（脱敏与配置边界自动化通过；独立日志审查未执行）：`SmtpMailSenderTest` 断言异常消息仅稳定错误码；`DeliverySendIntegrationTest` 断言 attempt 仅保存 32 字节 `recipient_hash`、SMTP secret 测试值不出现在响应/错误；`DeliveryPropertiesTest` 验证发送租约 `10s`–`1h`/空值拒绝；未执行真实日志审计。
- OPS-02（过期租约核对为不确定且不自动重发自动化通过；重启恢复任务未实现）：`DeliverySendIntegrationTest` 验证过期/缺失租约 `SENDING` 请求返回 409 `DELIVERY_BATCH_SEND_UNCERTAIN`，attempt/批次转 `UNKNOWN`/`UNCERTAIN` 并清租约，未确认不重发；显式 `confirmResend=true` 创建新审计批次且原批次保持 `UNCERTAIN`；Quartz 恢复任务与真实进程重启故障注入留待阶段 7。

**实际执行的验证：**

- 环境：macOS arm64，`JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home`。
- 阶段 6 定向测试：`cd open-kindle-rss-backend && JAVA_HOME=<jdk25> ./mvnw -B -Dtest=SmtpMailSenderTest,DeliverySendIntegrationTest,DeliveryPropertiesTest test` → 14 项通过；加入 `DeliverySmtpDeliveryIntegrationTest` 后同命令 15 项通过（`Tests run: 15, Failures: 0, Errors: 0, Skipped: 0`）。
- 全量验证：`cd open-kindle-rss-backend && JAVA_HOME=<jdk25> ./mvnw -B clean verify` → `BUILD SUCCESS`，`Tests run: 229, Failures: 0, Errors: 0, Skipped: 0`；集成测试使用嵌入式 PostgreSQL 17.12.0（非 H2/mock 数据库），EPUBCheck `5.4.0` 真实校验生成/下载 EPUB 产物 0 fatal/error/warning（沿用既有断言并通过）。
- 后端测试覆盖发送成功/失败/不确定状态、过期/活跃租约、显式重发审计与快照克隆、artifact 篡改拒绝、动态端口 GreenMail 真实 SMTP 附件接收与 Message-ID 记录。
- 前端未修改，因此未重跑前端 lint/test/build。
- 未执行容器/外部 SMTP/Kindle 实机验证；未声称 Docker Compose、独立 PostgreSQL 容器或真实 Kindle 投递通过。

**未验证或阻塞：**

- 本机无 Docker：`docker compose config/build/up`、容器健康检查、容器网络/卷权限、独立 PostgreSQL 容器与 PostgreSQL 17 目标环境验证未执行。
- 远端开发数据库报告 PostgreSQL 16.3，已有 V1–V3，尚未应用 V4/V5 及后续阶段迁移；阶段 6 未新增迁移，也未在该远端实例执行验证。
- 真实外部 SMTP 服务商（认证/STARTTLS/证书/超时行为）与真实 Kindle 邮箱投递、Amazon 转换、设备阅读闭环未执行；`SmtpMailSender` 仅通过 mock 与本地 GreenMail sink 验证；需要用户提供自有 SMTP 与 Kindle 地址完成阶段 6 实机验收。
- 独立日志审查、真实进程崩溃/重启恢复、Quartz `DeliveryPlanJob` 自动调度/自动发送/misfire 恢复（阶段 7）、自动重试策略和 artifact 清理保留策略未实现或未验证；远程 CI 未执行；Linux/macOS x86_64 profile 与 Windows 未覆盖；真实浏览器 E2E、图片内嵌、真实公网抓取/DNS rebinding、真实数据规模查询计划未执行。
- 原版行为 V-01 至 V-10 均保持 TBD，尤其 V-10 重发/重试语义未验证。

**TBD/ADR 变化：** 无新增 ADR、无新增数据库迁移、无数据库级联删除；新增发送租约 `delivery.send-lease-duration`（默认 2m、10s–1h）与显式重发克隆快照审计语义为本项目候选设计，非原版事实；V-01 至 V-10 无变化、保持 TBD。未新增微服务、消息代理或未决基础设施。

**下一步入口条件：** 用户审查并提交本任务后，阶段 6 仍需用户提供自有 SMTP 与真实 Kindle 邮箱完成至少一封 EPUB 实机闭环与日志审查；或由用户明确接受实机阻塞后进入阶段 7（Quartz `DeliveryPlanJob` 自动调度/自动构建/自动发送与 misfire/重启恢复、artifact 清理策略）。在此之前不声称阶段 6 实机验收通过。

### 2026-12-22 — 阶段 5.3 后端：EPUB 3 确定性生成、受控 artifact、受保护下载与 EPUBCheck 校验

**完成内容：**

- **配置与迁移**：新增 `V5__delivery_batch_epub_metadata.sql`，为 `app.delivery_batch` 增加可空 `epub_size_bytes bigint`、`epub_generator_version varchar(64)`、`epub_template_version varchar(64)`、`ck_delivery_batch_epub_size` CHECK（为空或 > 0）与中文列注释；不改写 V1–V4 checksum，不新增数据库级联删除。新增 `EpubProperties`（`epub.max-chapter-chars=200000`，`EPUB_MAX_CHAPTER_CHARS` 范围 4096–1000000；`epub.max-zip-entries=500`，`EPUB_MAX_ZIP_ENTRIES` 范围 20–10000），`DeliveryProperties` 增加非空 `artifactDirectory`（`DELIVERY_ARTIFACT_DIR`，默认 `data/epubs`），接入 `AppConfiguration`、`application.yaml`、`.env.example`、Compose `/var/lib/open-kindle-rss/epubs` 与 `.gitignore`（`data/`、`open-kindle-rss-backend/data/`）。
- **EPUB 3 生成模块**：`epub.application` 定义 `EpubGenerator`、`EpubBook`、`EpubArticle`、`EpubContentSource`、`EpubArtifact`、`EpubBuildException`；`epub.adapter.DefaultEpubGenerator` 使用 JDK `java.util.zip` + StAX 生成固定顺序 ZIP：`mimetype`（第一项 STORED、预设 size/crc 避免 data descriptor/extra）、`META-INF/container.xml`、`EPUB/package.opf`（EPUB 3.0、`urn:uuid:{batchId}`、`dcterms:modified` 稳定取批次 `createdAt` UTC 秒、nav/cover-image、`<meta name="cover" content="cover-image"/>` 兼容声明、候选默认语言 `zh-CN`、publisher、spine 含 cover/nav `linear="no"` 与章节）、`EPUB/nav.xhtml`（目录与隐藏 `landmarks`）、`EPUB/styles/book.css`、`EPUB/images/cover.png`（`EpubCoverImage` 生成的确定性 1200x1600 24 位 RGB PNG，内置 5x7 点阵字形、JDK `Deflater` 编码、无系统字体/AWT/脚本/外链/渐变）、`EPUB/text/cover.xhtml` 与 `EPUB/text/chapter-*.xhtml`；ZIP 条目时间统一 `2000-01-01T00:00:00`，同书稿重跑字节与 SHA-256 一致。`EpubHtmlRenderer` 将 `FULL_TEXT` 快照按不可信 HTML 再净化（仅语义元素与安全 http/https 链接且带 `rel="nofollow noopener noreferrer"`，移除脚本/事件属性/内联样式/嵌入内容/远程资源，`<img>` 转 `[图片：alt]` 占位文本），`SUMMARY` 输出安全纯文本段落并标注“摘要（正文未取得）”；空标题回退“无标题”，缺失作者不捏造；单章超过 `max-chapter-chars` 按块拆分，超 `max-zip-entries`/`max-epub-bytes`/空批次分别以 `EPUB_LIMIT_EXCEEDED`/`EPUB_TOO_LARGE`/`EPUB_EMPTY_BATCH` 失败；`EpubValidator` 在返回前校验 ZIP 安全与 XML/OPF/nav 结构。EPUBCheck `5.4.0` 以 `test` scope 固定（排除 `slf4j-nop`），不进入生产产物。
- **构建编排与 artifact 存储**：`DeliveryBatchBuildService.buildNext(owner, now)` 通过 `claimNext` 领取 `PLANNED` 或过期 `BUILDING`，读取不可变快照调用生成器；生成成功后先 `renewLease`，再写入 artifact 并调用 9 参数条件 `markReady` 记录 `ready_at`/`epub_filename`/`epub_sha256`/`epub_size_bytes`/`epub_generator_version`/`epub_template_version`/`artifact_location` 并转 `READY`；生成/存储失败仅在租约有效时条件 `markFailed` 写稳定 `last_error_code`（`EPUB_EMPTY_BATCH`/`EPUB_LIMIT_EXCEEDED`/`EPUB_TOO_LARGE`/`EPUB_GENERATION_FAILED`/`EPUB_STORAGE_FAILED`）；续租失败、完成时批次已取消或租约丢失不覆盖状态并删除本次 artifact。`FilesystemEpubArtifactStore` 使用 `<batchId>/<随机尝试>.epub` 独立路径、同目录临时文件 + 原子移动，拒绝绝对路径/反斜杠/空字符/`..` 越界/符号链接，读取限制 `delivery.max-epub-bytes` 并重新校验大小与 SHA-256。`DeliveryBatch`/`DeliveryBatchView`/`DeliveryBatchStore`/`JdbcDeliveryBatchStore` 同步 EPUB 元数据字段，保留既有租约与状态条件更新语义。
- **受保护下载 API**：`DeliveryController` 新增 `GET /api/v1/delivery/batches/{id}/download`（GET 无需 CSRF，仍受全局认证拦截器保护），`DeliveryBatchDownloadService` 按当前用户 `findOwned` 授权：未知/他人 404 `DELIVERY_BATCH_NOT_FOUND`；`PLANNED`/`BUILDING` 或 EPUB 元数据不完整 409 `DELIVERY_EPUB_NOT_READY`；artifact 缺失/不可读/大小或哈希不符 410 `DELIVERY_EPUB_UNAVAILABLE`；成功返回 `application/epub+zip`、`Content-Length`、`Cache-Control: private, no-store`、`Content-Disposition: attachment; filename="<ASCII安全文件名>"; filename*=UTF-8''<百分号编码>`，不暴露 `artifact_location` 或存储路径。`SecurityHeadersFilter` 对下载路径统一设置 `private, no-store`（其余 `/api/**` 仍为 `no-store`），避免重复响应头。下载与构建均不调用 `MailSender`。
- **测试**：新增 `DefaultEpubGeneratorTest`（4 项）、`EpubCheckValidationTest`（1 项，真实运行 EPUBCheck `5.4.0`）、`EpubPropertiesTest`（2 项）、`DeliveryBatchBuildServiceTest`（7 项）、`FilesystemEpubArtifactStoreTest`（2 项）、`DeliveryEpubIntegrationTest`（3 项，嵌入式 PostgreSQL 17.12.0 + MockMvc + mock `MailSender`，包含对下载产物再次运行 EPUBCheck）；扩展 `DeliveryBatchTest`（4 项）、`DeliveryPropertiesTest`（3 项）、`DatabaseMigrationIntegrationTest`（8 项，Flyway 断言更新为 `1,2,3,4,5`、新增 V5 列类型/可空/中文注释/CHECK 断言）；`DeliveryBatchIntegrationTest`、`ModuleArchitectureTest` 等既有测试保持通过。
- **文档同步**：重写并补充 `docs/08-epub.md` 实现结构/元数据/净化/限制/下载/校验；更新 `docs/02`、`docs/03`、`docs/04`、`docs/05`、`docs/06`、`docs/10`、`docs/11`、`docs/12`、`docs/13`、`docs/14`、`docs/16`、`docs/17`、`README.md`、`DEVELOPMENT.md`；前端按用户要求未修改。

**验收 ID 映射：**

- AC-09（自动化通过；实机阻塞）：`DefaultEpubGeneratorTest` 验证 EPUB 包结构、OPF/nav/分章/安全净化/限制/确定性；`EpubCheckValidationTest` 与 `DeliveryEpubIntegrationTest` 使用固定版本 EPUBCheck `5.4.0` API 实际校验生成与下载产物，断言 fatal/error/warning 与结果位掩码均为 0；目标 Kindle 投递/转换/实机阅读未执行。
- AC-07（后端部分通过；发送与 UI 未验证）：`DeliveryEpubIntegrationTest` 验证 `PLANNED`→`READY` 构建、EPUB 元数据与 SHA-256/大小/版本记录、下载响应头与状态码、篡改/缺失 410、元数据不完整 409、空快照 `EPUB_EMPTY_BATCH` 失败无残留；`DeliveryBatchBuildServiceTest` 验证失败错误码与取消/租约丢失清理；mock `MailSender` 全程无交互；Quartz 自动构建、真实 SMTP 与前端未接入；V-06/V-08/V-10 仍 TBD。
- AC-08（迁移与条件更新自动化通过）：`DatabaseMigrationIntegrationTest` 验证 Flyway `1,2,3,4,5` 与 V5 三列类型/可空/中文注释/`ck_delivery_batch_epub_size`；`DeliveryBatchIntegrationTest` 既有幂等/唯一键/不可变快照/租约测试保持通过；`DeliveryEpubIntegrationTest` 验证构建条件完成/失败与状态转换。
- SEC-01（下载授权自动化通过；反向代理/容器未验证）：`DeliveryEpubIntegrationTest` 验证下载端点未认证 401、他人批次 404 `DELIVERY_BATCH_NOT_FOUND`、本人未就绪 409，详情/下载/错误响应不包含 `artifactLocation` 或 artifact 根目录；`FilesystemEpubArtifactStoreTest` 验证路径穿越/反斜杠/空字符/符号链接拒绝。
- SEC-03（EPUB 净化自动化通过；实机未验证）：`DefaultEpubGeneratorTest` 与 `DeliveryEpubIntegrationTest` 验证章节不含 script/事件属性/内联样式/iframe/`javascript:`/远程图片，`SUMMARY` 去除混入标签，原文链接仅安全 http/https，封面为无脚本/外链/渐变的确定性 PNG 且 OPF/封面 XHTML 不再引用 SVG；Kindle 阅读器渲染未验证。
- SEC-04（脱敏与无邮件发送部分通过；独立日志未执行）：下载/详情响应不暴露存储路径或完整正文；构建失败日志仅记录批次 ID/错误码/异常类型；测试 mock `MailSender` 无交互；`EpubPropertiesTest`/`DeliveryPropertiesTest` 覆盖配置边界；独立日志审查与真实 SMTP 未执行。

**实际执行的验证：**

- 定向集成测试 `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B test -Dtest=DeliveryEpubIntegrationTest,DatabaseMigrationIntegrationTest` → `Tests run: 11, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（`DeliveryEpubIntegrationTest` 3 项，含真实 EPUBCheck 5.4.0；`DatabaseMigrationIntegrationTest` 8 项，Flyway V1–V5）。
- 全量 `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 217, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（较阶段 5.2 的 196 项新增 21 项：`DefaultEpubGeneratorTest` 4、`EpubCheckValidationTest` 1、`EpubPropertiesTest` 2、`DeliveryBatchBuildServiceTest` 7、`FilesystemEpubArtifactStoreTest` 2、`DeliveryEpubIntegrationTest` 3、`DeliveryBatchTest` +1、`DeliveryPropertiesTest` 0 净增、`DatabaseMigrationIntegrationTest` +1；集成测试使用嵌入式 PostgreSQL 17.12.0，Flyway V1–V5 成功应用；日志显示 EPUBCheck 5.4.0 实际校验产物，无 fatal/error/warning）。
- 静态检查：`git diff --check` 无输出；旧项目名/旧包名扫描无残留（Java `package` 声明均为 `com.openkindlerss`，第三方依赖仅 EPUBCheck 的 `com.adobe.epubcheck`）；`.env.example` 仅含占位/空值，应用配置中的数据库与 SMTP 密码均来自环境变量；前端未修改，未重跑前端检查（沿用阶段 1 证据）。

**未验证或阻塞：**

- 本机无 Docker；Compose 构建/启动、容器网络、`app_data` 卷与容器内 `DELIVERY_ARTIFACT_DIR` 写权限、独立 PostgreSQL 和真实 SMTP 发送验证均未执行；远端开发数据库（`192.168.50.8:15432`，实际报告 PostgreSQL 16.3）尚未应用 `V4`/`V5`，与项目 PostgreSQL 17 基线存在偏差。
- Quartz `DeliveryPlanJob` 自动调度/自动构建、misfire/重启故障注入、artifact 清理保留策略、阶段 7 自动计划恢复、阶段 8 NAS 部署均未实现或未执行（阶段 6 显式发送端点与 `delivery_attempt` 状态机已完成，见上方 2026-12-24 记录）。
- 目标 Kindle Send-to-Kindle 与设备阅读、图片内嵌、Kindle 容量/格式限制（V-07/V-08）、真实浏览器 E2E、前端接入、Linux/macOS x86_64 之外平台与远程 CI 未验证；反向代理后的真实客户端 IP 行为仍未验证；原版行为 V-01 至 V-10 仍为 TBD（尤其 V-04/V-06/V-07/V-08/V-10）。

**TBD/ADR 变化：** 未新增 ADR；沿用 ADR-0004 的自行生成 EPUB 3 与固定版本 EPUBCheck 测试/验收策略；采用迁移 `V5` 记录 EPUB 元数据（保持 V1–V4 原样），候选 EPUB 结构/文案/封面/摘要与占位图片策略记录在 docs/08 与 docs/06，V-01 至 V-10 无变化。

**下一步入口条件：** 用户检查阶段 5.3 工作区改动后进入阶段 6：显式发送端点 `POST /api/v1/delivery/batches/{id}/send`、`delivery_attempt` 状态机与真实/测试 SMTP 投递（含不确定结果处理），随后阶段 7 接入 Quartz `DeliveryPlanJob` 自动批次与自动构建/misfire 恢复。仍需保持 `clean verify` 通过、不依赖数据库级联删除、不发送真实 Kindle 邮件；不提交代码，等待用户检查。

### 2026-12-21 — 阶段 5.2 后端：投递批次登记、不可变快照、唯一键幂等、构建租约与取消 API

**完成内容：**

- **数据库迁移与配置**：新增 `V4__delivery_batch_item_content_source.sql`，为 `app.delivery_batch_item` 增加非空 `content_source varchar(16) DEFAULT 'SUMMARY'`、CHECK `FULL_TEXT`/`SUMMARY` 与中文列注释；不改写 V1–V3 checksum，不新增数据库级联删除。`DeliveryProperties` 新增 `batchPageSizeDefault`（20，1–100）、`batchPageSizeMax`（100，1–100 且 ≥ default）、`buildLeaseDuration`（`2m`，10s–1h）及启动校验，接入 `application.yaml` 与 `.env.example`；`DeliveryPropertiesTest` 扩展为 3 项。
- **领域模型与状态机**：新增 `DeliveryBatchStatus`（九种状态、可取消标志与合法迁移矩阵）、`DeliveryBatchTriggerType`、`DeliveryItemContentSource`、`DeliveryAttemptStatus`、`DeliveryBatch`、`DeliveryBatchItem`（`toString` 不输出完整正文）与只读 `DeliveryAttempt`。阶段 5.2 创建批次固定为 `PLANNED`（不可变快照已登记、EPUB 尚未构建），构建租约领取 `PLANNED`/过期 `BUILDING` 转 `BUILDING`，持有者完成转 `READY` 或失败转 `FAILED`；`PLANNED`/`BUILDING`/`READY`/`PARTIAL`/`FAILED` 可取消并清租约，`SENDING`/`SENT`/`UNCERTAIN` 不可取消，已取消幂等。生产路径不生成 EPUB、不伪造 `READY`。
- **共用候选选择**：抽出 `DeliveryCandidateSelector`/`DeliveryCandidateSelection`/`DeliverySelectedContent`，`DeliveryPreviewService` 与 `DeliveryBatchService` 共用启用订阅、窗口 `[start, end)`、`COALESCE(published_at, first_seen_at)`、`FilterRuleService.evaluate` 规则排除、时间倒序与 `max-candidates`/`max-items` 截断；`READY` 且净化 HTML 非空白为 `FULL_TEXT`，否则安全摘要 `SUMMARY`。预览行为保持兼容。
- **批次应用服务与持久化**：新增 `DeliveryBatchService`、`DeliveryBatchBuildService`、`DeliveryBatchStore`/`JdbcDeliveryBatchStore` 及批次视图/DTO。手动创建校验 UUID `Idempotency-Key`（400 `INVALID_IDEMPOTENCY_KEY`）、可选带偏移 `at`（400 `INVALID_BATCH_TIME`）、计划存在（404 `DELIVERY_PLAN_NOT_FOUND`）、空窗口 409 `DELIVERY_BATCH_EMPTY`；`ON CONFLICT ... WHERE trigger_type='MANUAL' DO NOTHING` 命中时返回既有批次且不写条目，首次 201/重放 200。自动 `createScheduled` 按窗口与 `plan_version` 查询并写入，`ON CONFLICT ... WHERE trigger_type='SCHEDULED' DO NOTHING` 保证并发只落一批；空窗口或计划禁用不创建。批次与条目快照在同一 `@Transactional` 写入，列表按 `(created_at DESC, id DESC)` 游标分页（`limit` 默认 20/最大 100，400 `INVALID_PAGE_SIZE`/`INVALID_CURSOR`），详情按 `ordinal` 返回条目元数据/内容来源/字符数（不返回完整正文）与脱敏 attempts（不返回 `recipient_hash`），所有读取和取消带当前 `user_id`，未知/他人统一 404 `DELIVERY_BATCH_NOT_FOUND`。取消行锁后按状态条件更新为 `CANCELLED` 并清空 `lease_owner`/`lease_until`，不可取消 409 `DELIVERY_BATCH_NOT_CANCELLABLE`。构建租约使用 `FOR UPDATE SKIP LOCKED` 领取最早 `PLANNED` 或 `lease_until <= now` 的 `BUILDING`，保留首个 `build_started_at`；续租/`markReady`/`markFailed` 均要求 `status='BUILDING' AND lease_owner=?`，完成记录 `ready_at`/`epub_filename`/`epub_sha256`/`artifact_location` 并清租约，失败记录 `last_error_code` 并清租约；过期持有者无法回写。
- **API**：`DeliveryController` 新增 `POST /api/v1/delivery/batches`（201/200，写端点受 CSRF）、`GET /api/v1/delivery/batches`（`{items, nextCursor}`）、`GET /api/v1/delivery/batches/{id}`（`{batch, items, attempts}`）与 `POST /api/v1/delivery/batches/{id}/cancel`（返回批次详情）；下载与显式发送端点未实现，全部端点不调用 `MailSender`。
- **测试**：新增 `DeliveryBatchTest`（3 项）、`DeliveryBatchCursorTest`（1 项）、`DeliveryBatchIntegrationTest`（4 项，嵌入式 PostgreSQL 17.12.0 + MockMvc + mock `MailSender`），扩展 `DeliveryPropertiesTest`（3 项）与 `DatabaseMigrationIntegrationTest`（7 项，Flyway 断言更新为 `1,2,3,4` 并断言 `content_source` 类型/中文注释/CHECK）。集成测试覆盖 401/CSRF 403、手动校验/创建/快照/预览一致性/幂等重放/快照不可变/空窗口 409、列表分页与错误码/详情脱敏/用户隔离/取消幂等/不可取消 409/清租约、自动批次重复与两线程并发唯一键/`plan_version` 升级/禁用与空窗口、租约领取/续租/完成/失败/过期回收/旧持有者回写拒绝、无 `MailSender` 交互。
- **文档同步**：更新 `docs/02`、`docs/03`、`docs/04`、`docs/05`、`docs/06`、`docs/07`、`docs/10`、`docs/12`、`docs/14`、`docs/16`、`docs/17`、`README.md`、`DEVELOPMENT.md`、`.env.example`；前端按用户要求未修改。

**验收 ID 映射：**

- AC-06（后端候选与批次快照一致性自动化通过；前端未接入）：`DeliveryBatchIntegrationTest` 对比 `POST /delivery/preview` 与手动批次条目顺序/`contentSource`/`contentChars` 完全一致，覆盖启用规则排除、订阅作用域规则、`READY` 正文优先、非 `READY` 摘要回退、禁用订阅与跨用户过滤；`FilterRuleEvaluatorTest`/`FilterRuleIntegrationTest` 保持通过；V-04 仍 TBD。
- AC-07（批次登记/快照/列表/详情/取消/租约后端部分通过；实际 EPUB/EPUBCheck/发送未验证）：`DeliveryBatchIntegrationTest` 覆盖手动 201/重放 200、空窗口 409 不落库、列表分页与错误码、取消幂等/不可取消 409/清除租约、租约恢复与条件状态转换；不生成 EPUB、不写 `READY` 产物；实际 EPUB 3/EPUBCheck/自动调度/真实投递与设备阅读未执行；V-06/V-08/V-10 仍 TBD。
- AC-08（手动幂等、自动唯一键并发与快照不可变自动化通过）：`DeliveryBatchIntegrationTest` 验证相同 `Idempotency-Key` 重放、计划/源条目/正文变化不改写快照、自动批次同窗口/计划版本并发只落一批；`DeliveryBatchTest`/`DeliveryBatchCursorTest` 覆盖状态机/领域校验/游标；`DatabaseMigrationIntegrationTest` 断言部分唯一索引与 `V4`；`ModuleArchitectureTest` 通过。
- SEC-01（批次端点认证/CSRF/用户隔离自动化通过；EPUB 下载授权待 5.3）：`DeliveryBatchIntegrationTest` 验证四个批次端点未认证 401、POST 缺失 CSRF 403、跨用户相同幂等键不共享、两用户列表/详情/取消隔离、未知/越权统一 404 `DELIVERY_BATCH_NOT_FOUND`，不暴露完整正文/`recipient_hash`/完整邮箱/artifact 位置。
- SEC-04（脱敏与无邮件发送部分通过；独立日志/真实 SMTP 未执行）：批次响应不回显完整正文、收件地址哈希或 SMTP 配置，测试 mock `MailSender` 全程无交互；`DeliveryPropertiesTest` 验证新增范围校验；独立日志审查/真实 SMTP 实发未执行。

**实际执行的验证：**

- 定向测试 `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B test -Dtest=DeliveryBatchIntegrationTest,DeliveryBatchTest,DeliveryBatchCursorTest,DeliveryPropertiesTest,DatabaseMigrationIntegrationTest,ModuleArchitectureTest,DeliveryIntegrationTest,DeliveryPreviewLimitsIntegrationTest` → `Tests run: 29, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（其中 `DeliveryBatchIntegrationTest` 4、`DeliveryBatchTest` 3、`DeliveryBatchCursorTest` 1、`DeliveryPropertiesTest` 3、`DatabaseMigrationIntegrationTest` 7、`ModuleArchitectureTest` 7、`DeliveryIntegrationTest` 2、`DeliveryPreviewLimitsIntegrationTest` 2）。
- 全量 `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 196, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（较阶段 5.1 的 186 项新增 10 项：`DeliveryBatchIntegrationTest` 4、`DeliveryBatchTest` 3、`DeliveryBatchCursorTest` 1、`DeliveryPropertiesTest` +1、`DatabaseMigrationIntegrationTest` +1）；集成测试使用嵌入式 PostgreSQL 17.12.0，Flyway V1–V4 成功应用。
- 静态检查：`git diff --check` 无输出；旧项目名/旧包名扫描无残留（Java `package` 声明均为 `com.openkindlerss`）；前端未修改，未重跑前端检查（沿用阶段 1 证据）。

**未验证或阻塞：**

- 本机无 Docker；Compose、容器构建/启动、独立 PostgreSQL 与容器网络验证未执行（沿用既有阻塞）；远端开发数据库仍只有 V1–V3，`V4` 尚未在远端应用且远端报告 PostgreSQL 16.3（项目基线 PostgreSQL 17）。
- 实际 EPUB 3 生成/下载端点/EPUBCheck、Quartz `DeliveryPlanJob` 自动调度、misfire/重启故障注入、真实 SMTP/Kindle 发送与设备阅读均未实现或未执行；阶段 5.2 仅提供批次快照与状态/租约原语。
- 真实公网 Feed/文章抓取、真实浏览器 E2E、前端接入、Linux x86_64/Windows/远程 CI 未执行；原版行为 V-01 至 V-10 仍为 TBD（尤其 V-04 规则语义、V-06 窗口/空包/迟到内容、V-08 容量/主题、V-10 重发/重试）。

**TBD/ADR 变化：** 未新增 ADR；采用迁移 `V4` 增加 `content_source`（保持 V1–V3 原样）、阶段 5.2 批次 `PLANNED` 快照语义与构建租约原语，候选窗口/内容/过滤语义保持项目候选并记录在 docs/02、docs/04、docs/05、docs/06、docs/10、docs/12；V-01 至 V-10 无变化。

**下一步入口条件：** 用户检查阶段 5.2 工作区改动后进入 5.3：EPUB 3 生成器（ZIP 第一项 STORED `mimetype`、container/OPF/nav/XHTML/CSS/cover、`FULL_TEXT`/`SUMMARY` 回退与安全校验、artifact/SHA-256/大小记录）、受保护下载端点与 EPUBCheck 实际运行；随后阶段 6 显式发送与阶段 7 自动调度恢复。不提交代码，等待用户检查。

### 2026-12-21 — 阶段 5.1 后端：投递计划 CRUD、版本化日窗口规则与只读候选预览

**完成内容：**

- **配置与边界**：新增 `delivery.max-items`（`DELIVERY_MAX_ITEMS`，默认 20，1–100）、`delivery.max-candidates`（`DELIVERY_MAX_CANDIDATES`，默认 500，1–5000 且 ≥ `max-items`）、`delivery.max-epub-bytes`（`DELIVERY_MAX_EPUB_BYTES`，默认 26214400，1024–104857600）；`DeliveryProperties` `@PostConstruct` 启动校验，接入 `AppConfiguration`、`application.yaml`、`.env.example`。未新增数据库迁移，V1–V3 保持不变；未使用数据库级联删除。
- **模块边界修正**：`library.application` 新增 `FilterEvaluation`/`FilterCandidateEvaluation` 与 `FilterRuleService.evaluate(userId, candidates)`，过滤规则预览与投递预览共用同一 `FilterRuleEvaluator` 与规则顺序/作用域语义；`FilterRuleService.preview` 改为复用 `evaluate`，行为保持不变。新增 `library.application.EntryWindowQueryStore`/`WindowEntryCandidate` 与 `library.adapter.persistence.JdbcEntryWindowQueryStore` 负责窗口候选 SQL，删除 delivery 内直接查询 library 表的草稿类；`delivery` 仅依赖 `library.application` 与 `subscription` 的 `application` 类型，通过 ArchUnit。
- **投递计划**：新增 `DeliveryPlan`、`DeliveryPlanDraft`、`DeliveryPlanView`、`DeliveryPlanStore`、`JdbcDeliveryPlanStore`、`DeliveryPlanService`、`DeliveryController`。`GET /api/v1/delivery-plan` 未配置返回 404 `DELIVERY_PLAN_NOT_FOUND`；`PUT /api/v1/delivery-plan` 校验 `kindleEmail`（去首尾空白、域名小写、ASCII 本地部分与多标签域名、总长 ≤ 320，失败 400 `INVALID_KINDLE_EMAIL` 且错误不含原值）、`timezone`（仅 JDK 可用 IANA ID，拒绝固定偏移，失败 400 `INVALID_TIMEZONE`）、`localTime`（ISO 本地时间且整秒，失败 400 `INVALID_LOCAL_TIME`，响应统一 `HH:mm:ss`）、`scheduleConfig`（缺省/null/空对象/`windowPolicy` 大小写不敏感 `DAILY_V1`，其他字段或未知策略 400 `INVALID_SCHEDULE_CONFIG`）；`enabled` 缺省为 false。首次保存 `planVersion=1`、`ruleVersion=1`，再次保存保留同一 `id` 并递增 `planVersion`；响应只返回脱敏 `kindleEmailMasked`，`DeliveryPlan.toString()` 输出 `<redacted>`，计划表不含 SMTP secret。
- **窗口规则**：新增 `DeliveryWindowPolicy.DAILY_V1`（版本 1）、`DeliveryWindow`。以计划时区本地 `localTime` 为日界计算相邻本地日边界半开窗口；DST 重叠取较早偏移、跳空按缺口顺延；`nextWindowAt` 在 `at` 早于当天边界时结束于当天，否则次日，恰在边界时取下一日；未知策略版本拒绝。
- **只读候选预览**：新增 `DeliveryPreviewService`、`DeliveryPreviewView`/`DeliveryPreviewItem`/`DeliveryPreviewSummary`。`POST /api/v1/delivery/preview` 可选 `{ "at": "<带偏移 ISO-8601>" }`（空/缺省用注入 `Clock`，空白/无偏移/非法时间 400 `INVALID_PREVIEW_TIME`），未配置计划 404；按计划策略计算窗口，只扫描当前用户 `enabled=true` 订阅关系覆盖且 `COALESCE(published_at, first_seen_at) ∈ [windowStart, windowEnd)` 的条目，按时间键倒序并受 `max-candidates` 扫描上限（多取 1 条判断 `scanTruncated`）；调用 `FilterRuleService.evaluate` 排除启用规则命中项后按顺序取前 `max-items` 条；内容来源 `article_content.status=READY` 且净化 HTML 非空白时 `FULL_TEXT`，否则使用安全摘要 `SUMMARY`，不读取非 READY 正文或原始 HTML；返回 `planVersion/ruleVersion/windowPolicy/timezone/windowStart/windowEnd/enabledRuleCount/maxItems/maxEpubBytes/items/summary`（含 `windowEntries/excludedByRules/included/truncated/scanTruncated/estimatedEpubBytes/exceedsMaxEpubBytes`）。估算为固定条目开销 + UTF-8 元数据/内容字节（空列表 0，否则含容器开销），不是实际 EPUB 大小。预览不写计划/批次/规则/正文，不调用 `MailSender`。
- **测试**：新增 `DeliveryWindowPolicyTest`（7 项）、`DeliveryIntegrationTest`（2 项，嵌入式 PostgreSQL 17.12.0 + MockMvc + mock `MailSender`）、`DeliveryPreviewLimitsIntegrationTest`（2 项，独立上下文覆盖 `max-items=2/max-candidates=3/max-epub-bytes=1024`）、`DeliveryPropertiesTest`（2 项）、`DeliveryPlanTest`（1 项）；覆盖 401/CSRF 403、参数校验与错误脱敏、计划版本递增/用户隔离、窗口边界与 DST、启用订阅与规则作用域、`READY` 正文/摘要回退、估算/截断、预览无副作用且不发送邮件、配置边界。
- **文档同步**：更新 `docs/02`、`docs/03`、`docs/04`、`docs/05`、`docs/06`、`docs/10`、`docs/12`、`docs/14`、`docs/16`、`docs/17`、`README.md`、`DEVELOPMENT.md`；前端按用户要求未修改。

**验收 ID 映射：**

- AC-06（部分）：`DeliveryIntegrationTest` 验证投递候选预览复用 `FilterRuleService.evaluate`/`FilterRuleEvaluator` 的启用规则、订阅作用域与规则间 OR 排除语义，返回 `enabledRuleCount` 与排除结果；候选范围只含启用订阅（与规则预览包含禁用订阅的差异已记录）；最终批次快照尚未实现，完整一致性待 5.2 验收；前端未接入；V-04 仍 TBD。
- AC-07（部分）：`DeliveryIntegrationTest` 与 `DeliveryPreviewLimitsIntegrationTest` 验证窗口候选/排序/估算/截断与超限标志、空窗口 0 估算、不写批次且 `MailSender` 无交互；实际 EPUB 大小与 EPUBCheck 待 5.3，预览 UI/浏览器 E2E 未执行；V-08 仍 TBD。
- AC-08（部分）：既有 `DatabaseMigrationIntegrationTest` 覆盖自动批次部分唯一索引与手动批次幂等约束；阶段 5.1 不创建批次，并发唯一键与快照稳定性待 5.2。
- SEC-01（部分）：`DeliveryIntegrationTest` 验证未认证 401、CSRF 403、两用户计划隔离与预览只读取本人启用订阅/规则；批次/附件授权待 5.2/5.3。
- SEC-04（部分）：响应与错误不包含完整 Kindle 邮箱，`DeliveryPlan.toString()` 脱敏；计划表不含 SMTP secret，预览不调用邮件发送；独立日志/SMTP 实发审查未执行。

**实际执行的验证：**

- 定向测试 `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B test -Dtest=DeliveryWindowPolicyTest,DeliveryIntegrationTest,DeliveryPreviewLimitsIntegrationTest,FilterRuleIntegrationTest,FilterRuleEvaluatorTest,ModuleArchitectureTest,DatabaseMigrationIntegrationTest` → `Tests run: 31, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（其中 `DeliveryWindowPolicyTest` 7、`DeliveryIntegrationTest` 2、`DeliveryPreviewLimitsIntegrationTest` 2、`FilterRuleIntegrationTest` 4、`FilterRuleEvaluatorTest` 3、`ModuleArchitectureTest` 7、`DatabaseMigrationIntegrationTest` 6）。
- 全量 `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 186, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（较阶段 4.3 的 172 项新增 14 项：`DeliveryWindowPolicyTest` 7、`DeliveryIntegrationTest` 2、`DeliveryPreviewLimitsIntegrationTest` 2、`DeliveryPropertiesTest` 2、`DeliveryPlanTest` 1）；集成测试使用嵌入式 PostgreSQL 17.12.0，Flyway V1–V3 成功应用。
- 静态检查：`git diff --check` 无输出；`DeliveryPropertiesTest` 2 项在 `clean verify` 日志中通过（`Time elapsed: 0.002 s`）；旧项目名/旧包名扫描无残留；`compose.yaml`、迁移文件与前端未修改，未重跑前端检查（沿用阶段 1 证据）。

**未验证或阻塞：**

- 本机无 Docker；Compose、容器构建/启动、独立 PostgreSQL 与容器网络验证未执行（沿用既有阻塞）。
- 实际 EPUB 3 生成、EPUBCheck、批次快照/唯一键落库、自动调度（Quartz `DeliveryPlanJob`）、misfire/恢复、真实 SMTP/Kindle 发送和设备阅读均未实现或未执行。
- 真实公网 Feed/文章抓取、真实浏览器 E2E、前端接入、Linux x86_64/Windows/远程 CI 未执行；远端数据库实际报告 PostgreSQL 16.3，与项目 PostgreSQL 17 基线存在偏差。
- 原版行为 V-01 至 V-10 仍为 TBD（尤其 V-04 过滤语义、V-06 窗口/执行时刻、V-08 容量与主题、V-10 重发）。

**TBD/ADR 变化：** 未新增 ADR；按既有模块化单体/无数据库级联删除约束实现，窗口策略集中到版本化 `DeliveryWindowPolicy.DAILY_V1`（候选语义，V-06 仍 TBD）。

**下一步入口条件：** 用户检查本阶段 5.1 改动后，进入阶段 5.2 批次快照与自动批次唯一键（`delivery_batch`/`delivery_batch_item`、手动 `trigger_request_id` 幂等、租约与状态机），随后 5.3 EPUB 3 生成、安全校验、下载端点与 EPUBCheck；不提交代码，等待用户检查。

### 2026-12-21 — 阶段 4.3 后端：过滤规则 CRUD、作用域、预览与订阅删除业务层清理

**完成内容：**

- **配置与事务边界**：未新增数据库迁移，V1–V3 保持不变；不使用数据库外键级联删除（`filter_rule_subscription_id_fkey` 保持默认 NO ACTION）。`LibraryProperties` 新增 `filterValueMax`（`library.filter-value-max` / `LIBRARY_FILTER_VALUE_MAX`，默认 500，启动时校验为正数），同步 `AppConfiguration`、`application.yaml`、`.env.example`。
- **领域与评估语义**：新增 `FilterField`（`TITLE/AUTHOR/SUMMARY/BODY`）、`FilterOperator`（`CONTAINS/NOT_CONTAINS/EQUALS/REGEX`）、`FilterRule`、`FilterRuleEvaluator`、`FilterCandidate` 等。字段/操作符解析去空白且大小写不敏感，响应返回大写枚举；文本比较使用 `Locale.ROOT` 小写后的大小写不敏感子串/整体匹配；空或 `null` 字段按空字符串处理（因此 `NOT_CONTAINS` 命中缺失字段）；`BODY` 只读取 `article_content.status='READY'` 的 `plain_text`，不回退摘要或原始 HTML；`REGEX` 在创建、更新与评估路径均明确拒绝为 400 `UNSUPPORTED_FILTER_OPERATOR`，不静默降级为文本匹配。规则独立匹配，任意启用的作用域内规则命中即排除（规则间 OR，不支持 AND/OR 分组）。
- **CRUD 与作用域**：新增 `FilterRuleStore`/`JdbcFilterRuleStore`、`FilterRuleService`、`FilterRuleView`/`FilterRuleDraft`/`FilterRuleUpdate`、`FilterRuleController`。`GET /api/v1/filter-rules` 返回当前用户全部规则（含禁用）按 `position ASC, created_at ASC, id ASC`；`POST /api/v1/filter-rules` 校验名称去空白后 1–200、字段/操作符、匹配值去空白后 1–`library.filter-value-max`，`enabled` 缺省 `true`，`position` 追加到当前用户末尾（`MAX(position)+1`），作用域订阅必须属于当前用户（不存在或他人订阅 404 `SUBSCRIPTION_NOT_FOUND`，包含禁用订阅），返回 201 `{ "rule": ... }`；`PATCH /api/v1/filter-rules/{id}` 支持部分更新与显式 `"subscriptionId": null` 清除作用域，空更新 400 `NO_CHANGES`，负 `position` 400 `INVALID_FILTER_POSITION`，返回 200 `{ "rule": ... }`；`DELETE /api/v1/filter-rules/{id}` 返回 204，未知或他人规则统一 404 `FILTER_RULE_NOT_FOUND`。写端点受全局 CSRF 校验。
- **订阅删除业务层清理**：新增 `subscription.application.SubscriptionDeletionHandler` 端口与 `library.application.FilterRuleSubscriptionCleanup` 实现；`SubscriptionService.delete` 标注 `@Transactional`，在同一事务内先校验订阅归属、调用所有清理端口删除当前用户限定到该订阅的过滤规则、再删除订阅记录，任一步失败回滚整个事务；用户级全局规则保留。单删与批量 `UNSUBSCRIBE` 均经过 `SubscriptionService.delete`，因此共用同一清理逻辑，不依赖数据库级联删除。
- **只读预览**：`POST /api/v1/filter-rules/preview` 可选请求体仅接受 `{ "limit": n }`（默认 20、范围 1–`library.page-size-max=100`，非法 400 `INVALID_PAGE_SIZE`，类型错误 400 `INVALID_REQUEST`）；单条参数化 SQL 读取当前用户订阅可见的近期条目（按 `COALESCE(published_at, first_seen_at) DESC, id DESC` 取 `limit` 条）及 `READY` 正文纯文本，在内存中评估当前用户全部启用规则，返回 `enabledRuleCount`、`items`（完整 `EntrySummary`、`excluded`、按规则顺序的 `matchedRuleIds`）、`summary`（`evaluated/excluded/included`）。预览不持久化规则或条目状态，不读取原始 HTML/非 `READY` 正文，不评估未保存草稿规则，跨用户条目与其他用户规则不参与。
- **测试**：新增 `FilterRuleEvaluatorTest`（3 项）覆盖操作符/大小写/空字段/作用域/顺序/禁用规则/`REGEX` 拒绝；新增 `FilterRuleIntegrationTest`（4 项，嵌入式 PostgreSQL 17.12.0 + MockMvc，不访问外网）覆盖 401/CSRF 403、CRUD 与默认值/排序/大小写归一化、PATCH 部分更新与显式清除作用域、用户与作用域订阅隔离（404）、全部校验错误码、预览近期条目/`limit`/订阅作用域/禁用忽略/`READY` 正文字面匹配/多规则 OR 与 `matchedRuleIds` 顺序/汇总/预览不落库，以及删除订阅时由 Java 业务层清理限定规则并保留全局规则；`DatabaseMigrationIntegrationTest` 新增断言 `filter_rule_subscription_id_fkey` 删除动作为 NO ACTION，Flyway 版本断言保持 `1,2,3`；`EntryLibraryIntegrationTest` 清理时先删除 `app.filter_rule`，避免共享测试库残留的规则阻断订阅清理（同时验证无数据库级联）。
- **文档同步**：更新 `docs/02`、`docs/04`、`docs/05`、`docs/06`、`docs/07`、`docs/12`、`docs/14`、`docs/16`、`docs/17`、`README.md`、`DEVELOPMENT.md`、`.env.example`；前端按用户要求未修改。

**验收 ID 映射：**

- AC-06（部分：后端规则 CRUD/校验/预览自动化通过；投递候选一致性与前端未完成）：`FilterRuleEvaluatorTest` 与 `FilterRuleIntegrationTest` 验证字段/操作符语义与 `REGEX` 拒绝、启用/禁用与 position 排序、用户级与订阅作用域规则、规则间 OR 排除、空字段及 `READY` 正文边界、预览命中规则 ID/汇总且不改库、删除订阅时由业务层同事务清理限定规则；投递批次尚未实现，预览与实际投递候选一致性待阶段 5 复用 `FilterRuleEvaluator` 后验收；前端界面与浏览器验证未执行；V-04 原版过滤语义仍 TBD。
- SEC-01（部分）：`FilterRuleIntegrationTest` 验证全部规则端点未认证 401、写端点缺失 CSRF 403、两用户规则列表隔离、越权 PATCH/DELETE 404 `FILTER_RULE_NOT_FOUND`、使用他人订阅作为作用域 404 `SUBSCRIPTION_NOT_FOUND`、预览只返回当前用户订阅可见条目并只评估本人规则；批次/附件资源授权待阶段 5–6。
- SEC-04（部分）：规则匹配不执行用户提供的正则（`REGEX` 明确拒绝），规则读写与预览 SQL 全部参数化且带当前 `user_id`/作用域归属校验，预览仅返回当前用户可见条目的既定元数据字段，不读取原始 HTML 或跨用户数据；独立日志审查未执行。

**实际执行的验证：**

- 改为业务层清理后执行定向 `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean test -Dtest=FilterRuleEvaluatorTest,FilterRuleIntegrationTest,DatabaseMigrationIntegrationTest,ModuleArchitectureTest,CatalogSubscriptionIntegrationTest` → `Tests run: 25, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（其中 `FilterRuleEvaluatorTest` 3、`FilterRuleIntegrationTest` 4、`DatabaseMigrationIntegrationTest` 6、`ModuleArchitectureTest` 7、`CatalogSubscriptionIntegrationTest` 5）。
- 随后执行全量 `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 172, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（较阶段 4.2 的 164 项新增 8 项）；集成测试使用嵌入式 PostgreSQL 17.12.0，Flyway V1–V3 成功应用。
- 静态检查：`git diff --check` 无输出；旧项目名扫描无残留；前端未修改，未重跑前端检查（沿用阶段 1 证据）。

**未验证或阻塞：**

- 本机无 Docker：Compose/容器/独立 PostgreSQL/真实 NAS 部署验证继续阻塞；阶段 1 运行验证阻塞仍在。
- 远端开发数据库（`192.168.50.8:15432`，实际报告 PostgreSQL 16.3）未执行任何新迁移（阶段 4.3 无迁移，V1–V3 已有）；版本偏差仍存在。
- 过滤规则首版仅支持规则间 OR，不支持 AND/OR 分组表达式、正则（明确拒绝）、规则导入导出、草稿规则预览或指定条目 ID 预览；规则配置改变后对已发现旧条目的回算范围仍 TBD，预览与实际投递候选一致性待阶段 5 实现后验证；V-04 过滤语义与 V-05 搜索语义仍 TBD。
- 前端未接入过滤规则页面；浏览器 E2E、真实浏览器手工验收与移动端未执行（用户要求暂不做前端/移动端）。
- 真实公网 Feed/文章抓取、真实进程重启/Quartz misfire 故障注入、远程 CI、Linux/macOS x86_64 与 Windows 实际运行未覆盖。

**TBD/ADR 变化：** 无新增 ADR；新增阶段 4.3 过滤规则候选实现、订阅删除业务层清理语义（不使用数据库级联删除）与 `library.filter-value-max` 默认配置记录在 docs/02、docs/04、docs/05、docs/06、docs/07、docs/12；V-01 至 V-10 无变化。

**下一步入口条件：** 等待用户检查并提交阶段 2/3/4.1/4.2/4.3 工作区改动；阶段 4 后端切片已完成，下一阶段（阶段 5 EPUB 3 生成）需先按路线图确认入口条件与 V-04/V-05 等未决语义，并复用 `FilterRuleEvaluator` 保证投递候选与预览一致；阶段 1 的 Docker/Compose/真实浏览器与 HTTPS 代理验证仍待有 Docker 环境时补做。

### 2026-12-21 — 阶段 4.2 后端：条目列表、搜索、收藏与用户隔离

**完成内容：**

- **配置与游标**：新增 `LibraryProperties`（`library.page-size-default` 默认 20、`library.page-size-max` 默认 100、`library.search-query-max` 默认 200，启动时范围校验）并接入 `AppConfiguration`、`application.yaml`、`.env.example`。新增 `LibraryCursor`（URL 安全 Base64 编码 `(时间戳, 条目 ID)`，非法/超长游标统一 400 `INVALID_CURSOR`）、`EntryListFilter`、`EntryPage`、`EntryListService`、`FavoriteStore`、`EntrySummaryRowMapper`、`JdbcFavoriteStore`、`FavoriteController`；扩展 `EntryQueryStore`/`JdbcEntryQueryStore`/`EntryController`。未新增数据库迁移，复用 V1 的 `app.feed_entry`、`app.article_content`、`app.subscription` 与 `app.favorite` 表及既有索引。
- **条目列表与搜索**：`GET /api/v1/entries` 仅返回当前用户存在订阅关系（当前包含禁用订阅，候选语义待确认）的来源条目，使用单条参数化 SQL 在同一查询内计算当前用户 `favorite` 标记，按 `(COALESCE(published_at, first_seen_at) DESC, id DESC)` 稳定排序与 opaque 游标分页；支持 `feedSourceId`、`from`（含）/`to`（不含，作用于生效时间 `COALESCE(published_at, first_seen_at)`，ISO-8601 带偏移）、`favorite=true|false` 及 `query` 组合过滤。`query` 去首尾空白后限制长度，对 `feed_entry.title/author/summary` 与 `article_content.status='READY'` 的 `plain_text` 使用参数化 `ILIKE` 子串匹配并转义 `%`/`_`/`\`，不读取原始 HTML 或非 `READY` 正文；无正文条目仍按元数据返回并可搜索。`limit`/`query`/时间范围/游标/类型错误分别返回 400 `INVALID_PAGE_SIZE`、`INVALID_QUERY`、`INVALID_TIME_RANGE`、`INVALID_CURSOR`、`INVALID_REQUEST`。当前搜索未使用 `tsvector`/GIN，中文分词、相关度排序与默认排序语义 V-05 保持 TBD。
- **收藏与用户隔离**：`PUT /api/v1/entries/{id}/favorite` 在条目对当前用户可见（当前订阅关系或已有收藏）时以 `INSERT ... ON CONFLICT (user_id, feed_entry_id) DO NOTHING` 幂等写入收藏，返回 200 `{ "entryId": ..., "favorite": true }`；`DELETE /api/v1/entries/{id}/favorite` 按同一可见性校验后幂等删除当前用户收藏关系并返回 204；未知或不可见条目统一 404 `ENTRY_NOT_FOUND`，写端点受全局 CSRF 校验（缺失/错误 403 `CSRF_FAILED`）。`GET /api/v1/favorites` 仅查询当前用户自己的收藏，按 `(favorite.created_at DESC, feed_entry_id DESC)` 游标分页。取消订阅不删除已有收藏：收藏条目保留在 `/favorites` 与详情访问中，但不再出现在仅按订阅关系计算的 `/entries` 列表；取消收藏后若已无订阅关系则不可见。
- **测试**：新增 `LibraryCursorTest`（2 项）验证游标编解码与非法输入；新增 `EntryLibraryIntegrationTest`（3 项，嵌入式 PostgreSQL 17.12.0 + MockMvc，不访问外网）覆盖未认证 401、CSRF 403、订阅来源用户隔离、稳定分页不重不漏、来源/时间/收藏/关键词过滤、标题/作者/摘要/`READY` 正文纯文本搜索、无正文元数据命中、非 `READY` 正文不命中、`%`/`_` 转义、收藏幂等与取消、跨用户收藏隔离、取消订阅保留收藏、收藏列表分页与全部参数校验错误码。
- **文档同步**：更新 `docs/02`、`docs/04`、`docs/05`、`docs/06`、`docs/07`、`docs/12`、`docs/14`、`docs/16`、`docs/17`、`README.md`、`DEVELOPMENT.md`、`.env.example`；前端按用户要求未修改。

**验收 ID 映射：**

- AC-05（部分：后端 API/数据库自动化通过；UI 测试与前端接入未执行）：`LibraryCursorTest`、`EntryLibraryIntegrationTest` 验证搜索明确字段（标题/作者/摘要/`READY` 正文纯文本）与来源/时间/收藏过滤、稳定分页、无正文元数据命中、收藏与取消收藏幂等、按用户隔离和收藏列表分页；当前搜索为 `ILIKE` 子串匹配，相关度/顺序 V-05 仍 TBD；前端搜索/收藏页面与 UI 测试未执行。
- SEC-01（部分）：`EntryLibraryIntegrationTest` 验证两用户订阅来源隔离、收藏关系与收藏列表隔离、未知或他人不可见条目收藏/取消收藏统一 404 `ENTRY_NOT_FOUND`、写端点未认证 401 与缺失 CSRF 403；批次/附件资源授权待阶段 5–6。
- SEC-04（部分）：列表/搜索/收藏响应只返回条目元数据与当前用户 `favorite` 标记，不返回其他用户收藏关系、原始 HTML 或内部 SQL；搜索参数全部绑定且转义通配符。独立日志审查未执行。

**实际执行的验证：**

- 先执行 `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B test -Dtest=LibraryCursorTest,EntryLibraryIntegrationTest,ModuleArchitectureTest` → `Tests run: 12, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（其中 `LibraryCursorTest` 2、`EntryLibraryIntegrationTest` 3、`ModuleArchitectureTest` 7）。
- 修正搜索 SQL 仅匹配 `article_content.status='READY'` 并补充非 `READY` 正文不命中用例后，执行全量 `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 164, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（较阶段 4.1 的 159 项新增 5 项）；集成测试使用嵌入式 PostgreSQL 17.12.0，Flyway V1–V3 成功应用。
- 静态检查：`git diff --check` 无输出；旧项目名扫描无残留；前端未修改，未重跑前端检查（沿用阶段 1 证据）。

**未验证或阻塞：**

- 本机无 Docker：Compose/容器/独立 PostgreSQL/真实 NAS 部署验证继续阻塞；阶段 1 运行验证阻塞仍在。
- 搜索当前为参数化 `ILIKE` 子串匹配，未建立 `tsvector`/GIN 全文索引；真实语言样本下的中文分词、相关度权重、排序语义 V-05 与真实数据规模查询计划未验证；`COALESCE(published_at, first_seen_at)` 排序/过滤未新增表达式索引。
- 条目列表与详情可见性包含已禁用的订阅关系，是否应排除待产品确认；取消订阅后保留收藏但在 `/entries` 隐藏的候选语义待产品确认。
- 前端未接入条目列表/搜索/收藏；浏览器 E2E、真实浏览器手工验收与移动端未执行（用户要求暂不做前端/移动端）。
- 过滤规则 CRUD/预览与规则评估尚未实现；V-04 过滤语义与 V-05 搜索语义仍 TBD。
- 真实公网 Feed/文章抓取、真实进程重启/Quartz misfire 故障注入、远程 CI、Linux/macOS x86_64 与 Windows 实际运行未覆盖；远端数据库实际报告 PostgreSQL 16.3 的版本偏差仍存在。

**TBD/ADR 变化：** 无新增 ADR；新增阶段 4.2 条目列表/搜索/收藏候选实现与默认配置记录在 docs/02、docs/04、docs/05、docs/06、docs/07、docs/12；V-01 至 V-10 无变化。

**下一步入口条件：** 等待用户检查并提交阶段 2/3/4.1/4.2 工作区改动后，继续阶段 4 最后一个切片（过滤规则 CRUD/预览与评估，先明确 V-04 过滤语义候选实现与规则执行边界）；保持 `clean verify` 通过并复用现有用户隔离与错误包络；阶段 1 的 Docker/Compose/真实浏览器与 HTTPS 代理验证仍待有 Docker 环境时补做。

### 2026-12-19 — 阶段 4.1 后端：正文抓取、净化、条目详情与正文重试

**完成内容：**

- **正文抓取与错误映射**：新增 `content` 模块（`ArticleContentStatus`、`ArticleContentRecord`、`ArticleContentView`、`ArticleFetchTarget`、`ArticleDocument`、`ArticleFetcher`、`ArticleExtractor`、`ArticleContentStore`、`ArticleContentService`、`JdbcArticleContentStore`、`SafeArticleFetcher`、`ReadabilityArticleExtractor`、`ArticleFetchJob`、`ContentScheduleConfiguration`）。`SafeArticleFetcher` 通过 `catalog.application.FeedFetcher` 端口委托现有 `SafeFeedFetcher`，复用 URL 语法/SSRF 公网地址策略、连接时 `ValidatingDnsResolver` 二次校验、逐跳重定向校验与 HTTPS→HTTP 降级拒绝、TLS 校验、超时和 2 MiB 响应体上限；仅接受 `text/html`/`application/xhtml+xml`，将 Feed 错误映射为 `INVALID_ARTICLE_URL`、`ARTICLE_BLOCKED`、`ARTICLE_TOO_LARGE`、`ARTICLE_HTTP_ERROR`、`ARTICLE_TIMEOUT`、`ARTICLE_DNS_FAILED`、`ARTICLE_TLS_FAILED`、`ARTICLE_REDIRECT_INVALID`、`ARTICLE_REDIRECT_LIMIT`、`ARTICLE_FETCH_FAILED` 并保留可重试标记，不返回远端响应体或完整敏感 URL。
- **Readability4J + Jsoup 净化**：`pom.xml` 新增 `net.dankito.readability4j:readability4j:1.0.8`。`ReadabilityArticleExtractor` 解析前移除 script/style/noscript/iframe/frame/frameset/object/embed/form/input/button/textarea/select/option/link/meta/base/svg/math；按 BOM/meta 探测编码并以最终响应 URL 为基准解析；DOM 节点数超过 `content.fetch.max-dom-nodes`（默认 50,000）或净化 HTML 超过 `max-sanitized-chars`（默认 500,000）标记 `ARTICLE_TOO_LARGE`；使用 allowlist 保留标题/段落/列表/引用/表格/代码/强调/链接/图片/figcaption 等语义元素，拒绝事件属性、内联样式、`javascript:`/`data:` 协议与嵌入内容，相对链接/图片绝对化为 HTTP(S)，`a[href]` 附加 `rel="nofollow noopener noreferrer"`；纯文本超过 `max-plain-text-chars` 截断，短于 `min-text-length`（默认 200）返回空并标记 `ARTICLE_EXTRACT_EMPTY`。
- **状态机、租约与重试调度**：`ArticleContentService.fetchDue()` 先为缺失正文记录的条目补建 `PENDING`，再以 `FOR UPDATE SKIP LOCKED` 原子领取到期 `PENDING`/`RETRY_WAIT` 或租约过期 `FETCHING` 任务并增加尝试次数；每次领取生成独立 `lease_owner`，网络与提取在数据库事务外执行，单篇异常隔离；回写 `READY`/`RETRY_WAIT`/`UNAVAILABLE` 时均以 `lease_owner` + `FETCHING` 条件保护，手动重试清空租约后旧任务不能覆盖结果。成功写入净化 HTML、纯文本、`extractor_name=readability4j+jsoup`、`processor_version=v1`、`fetched_at` 与 `feed_entry.content_hash`（纯文本 SHA-256）；无原文 URL/非法 URL、不支持内容类型、永久 HTTP/提取失败直接 `UNAVAILABLE`；可重试错误按 `content.fetch.retry-base` 指数退避、`retry-max` 封顶、`jitter-ratio` 抖动，达到 `max-attempts` 后 `UNAVAILABLE`。`ContentScheduleConfiguration` 在 `content.fetch.enabled=true` 时注册 Quartz 持久化作业 `content/article-fetch-job` 与固定间隔触发器 `content/article-fetch-trigger`（`@DisallowConcurrentExecution`，misfire `NEXT_WITH_REMAINING_COUNT`）；关闭自动任务时手动重试端点仍可用。
- **配置与依赖边界**：新增 `ContentFetchProperties`（`content.fetch.enabled/schedule-interval/initial-delay/batch-size/lease-duration/max-attempts/retry-base/retry-max/jitter-ratio/min-text-length/max-dom-nodes/max-sanitized-chars/max-plain-text-chars`，启动时范围校验）并接入 `AppConfiguration`、`application.yaml`、`.env.example`、`DEVELOPMENT.md`；测试基类默认 `content.fetch.enabled=false` 避免后台任务干扰断言。跨模块仅通过 `catalog.application.FeedFetcher` 与 `content.application.ArticleContentService` 协作，`ModuleArchitectureTest` 全部通过；未新增数据库迁移，复用 `article_content` 既有表/约束与 `idx_article_content_fetch` 索引，`article_content` 仍通过 JDBC 持久化以使用 `SKIP LOCKED` 与条件更新。
- **条目详情与正文重试 API**：新增 `library` 模块（`EntrySummary`、`EntryDetailView`、`EntryQueryStore`、`EntryDetailService`、`JdbcEntryQueryStore`、`EntryController`）。`GET /api/v1/entries/{id}` 返回条目元数据、收藏标记与正文状态/净化内容（仅 `READY` 返回 `sanitizedHtml`/`plainText`，其他状态为 `null`，仍返回 feed 摘要与原文链接）；`POST /api/v1/entries/{id}/content/retry` 将可见条目正文重置为 `PENDING` 返回 `{ "content": ... }`。两者均校验当前用户存在条目所属源的订阅关系（当前包含禁用订阅，候选语义）或已收藏该条目，他人或不存在条目统一 404 `ENTRY_NOT_FOUND`；`POST` 受 CSRF 校验（缺失 403 `CSRF_FAILED`）。
- **测试**：新增 `ReadabilityArticleExtractorTest`（4）、`SafeArticleFetcherTest`（3）、`ArticleContentIntegrationTest`（5，嵌入式 PostgreSQL 17.12.0 + MockMvc + `@Primary` 假正文抓取器，不访问外网）；覆盖净化与恶意 HTML 清理、内容类型/错误映射、`READY` 存储与 `content_hash`、条目详情 401/订阅或收藏可见/越权 404、CSRF 403、正文重试重置、可重试退避到 `UNAVAILABLE` 与手动恢复、永久失败/无 URL、过期租约回收、抓取中手动重试后旧任务不能覆盖、第二用户不可重试。
- **文档同步**：更新 `docs/02`、`docs/04`、`docs/05`、`docs/06`、`docs/07`、`docs/10`、`docs/12`、`docs/14`、`docs/16`、`docs/17`、`README.md`、`DEVELOPMENT.md`、`.env.example`；前端按用户要求未修改。

**验收 ID 映射：**

- AC-04（部分：后端自动化通过，前端/手工验证未执行）：`ReadabilityArticleExtractorTest` 验证正文成功提取、净化后脚本/事件属性/危险 URL/嵌入内容不可执行与过短内容返回空；`ArticleContentIntegrationTest` 验证 `READY` 状态返回净化正文与纯文本、失败状态清楚记录为 `RETRY_WAIT`/`UNAVAILABLE` 且 feed 标题/摘要/原文链接仍返回、手动重试恢复；前端展示与真实浏览器手测未执行。
- SEC-01（部分）：`ArticleContentIntegrationTest` 验证条目详情/正文重试未认证 401、订阅或收藏关系可见、未订阅且未收藏的第二用户统一 404 `ENTRY_NOT_FOUND`；`EntryLibraryIntegrationTest` 验证条目列表/收藏列表/收藏写端点用户隔离与不可见条目 404；批次/附件授权留待后续阶段。
- SEC-02（部分）：正文抓取复用阶段 2/3 的 `FeedUrlPolicy`/`PublicAddressPolicy`/`ValidatingDnsResolver`/`SafeFeedFetcher` 防护，`SafeArticleFetcherTest` 验证内容类型白名单与正文错误码映射；真实公网文章抓取、DNS rebinding/重定向网络级测试和容器出站策略未执行。
- SEC-03（部分）：`ReadabilityArticleExtractorTest`、`ArticleContentIntegrationTest` 验证净化器移除 script/style/form/iframe/input、`onclick`/`onerror`、`javascript:` 与内联样式并绝对化安全链接；前端未渲染该 API，EPUB 输出待阶段 5。
- SEC-04（部分）：正文错误响应和日志不包含远端响应体、解析堆栈或完整敏感 URL，`article_content.last_error_code` 只保存稳定错误码；未做独立日志审计与真实公网响应审查。

**实际执行的验证：**

- 先执行 `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B test -Dtest=ReadabilityArticleExtractorTest,SafeArticleFetcherTest,ArticleContentIntegrationTest,ModuleArchitectureTest` → `Tests run: 19, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（其中 `ReadabilityArticleExtractorTest` 4、`SafeArticleFetcherTest` 3、`ArticleContentIntegrationTest` 5、`ModuleArchitectureTest` 7）。
- 随后执行全量 `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 159, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（较阶段 3 的 147 项新增 12 项）；集成测试使用嵌入式 PostgreSQL 17.12.0，Flyway V1–V3 成功应用。
- 静态检查：`git diff --check` 无输出；旧项目名扫描无残留；前端未修改，未重跑前端检查（沿用阶段 1 证据）。

**未验证或阻塞：**

- 本机无 Docker：Compose/容器/独立 PostgreSQL/真实 NAS 部署验证继续阻塞；阶段 1 运行验证阻塞仍在。
- 真实公网文章页面抓取、真实 HTTP 客户端正文端到端、真实 HTTPS/TLS/重定向与 DNS rebinding 网络级测试、恶意超大页面压力样本未执行；`ArticleContentIntegrationTest` 注入假 `ArticleFetcher`，不访问外网。
- 前端未接入条目详情/正文展示与重试；浏览器 E2E 与手动验收未执行（用户要求暂不做前端/移动端）。
- 单来源正文抓取开关、图片下载/内嵌、站点级选择器、robots.txt/速率限制策略、提取器版本升级重处理任务尚未实现；自动正文抓取的真实 Quartz misfire/进程中断恢复与多实例集群模式未执行。
- 当前条目可见性包含已禁用的订阅关系，是否应排除待产品确认；搜索列表/全文检索、收藏 CRUD、过滤规则 CRUD/预览未实现；V-01 至 V-10 仍为 TBD（其中 V-04/V-05 与正文提取成功条件/搜索过滤语义相关）。
- 远端数据库实际报告 PostgreSQL 16.3 的版本偏差仍存在；远程 CI、Linux/macOS x86_64 与 Windows 实际运行未覆盖。

**TBD/ADR 变化：** 无新增 ADR；新增阶段 4.1 正文抓取/净化/重试/条目详情候选实现与默认配置记录在 docs/02、docs/04、docs/05、docs/06、docs/07、docs/10、docs/12；V-01 至 V-10 无变化。

**下一步入口条件：** 等待用户检查并提交阶段 2/3/4.1 工作区改动后，继续阶段 4 后续切片（建议：`GET /api/v1/entries` 列表/搜索与收藏 CRUD，随后过滤规则 CRUD/预览），保持 `clean verify` 通过并复用现有用户可见性边界；阶段 1 的 Docker/Compose/真实浏览器与 HTTPS 代理验证仍待有 Docker 环境时补做。

### 2026-12-18 — 阶段 3 后端：调度轮询与条目标准化

**完成内容：**

- **Quartz JDBC 与迁移**：新增 `spring-boot-starter-quartz`、`V3__quartz_schema.sql`（独立 `quartz` schema 的 11 张 Quartz 2.5 官方表/索引，全部表与列带中文注释，去掉 DROP）、`application.yml` 的 `spring.quartz.*`（JDBC、`initialize-schema=never`、`PostgreSQLDelegate`、`tablePrefix=quartz.qrtz_`、单实例非 cluster），由 Flyway 统一管理。
- **轮询配置与端口**：新增 `PollingProperties`（`polling.enabled/schedule-interval/initial-delay/batch-size/lease-duration/retry-base/retry-max/jitter-ratio`，启动时范围校验）并接入 `AppConfiguration`、`application.yml`、`.env.example`。扩展 `FeedFetcher`/`FetchedDocument` 支持 ETag/Last-Modified 条件请求和 304；扩展 `SafeFeedFetcher` 发送 `If-None-Match`/`If-Modified-Since`、保留 SSRF/重定向/超时/大小限制；扩展 `FeedSourcePollStore`/`JdbcFeedSourcePollStore` 原子租约领取、到期源查询、成功/失败回写；`FeedSource` 成功响应清空旧 validators 缺失值，304 保留旧值。
- **条目解析与去重**：`ParsedFeed`/`ParsedFeedEntry`/`RomeFeedParser` 新增 GUID/Atom ID、链接、标题、作者、摘要、发布日期、源更新时间字段映射；缺失日期保持 null。`FeedEntryNormalizer` 实现带 `v1:` 前缀去重键：规范化 GUID → 规范化条目 URL → `(feed_source_id, 规范化标题, published_at)` SHA-256；非法/阻止主机链接回退其他身份字段，无身份字段条目跳过但计入 `entries_seen`。`JdbcFeedEntryStore` 使用 `INSERT ... ON CONFLICT (feed_source_id, dedupe_key) DO NOTHING` + 批量更新保证幂等。
- **轮询、诊断与退避**：新增 `ingestion` 模块（`PollRunStatus`、`FeedEntryDraft`、`FeedEntryStore`、`PollRunStore`、`PollOutcome`、`FeedEntryNormalizer`、`FeedPollService`、`JdbcFeedEntryStore`、`JdbcPollRunStore`、`SourcePollJob`、`PollingScheduleConfiguration`）。`FeedPollService.pollDueSources()` 按 `next_poll_at` 领取最多 `batch-size` 个到期 `ACTIVE` 源，单源异常隔离；`pollSourceNow()` 执行手动刷新。抓取/解析在事务外，条目写入、`poll_run` 回写与源状态更新在同一短事务内；`poll_run` 抓取前以 `FAILED` 占位，完成时回写状态/统计/错误码/validators。可重试错误进入 `RETRY_WAIT` 指数退避加抖动（`retry-base` 默认 5m、`retry-max` 默认 6h、`jitter-ratio` 默认 0.2）；非重试 `FEED_HTTP_ERROR`、`FEED_PARSE_FAILED`、`FEED_TOO_LARGE`、`FEED_URL_BLOCKED`、`FEED_REDIRECT_INVALID`、`FEED_REDIRECT_LIMIT` 标记源 `INVALID`。自动任务通过 Quartz `@DisallowConcurrentExecution` 限制并发；租约过期（含进程崩溃遗留 `POLLING`）由后续到期查询回收。
- **手动刷新 API**：`POST /api/v1/subscriptions/{id}/refresh` 校验会话、CSRF 与订阅归属（他人订阅 404 `SUBSCRIPTION_NOT_FOUND`），对共享源同步执行受限刷新并返回 200 `{ "poll": { ... } }` 结果摘要；源非 `ACTIVE` 返回 409 `FEED_SOURCE_UNAVAILABLE`，租约被占用返回 409 `FEED_POLL_IN_PROGRESS`（`retryable=true`）。与基线“后台轮询返回 poll_run_id”的差异已在 docs/06 记录为同步受限刷新（响应含 `pollRunId` 与摘要），异步 202 语义待后续确认。
- **测试与清理**：新增 `PollingIntegrationTest`（6）、`FeedEntryNormalizerTest`（5）、`QuartzSchedulingIntegrationTest`（1），扩展 `RomeFeedParserTest`（+1 条目字段/日期映射）与 `DatabaseMigrationIntegrationTest`（V3 与 quartz 表/列注释断言）；修复跨测试类共享 PostgreSQL 时 `CatalogSubscriptionIntegrationTest` 清理未删除 `poll_run` 导致的外键错误。
- **文档同步**：更新 `docs/04`、`docs/05`、`docs/06`、`docs/07`、`docs/10`、`docs/12`、`docs/14`、`docs/16`、`docs/17`、`README.md`、`DEVELOPMENT.md`、`.env.example`；前端按用户要求未修改。

**验收 ID 映射：**

- AC-03：`PollingIntegrationTest` 覆盖首次轮询入库、重复轮询不重复、条件请求 304、失败隔离/退避、永久失败、`/refresh`；`RomeFeedParserTest` 覆盖 RSS/Atom 条目字段；`FeedEntryNormalizerTest` 覆盖去重键。真实公网 Feed 与真实定时触发/重启故障注入未执行。
- AC-11（部分）：`DatabaseMigrationIntegrationTest` 验证 V3 quartz 表/注释，`QuartzSchedulingIntegrationTest` 验证作业/触发器持久化，`PollingIntegrationTest` 验证过期租约回收；未执行真实进程中断、Quartz misfire 与后续 SMTP UNCERTAIN 恢复。
- SEC-01：`/refresh` 对未认证 401、缺失 CSRF 403、他人订阅 404、成功刷新仅作用于当前用户可见订阅；条目本身为共享源数据，无跨用户私有泄漏。
- SEC-04/SEC-02：轮询沿用受限抓取/SSRF 策略，`poll_run`/日志仅存错误码、异常类型与状态，不记录远端响应体/解析堆栈；真实日志审查与外网测试未执行。

**实际执行的验证：**

- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 147, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。其中阶段 3 新增/扩展：`PollingIntegrationTest` 6 项、`FeedEntryNormalizerTest` 5 项、`QuartzSchedulingIntegrationTest` 1 项、`RomeFeedParserTest` 5 项、`DatabaseMigrationIntegrationTest` 5 项、`ModuleArchitectureTest` 7 项均通过；集成测试使用嵌入式 PostgreSQL 17.12.0，`QuartzSchedulingIntegrationTest` 使用独立嵌入式实例启用自动轮询验证 quartz schema 持久化。
- 阶段 3 首次全量 verify 发现跨测试类残留 `poll_run` 外键阻断 `CatalogSubscriptionIntegrationTest` 清理（5 项 error），已在该测试清理中增加 `DELETE FROM app.poll_run` 后重跑全量 verify 通过。
- 静态检查：`git diff --check` 无输出；旧项目名扫描仅命中历史说明性文字；前端未修改，未重跑前端检查（沿用阶段 1 证据）。

**未验证或阻塞：**

- 本机无 Docker：Compose/容器/独立 PostgreSQL 17/真实 NAS 部署未验证；阶段 1 运行验证阻塞仍在。
- 真实公网 Feed 条件请求/ETag/Last-Modified、真实 DNS/重定向网络级测试、真实应用进程在抓取中退出后的重启恢复、Quartz misfire 实测、Quartz 多实例集群模式与调度积压限流未执行；`QuartzSchedulingIntegrationTest` 仅验证单实例上下文注册与表持久化。
- 手动刷新当前为同步执行并返回结果摘要，未实现基线描述的“后台排队 + 202”；当前可重试失败没有最大尝试次数自动停用，命中 `retry-max` 后继续间隔重试；4xx/410 自动禁用采用本项目候选策略，原版语义仍 TBD。
- 分组 CRUD、目录类别/种子/来源标识、条目查询 API、正文提取与收藏等仍留后续阶段；远程 CI、Linux/macOS x86_64 与 Windows 实际运行未覆盖；V-01 至 V-10 保持 TBD。

**TBD/ADR 变化：** 无新增 ADR；新增阶段 3 轮询/调度/去重/刷新候选实现记录在 docs/04、docs/05、docs/06、docs/07、docs/10、docs/12；V-01 至 V-10 无变化。

**下一步入口条件：** 等待用户检查并提交阶段 2/3 工作区改动后，按阶段 4（正文提取、搜索、过滤与收藏）继续；进入前应保持 `clean verify` 通过，并基于已入库 `feed_entry` 设计正文抓取/净化与条目查询 API。阶段 1 的 Docker/Compose/真实浏览器与 HTTPS 代理验证仍待有 Docker 环境时补做。

### 2026-12-18 — 阶段 2 后端：Feed 目录、手动 URL 安全发现与订阅管理

**完成内容：**

- **目录与发现**：新增 `catalog` 模块（`domain` 的 `FeedSource`/`FeedSourceStatus`/`PollStatus`/`FeedFormat`；`application` 的 `CatalogService`、`FeedDiscoveryService`、`FeedSourceStore`、`FeedSourceInfo`、`FeedUrlPolicy`、`PublicAddressPolicy`、`FeedFetcher`/`FeedParser`/`AlternateFeedDiscoverer` 端口；`adapter.persistence` 的 `FeedSourceEntity`/`FeedSourceRepository`/`JpaFeedSourceStore`；`adapter.fetch`、`adapter.feed`、`adapter.web`）。新增 `GET /api/v1/catalog/feeds`：`ACTIVE` 源目录、`query`（标题/站点 URL/Feed URL 的大小写不敏感子串匹配并转义 `%`/`_`/`\`）、`limit` + opaque cursor（`updated_at DESC, id DESC`）、按当前会话计算 `subscribed`/`subscriptionId`。新增 `POST /api/v1/catalog/discover`：URL 语法/SSRF 校验 → 受限抓取 → Rome 解析 RSS 2.x、RDF/RSS 1.0、Atom → 必要时 Jsoup 有限探测 `<link rel="alternate">`；成功 upsert 共享 `FeedSource` 并返回 `created`，不自动创建订阅；失败按 `INVALID_FEED_URL`、`FEED_URL_BLOCKED`、`FEED_TOO_LARGE`、`FEED_PARSE_FAILED`、`FEED_NOT_FOUND`、`FEED_DNS_FAILED`、`FEED_TLS_FAILED`、`FEED_FETCH_FAILED`、`FEED_HTTP_ERROR`、`FEED_REDIRECT_INVALID`、`FEED_REDIRECT_LIMIT`、`FEED_TIMEOUT` 分类，响应不包含远端正文或解析堆栈。
- **SSRF/抓取防护**：`FeedUrlPolicy` 仅允许绝对 HTTP(S)、拒绝凭据/控制字符/非法端口/超长 URL 与 localhost/内部保留主机名并做规范化；`PublicAddressPolicy` 默认拒绝 loopback、私网、CGNAT、链路本地/metadata、组播、保留/文档/基准测试网段及 IPv6 ULA/link-local/multicast/Teredo/6to4/NAT64/IPv4-mapped 地址；`ValidatingDnsResolver` 在 Apache HttpClient 5 建立连接时再次校验 DNS 解析结果；`SafeFeedFetcher` 禁用自动重定向/重试/Cookie，手动跟随重定向并逐跳重新校验目标、禁止 HTTPS→HTTP 降级，限制重定向次数、连接/读取超时、声明及流式响应体大小，保持 TLS 校验开启，错误分类不泄漏远端内容。
- **订阅管理**：新增 `subscription` 模块（`Subscription`/`SubscriptionDraft`/`SubscriptionView`/`SubscriptionStatusView`/`SubscriptionStore`、`SubscriptionService`、`SubscriptionBulkService`、`SubscriptionEntity`/`SubscriptionRepository`/`JpaSubscriptionStore`、`SubscriptionController`）。支持 `GET /api/v1/subscriptions`（当前用户含禁用订阅，批量读取 catalog `FeedSourceInfo` 避免 N+1）、`POST /api/v1/subscriptions`（仅 `ACTIVE` 源，幂等返回已有订阅，201 新建/200 已存在）、`PATCH /api/v1/subscriptions/{id}`（`enabled`/`displayName`，空更新 400 `NO_CHANGES`）、`DELETE /api/v1/subscriptions/{id}`（204 幂等，仅删个人订阅并保留共享源）、`POST /api/v1/subscriptions/bulk`（上限 `CATALOG_BULK_MAX` 默认 50，逐项独立事务、部分成功、按输入顺序返回逐项结果）、`GET /api/v1/subscriptions/{id}/status`（源轮询信息与 SQL 统计 `feed_entry` 条目数）。订阅与目录查询均按 `AuthenticatedSession.userId()` 隔离，他人资源返回 404 或逐项 `SUBSCRIPTION_NOT_FOUND`；写端点统一需要会话与 `X-CSRF-Token`。
- **配置与边界**：新增 `FeedFetchProperties`（`feed-fetch.*`）与 `CatalogProperties`（`catalog.*`）并接入 `AppConfiguration`、`application.yml`、`.env.example`；新增 Rome `2.1.0`、Jsoup `1.21.1` 依赖（Apache HttpClient 5 由 Spring Boot BOM 管理）。跨模块只暴露 `identity.application.AuthenticatedSession`、`catalog.application.FeedSourceInfo`/`FeedSourceStore` 等 application 接口，不跨模块访问 `domain`/`adapter`；`ModuleArchitectureTest` 全部通过。未新增数据库迁移；`feed_source` 与 `subscription` 映射到既有表。
- **文档差异处理**：`docs/06` 要求目录记录显式标识 curated/community/user-added 来源；当前 `feed_source` 表无来源出处/类别列，阶段 2 仅返回已发现 `ACTIVE` 来源且不开放公开个人添加目录，未伪造推荐或社区来源。该差异已在 docs/02、docs/05、docs/06、docs/17 明确记录为 TBD，待产品确认后通过版本迁移与 API 扩展实现，不静默忽略。
- **测试**：新增 `FeedUrlPolicyTest`（7）、`SafeFeedFetcherTest`（6）、`ValidatingDnsResolverTest`（1）、`RomeFeedParserTest`（4）、`JsoupAlternateFeedDiscovererTest`（2）、`FeedDiscoveryServiceTest`（5）、`CatalogCursorTest`（2）、`CatalogSubscriptionIntegrationTest`（5）。集成测试使用嵌入式 PostgreSQL 17.12.0 + MockMvc + `@Primary` 假 `FeedFetcher`/`HostResolver`，不访问外网；覆盖未认证 401、CSRF 403、发现 upsert 不订阅与重复 `created=false`、非法/SSRF URL 400、解析失败/无候选 422、目录搜索/转义/游标分页、订阅 CRUD/幂等/状态条目数、批量部分成功与上限、跨用户越权隔离、取消订阅保留共享源。
- **文档同步**：更新 `docs/02`、`docs/03`、`docs/05`、`docs/06`、`docs/07`、`docs/12`、`docs/14`、`docs/16`、`docs/17`、`README.md`、`DEVELOPMENT.md`、`.env.example`；前端按用户要求未修改。

**验收 ID 映射：**

- AC-02：后端目录浏览/搜索/游标分页、URL 发现 upsert、订阅创建/启停/重命名/取消、批量部分成功、状态条目数与数据库关系检查通过（`CatalogSubscriptionIntegrationTest` + 单元测试）；前端 E2E/手工验证未执行，目录初始数据与真实公网 Feed 未验证。
- SEC-01：目录与订阅均按会话用户隔离；两用户对目录 `subscribed` 标记、订阅列表、`PATCH`/`DELETE`/status/bulk 的越权集成测试通过（统一 404 或逐项错误）；entry/favorite/batch/artifact 仍待后续阶段。
- SEC-02：自动化覆盖 IPv4/IPv6、本地/私网/CGNAT/metadata/文档/组播/IPv4-mapped、HTTPS→HTTP 降级、私网重定向、重定向次数、连接时 DNS 二次校验、超时与响应体上限；真实公网/DNS rebinding 服务器与容器出站策略未验证。
- SEC-04/SEC-05：发现错误不返回远端响应体与解析堆栈；目录/订阅写端点受默认认证与 CSRF 保护；真实日志审查、反向代理与浏览器验证未执行。

**实际执行的验证：**

- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 133, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。其中阶段 2 相关：`FeedUrlPolicyTest` 7 项、`SafeFeedFetcherTest` 6 项、`ValidatingDnsResolverTest` 1 项、`RomeFeedParserTest` 4 项、`JsoupAlternateFeedDiscovererTest` 2 项、`FeedDiscoveryServiceTest` 5 项、`CatalogCursorTest` 2 项、`CatalogSubscriptionIntegrationTest` 5 项、`ModuleArchitectureTest` 7 项均通过；集成测试使用嵌入式 PostgreSQL 17.12.0。
- 修正 `SafeFeedFetcher` 双构造器导致 Spring 无法实例化的问题（生产构造器标注 `@Autowired`）后，先运行 `-Dtest=CatalogSubscriptionIntegrationTest,TwoUserIsolationIntegrationTest` → `Tests run: 9, Failures: 0, Errors: 0, Skipped: 0`，随后重跑上述全量 `clean verify` 通过。
- 静态检查：`git diff --check` 无输出；旧项目名扫描仅命中历史说明性文字；前端未修改，未重跑前端检查（沿用阶段 1 的前端证据）。
- 说明：未执行真实公网 Feed 抓取、真实 HTTP 重定向/DNS rebinding 服务器、独立 PostgreSQL 17 或 Docker/Compose 运行验证。

**未验证或阻塞：**

- 本机无 Docker：Compose/容器构建启动、容器网络、独立 PostgreSQL 17 与真实 NAS 部署未执行；阶段 1 的 Compose 运行验证仍阻塞。
- 真实公网 Feed、真实 HTTPS/TLS 远端、真实 DNS rebinding/跨域重定向网络级测试未执行；`SafeFeedFetcherTest` 通过测试构造器注入假响应执行器，未验证真实 HTTP 客户端连接池/重定向端到端。
- `POST /api/v1/subscriptions/{id}/refresh`、自动轮询、ETag/Last-Modified 条件请求、条目持久化、失败退避与自动禁用留待阶段 3；分组 CRUD、类别筛选、目录种子数据、来源审核排序与 curated/community/user-added 来源标识仍为 TBD。
- 前端目录/发现/订阅页面与 E2E 未实现（用户要求本阶段只做后端）；远程 CI 未执行，Linux/macOS x86_64 与 Windows 未覆盖；原版行为 V-01 至 V-10 保持 TBD。

**TBD/ADR 变化：** 无新增 ADR；阶段 2 的发现 upsert 不订阅、目录 cursor 分页、订阅幂等/批量语义、SSRF 防护策略及 `feed-fetch.*`/`catalog.*` 默认值作为本项目候选实现记录在 docs/02、docs/06、docs/07、docs/12；V-01 至 V-10 无变化。

**下一步入口条件：** 等待用户检查并提交阶段 2 工作区改动后，按阶段 3（轮询与条目入库）继续；进入阶段 3 前应保持阶段 2 契约与测试通过，并明确 `refresh` 端点与轮询租约/退避规则。阶段 1 的 Docker/Compose/真实浏览器与 HTTPS 代理验证仍待有 Docker 环境时补做。

### 2026-12-18 — 阶段 1 收尾（1.6–1.12）：CSRF、受保护 SPA、两用户隔离、管理员语义与 Compose 基线

**完成内容：**

- **1.6 CSRF 防护与安全头**：新增 `identity.adapter.web.CsrfTokens`（由原始会话令牌对固定标签做 HMAC-SHA256，派生稳定的 `csrfToken`，常量时间比较）、`CsrfInterceptor`（对 `/api/v1/**` 的 POST/PUT/PATCH/DELETE，且在请求携带 `okr_session` Cookie 时校验 `X-CSRF-Token`，失败返回 403 `CSRF_FAILED`、`retryable=false`，错误包络带匹配 `X-Request-Id`）；`magic-link` 与 `verify` 显式豁免 CSRF。`/auth/verify` 与 `/auth/me` 的响应新增 `session.expiresAt`（verify）与 `csrfToken` 字段；`/auth/me` 仍不返回原始会话令牌或任何 secret。`LoginTokenVerificationService.VerifiedSession` 增加 `expiresAt` 并避免 `toString` 泄露原始令牌。新增 `common.web.SecurityHeadersFilter`，为所有后端响应附加 `Referrer-Policy: no-referrer`、`X-Content-Type-Options: nosniff`、`X-Frame-Options: DENY`，为 `/api/**` 附加 `Cache-Control: no-store`。未新增数据库迁移或 `okr_csrf` Cookie。
- **1.8 全局认证拦截与公开端点白名单**：新增 `AuthInterceptor`（默认保护 `/api/v1/**`，认证失败统一 401 `UNAUTHENTICATED` / `Authentication is required.`）、`CurrentSessionArgumentResolver`（把 `AuthenticatedSession` 注入控制器参数）与 `IdentityWebConfiguration`（按 auth 先于 csrf 的顺序注册拦截器；仅公开 `POST /api/v1/auth/magic-link`、`POST /api/v1/auth/verify`、`POST /api/v1/auth/logout`）。`AuthController./auth/me` 改为使用拦截器注入的当前会话；`/auth/logout` 无 Cookie 时保持幂等 204 并清除 Cookie，携带 Cookie 时必须通过 CSRF 校验。
- **1.9 两用户隔离与 CSRF 测试**：新增 `CsrfTokensTest`（派生确定性、会话绑定、空值拒绝）与 `TwoUserIsolationIntegrationTest`（默认受保护端点 401；A/B 各自 `/auth/me` 返回本人身份；写请求缺 CSRF/错误 CSRF/使用另一用户 CSRF 均 403 且不执行；有效 CSRF 命中受保护测试端点；logout 缺 CSRF 被拒绝且只撤销当前用户会话、不影响另一用户；公开 magic-link 端点无需会话/CSRF）。更新 `SessionAuthIntegrationTest`（logout CSRF 与安全头断言）、`MagicLinkVerifyIntegrationTest`（verify 返回 `csrfToken`）、`LoginTokenVerificationServiceTest`（`expiresAt`/`toString`）、`GlobalApiExceptionHandlerTest`（安全响应头）。
- **1.7 前端登录/验证页面与受保护 SPA**：新增 `src/api/client.ts`（统一错误包络、`Retry-After`、CSRF 头、401 `UNAUTHENTICATED` 广播会话过期、网络错误分类）与 `src/api/auth.ts`；新增 `AuthProvider`/`context`/`useAuth`/`RequireAuth`，启动时读取 `/auth/me`，未登录或 401 时跳转 `/login`；新增 `LoginPage`（邮箱校验，展示 202 成功/400/429 含 `Retry-After` 提示，不开放匿名注册说明）、`VerifyPage`（读取 token 后立即 `history.replaceState` 清除 URL 参数，`StrictMode` 下只提交一次校验，失败展示重新获取登录链接入口）；`AppLayout` 顶栏显示当前用户邮箱并提供带 CSRF 的登出；`SystemStatusPage` 展示当前会话与 readiness；更新 `App.tsx`、`main.tsx`、`index.css`、`NotFoundPage.tsx`；`index.html` 增加 `meta referrer=no-referrer`，Vite 开发服务器附加基础安全头。
- **前端测试基础设施**：接入 Vitest 5.1.2 + jsdom + Testing Library（`package.json` 增加 `test` 脚本与开发依赖、`vitest.config.ts`、`src/test/setup.ts`）；新增 `client.test.ts`（5 项）与 `App.test.tsx`（4 项：未登录重定向、429 等待提示、202 成功提示、验证页单次提交与地址栏清除）；CI 工作流增加 `npm run test`。
- **1.10 管理员语义文档**：明确 `APP_ALLOWED_LOGIN_EMAILS` 为部署管理员维护的允许列表，首版无管理员账户/角色/管理 UI、无匿名注册、无默认密码或初始化令牌；允许邮箱首次请求自动创建 `ACTIVE` 用户；移除邮箱只阻止新登录，立即撤销已存在会话需由数据库管理员将 `app.app_user.status` 置为 `DISABLED` 并审计；同步 docs/02、docs/11、docs/12、docs/17、`.env.example`、`DEVELOPMENT.md`。
- **1.11 Compose 基线**：新增根 `compose.yaml`（`web` + `app` + `db` 三服务；`db`/`app` 不映射主机端口；`web` 仅绑定 `127.0.0.1:8080`；`postgres_data`/`app_data` 持久卷；`secrets/db_password` 与 `secrets/smtp_password` 文件挂载；健康检查）；新增 `open-kindle-rss-backend/Dockerfile`（JDK 25 构建 + JRE 25 运行、非 root UID 10001、curl 健康检查）、`open-kindle-rss-frontend/Dockerfile`（Node 22 构建 + nginx-unprivileged 运行）、`open-kindle-rss-frontend/nginx.conf`（SPA 回退、仅代理 `/api/` 与两个健康端点、CSP/Referrer-Policy/X-Content-Type-Options/X-Frame-Options/Permissions-Policy 等安全头）与前后端 `.dockerignore`。
- **1.12 文档与配置同步**：更新 `docs/02`、`docs/03`、`docs/06`、`docs/11`、`docs/12`、`docs/14`、`docs/16`、`docs/17`、`README.md`、`DEVELOPMENT.md`、`.env.example`，记录 CSRF/认证实现、管理员语义、Compose 拓扑及其未验证阻塞；所有新增 Java/TS/配置/容器注释使用中文。根 `.gitignore` 增加对前端 `package.json`、`package-lock.json`、`tsconfig*.json`、`.oxlintrc.json`、`.prettierrc.json` 的显式反忽略规则，避免本机用户级 `*.json` 忽略导致前端基线与 lockfile 漏提交；`AGENTS.md` 仍命中用户级全局忽略规则（既有状态，未改动）。

**验收 ID 映射：**

- AC-01：magic link 请求/校验/一次性消费/过期/重放/禁用用户集成测试、GreenMail 本地 sink、前端登录/验证组件测试通过；真实浏览器手工闭环与真实 SMTP 未执行。
- SEC-01：身份会话隔离与跨用户 CSRF 隔离自动化通过；业务资源（subscription/entry/favorite/batch/artifact）越权隔离随阶段 2–6 实现并补测试。
- SEC-04：secret `_FILE` 白名单与不回显、token 仅存哈希、API 不返回原始会话令牌/secret、统一 202 防枚举、限流及错误包络测试通过；未进行独立日志审查与真实 SMTP 验证。
- SEC-05：防枚举、IP/邮箱/全局限流、Cookie 属性、默认认证拦截、CSRF 同步器令牌与安全响应头自动化覆盖通过；真实 HTTPS/浏览器行为、反向代理后单 IP 限流行为未验证。
- AC-12 / SEC-06：Compose 静态配置检查显示 db/app 无主机端口、web 仅 loopback、持久卷与 secrets 文件完整；尚未执行 Docker/Compose 运行验证。
- OPS-04：liveness/readiness 与 Actuator 限制已有测试；nginx 不代理其他 Actuator 端点，容器健康检查运行未验证。

**实际执行的验证：**

- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 101, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。其中与本次相关：`CsrfTokensTest` 3 项、`TwoUserIsolationIntegrationTest` 4 项、`SessionAuthIntegrationTest` 6 项、`MagicLinkVerifyIntegrationTest` 3 项、`LoginTokenVerificationServiceTest` 5 项、`GlobalApiExceptionHandlerTest` 10 项、`ModuleArchitectureTest` 7 项均通过；集成测试使用嵌入式 PostgreSQL 17.12.0。
- `cd open-kindle-rss-frontend && npm run format:check` → 所有文件符合 Prettier；`npm run lint` → 无报错/警告；`npm test` → `Test Files 2 passed (2)`、`Tests 9 passed (9)`；`npm run build` → `tsc -b && vite build` 成功（Vite 8.4.4，3113 modules transformed，产物输出至 `dist/`）。
- 静态检查：使用 Python `yaml.safe_load` 解析 `compose.yaml` 成功，services 为 `app/db/web`，`db` 与 `app` 无 `ports`，`web` 端口为 `127.0.0.1:8080:8080`，volumes 为 `app_data/postgres_data`，secrets 为 `db_password/smtp_password`；`git diff --check` 无输出；旧项目名扫描未发现历史名称残留（仅 docs/17 历史记录中的说明性文字命中扫描词）。
- 说明：上述静态 YAML 解析不能替代 `docker compose config`、镜像构建、容器启动或健康检查验证。

**未验证或阻塞：**

- 本机无 Docker：`docker compose config`、`docker compose build`、`docker compose up`、容器健康检查、容器网络隔离、独立 PostgreSQL 17、真实 SMTP/TLS 与 NAS 部署均未执行；阶段 1 退出条件中的“本地 Compose 可启动”仍为阻塞，AC-12/SEC-06/OPS-04 的运行层证据缺失。
- 未在真实浏览器手工验证登录/验证/登出/CSRF/限流交互，未验证 HTTPS 反向代理后的 Cookie `Secure`/SameSite、CSRF 头与单 IP 限流；经 `web` nginx 代理时后端看到的是代理容器 IP，所有客户端共享单 IP 桶，当前未实现可信转发头解析。
- 登录限流计数仍为进程内 Guava Cache，重启清空且不跨实例共享；Compose 镜像使用主/次版本 tag，尚未固定 patch 版本或 digest；Compose 的 secrets 文件需部署方手工创建。
- 未执行远程 GitHub Actions CI（工作流已更新为前端 lint/test/build 与后端 verify）、Linux/macOS x86_64 profile、Windows 覆盖；原版行为 V-01 至 V-10 保持 TBD。

**TBD/ADR 变化：** 无新增 ADR；CSRF 同步器令牌与认证白名单、管理员/允许列表语义、Compose 三服务拓扑作为本项目候选实现记录在 docs/06、docs/11、docs/12；V-01 至 V-10 无变化。

**下一步入口条件：** 阶段 1 自动化与文档已完成，但本机无 Docker 导致 Compose 启动、容器健康检查、真实浏览器与 HTTPS 代理验证阻塞。请在有 Docker 的环境按 docs/11 准备 `secrets/db_password`、`secrets/smtp_password` 与变量后执行 `docker compose config`/`build`/`up`，完成浏览器登录/验证/登出/CSRF 与 SMTP sink 手工检查，并固定镜像版本/digest；上述验证通过或用户明确接受阻塞后，方可宣告阶段 1 完成并进入阶段 2（Feed 目录、发现与订阅）。

### 2026-12-18 — 阶段 1.5 magic link 登录请求限流

**完成内容：**

- 新增 `RateLimitProperties`（`rate-limit.login.*`）并接入 `application.yml` 与 `.env.example`：默认每 15 分钟单 IP 10 次、单邮箱 3 次、全局 100 次；窗口必须为 1s–24h。默认值为本项目候选配置。
- 新增 `identity.application.LoginRateLimiter`：进程内固定窗口计数器，使用 Guava Cache 限制最多 10,000 个键；键只保存来源 IP/邮箱的 SHA-256 哈希，不保留原始值。每次请求同时记录全局、IP、邮箱三个计数，任一超限即拒绝。
- `MagicLinkService` 在允许列表判断前执行限流；超限抛出 429 `RATE_LIMITED`（`retryable=true`、`Retry-After` 秒数），不创建用户/token、不发送邮件；未允许/无效邮箱同样消耗 IP 与全局计数，避免通过 429 推断允许列表。
- `ApiException` 新增可选 `retryAfterSeconds`，`GlobalApiExceptionHandler` 在 429 等声明错误上输出 `Retry-After` 响应头；错误包络与 `X-Request-Id` 保持不变。
- 同步更新 `docs/02`、`docs/05`、`docs/06`、`docs/12`、`docs/14`、`docs/17`、`DEVELOPMENT.md`、`README.md`；未新增数据库迁移。

**实际执行的验证：**

- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B test -Dtest=LoginRateLimiterTest,MagicLinkServiceTest,GlobalApiExceptionHandlerTest,LoginRateLimitIntegrationTest,MagicLinkRequestIntegrationTest` → `Tests run: 30, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。
- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 92, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。
- 集成测试使用嵌入式 PostgreSQL 17.12.0 验证：同一邮箱第 3 次请求返回 429、带 `Retry-After` 与匹配请求 ID，数据库只有 2 个 token；同一 IP 第 5 个不同邮箱请求返回 429，其他 IP 仍可请求；4 个未允许邮箱耗尽 IP 限额后，允许邮箱同样得到 429，响应不泄露允许列表。
- 单元测试覆盖邮箱/IP/全局限制、窗口重置、`Retry-After` 向上取整、空来源/空邮箱键以及非正数阈值、小于 1s 或超过 24h 窗口的配置拒绝。

**未验证或阻塞：**

- CSRF 校验和前端登录页面尚未实现；SEC-05 的限流部分已完成，但 Cookie/CSRF 策略仍未完全满足。
- 限流计数只存在于当前进程，应用重启后清空，多实例部署不共享；当前仅适用于单实例个人部署，未验证多实例或反向代理后的真实客户端 IP 行为。
- 未执行 Docker/Compose、独立 PostgreSQL、真实 SMTP/TLS 或远程 CI；原版行为 V-01 至 V-10 仍保持 TBD。

**TBD/ADR 变化：** 无新增 ADR；默认阈值 10/3/100 与 15 分钟窗口作为本项目候选实现记录在 docs/12，实际部署后可能需要按使用情况调整。

**下一步入口条件：** 用户检查并提交后，按阶段 1 继续下一小任务（建议：CSRF 防护或前端登录/验证页面）。

### 2026-12-17 — 阶段 1.4 会话校验、`/auth/me` 与登出

**完成内容：**

- 新增 `GET /api/v1/auth/me`：从 `okr_session` Cookie 读取会话令牌，按 SHA-256 哈希查找会话并校验未撤销、未过期且所属用户未禁用；有效时返回 200 `{ "user": { "id", "email" }, "session": { "expiresAt": "ISO-8601 UTC" } }` 并更新 `last_seen_at`；缺失 Cookie、未知/已撤销/过期令牌或禁用用户统一返回 401 错误包络 `UNAUTHENTICATED`（`Authentication is required.`），不设置 Cookie、不更新最近活跃时间。
- 新增 `POST /api/v1/auth/logout`：撤销当前 Cookie 对应的有效会话（条件更新 `revoked_at`），以 `Max-Age=0` 清除 `okr_session` 并返回 204；重复调用、无 Cookie 或无效 Cookie 同样返回 204 并清除 Cookie（幂等），不影响同一用户的其他会话。
- 新增 `identity.application.SessionAuthenticationService`、`SessionSnapshot`、`AuthenticatedSession`，扩展 `SessionStore` 与 `UserSessionRepository`（`touch`/`revoke` 条件更新）、`JpaSessionStore`；新增 `identity.adapter.web.SessionCookies` 统一生成、读取和清除会话 Cookie，沿用 HttpOnly、SameSite=Lax、Path=/ 与按 `APP_PUBLIC_BASE_URL` 协议决定 Secure 的规则。
- 同步更新 `docs/02`、`docs/06`、`docs/12`、`docs/14`、`docs/17`、`DEVELOPMENT.md`；未新增配置项或数据库迁移。

**实际执行的验证：**

- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B test -Dtest=SessionAuthenticationServiceTest,SessionCookiesTest,SessionAuthIntegrationTest` → `Tests run: 13, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。
- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 80, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。
- 集成测试使用嵌入式 PostgreSQL 17.12.0 验证：有效会话调用 `/auth/me` 返回用户与会话过期时间并更新 `last_seen_at`；缺失、未知、已撤销、已过期 Cookie 与禁用用户均返回统一 401 错误包络与匹配的 `X-Request-Id`，且不更新 `last_seen_at`；登出只撤销当前会话并清除 Cookie，其他会话仍可访问 `/auth/me`；重复登出与无 Cookie 登出均幂等返回 204；`/auth/verify` 颁发的 Cookie 可直接访问 `/auth/me`。
- 单元测试覆盖会话校验/撤销边界（含 INVITED 用户、过期边界、空令牌）、Cookie 在 HTTPS/HTTP 公开地址下的 `Secure` 属性及 Cookie 读取边界。

**未验证或阻塞：**

- CSRF 校验、登录请求限流、全局认证过滤器/受保护业务路由声明和前端登录页面尚未实现；SEC-05 未完全满足。登出当前仅依赖 POST 与 SameSite=Lax Cookie，不能视为完整 CSRF 防护。
- 未在真实浏览器或反向代理后验证 Cookie 行为；未执行 Docker/Compose、独立 PostgreSQL、真实 SMTP/TLS 或远程 CI；原版行为 V-01 至 V-10 仍保持 TBD。

**TBD/ADR 变化：** 无新增 ADR；`UNAUTHENTICATED` 错误码、`/auth/me` 响应结构和幂等 204 登出作为本项目候选实现记录在 docs/06 与 docs/12。

**下一步入口条件：** 用户检查并提交后，按阶段 1 继续下一小任务（建议：登录请求限流或 CSRF 防护，随后实现前端登录/验证页面）。

### 2026-12-17 — 阶段 1.3 magic link 校验、一次性消费与会话 Cookie

**完成内容：**

- 新增 `POST /api/v1/auth/verify`：请求体 `{ "token": "..." }`；成功返回 200 `{ "user": { "id", "email" } }` 并设置 `okr_session` Cookie；无效/过期/已消费 token 或禁用用户统一返回 401 `INVALID_OR_EXPIRED_TOKEN`；空白/超长 token 返回 400 验证错误包络。
- `LoginTokenVerificationService` 在同一事务中校验 token 哈希、过期与用户状态，调用 `LoginTokenRepository.consume` 的条件更新原子消费 `consumed_at`，然后创建会话；会话令牌为 32 字节安全随机数，数据库只保存 SHA-256 哈希。
- Cookie 属性：`HttpOnly`、`SameSite=Lax`、`Path=/`；`APP_PUBLIC_BASE_URL` 为 `https://` 时自动添加 `Secure`；默认会话 TTL 30 天（`APP_SESSION_TTL`），本项目候选值。
- 新增配置 `APP_SESSION_TTL` 及 `AppProperties.sessionTtl`/`usesHttpsPublicBaseUrl()`；同步 `application.yml`、`.env.example`、`docs/02`、`docs/06`、`docs/12`、`docs/14`、`docs/17`。

**实际执行的验证：**

- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B test -Dtest=LoginTokenVerificationServiceTest,MagicLinkServiceTest,MagicLinkVerifyIntegrationTest,MagicLinkRequestIntegrationTest` → `Tests run: 18, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。
- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 67, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。
- 集成测试使用嵌入式 PostgreSQL 17.12.0 验证：有效 token 消费一次并生成会话哈希；Cookie 含 HttpOnly/Secure/SameSite=Lax/Path=/ 且 Max-Age=30 天；重放、过期、未知 token 与禁用用户均无会话，禁用用户 token 不被消费；空白 token 返回 `VALIDATION_ERROR`。

**未验证或阻塞：**

- `/auth/me`、`/auth/logout`、会话撤销、会话查找中间件、CSRF 校验与登录请求限流尚未实现；SEC-05 未完全满足。
- 未验证 HTTP 公开地址下 Cookie 不带 Secure 的集成场景（仅在代码中按 `APP_PUBLIC_BASE_URL` 协议推导），未验证真实浏览器跨域/代理 Cookie 行为。
- 未执行 Docker/Compose、独立 PostgreSQL、真实 SMTP/TLS 或远程 CI；原版行为 V-01 至 V-10 仍保持 TBD。

**TBD/ADR 变化：** 无新增 ADR；会话 30 天默认 TTL、Cookie 名称与属性作为本项目候选实现记录在 docs/12，设备记住时长仍属原版 TBD。

**下一步入口条件：** 用户检查并提交后，继续 `/auth/me`、`/auth/logout`/会话校验，或先补登录请求限流与 CSRF。

### 2026-12-17 — 代码与配置注释统一为中文

**完成内容：**

- 将后端 Java 源码与测试中既有英文注释改为中文：`EmailAddress`、`SecretFileEnvironmentPostProcessor`、`ApiException`、`RequestIdFilter`、`ApiError`、`GlobalApiExceptionHandler`、`PostgresIntegrationTest`；新增实体、`EmailAddress` 与 SQL 注释本已为中文。
- 将前端与配置注释改为中文：`SystemStatusPage.tsx`（保留 `oxlint-disable-next-line` 指令原文）、`vite.config.ts`、`tsconfig.app.json`、`tsconfig.node.json`、`.env.example`、根目录与前端 `.gitignore`。
- 保持 `V1__baseline.sql` 未修改以保护既有 Flyway checksum（其英文头注释保留）；中文数据库备注由 `V2__baseline_comments.sql` 提供；第三方 Maven Wrapper 脚本未改动。
- 同步更新 `docs/17-implementation-status.md`。

**实际执行的验证：**

- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 59, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。
- `cd open-kindle-rss-frontend && npm run lint && npm run build` → lint 无报错，`tsc -b && vite build` 构建成功。

**未验证或阻塞：**

- 本次仅修改注释文本，未新增或修改业务行为；未在独立 PostgreSQL、Docker/Compose 或真实设备验证；原版行为 V-01 至 V-10 仍保持 TBD。

**TBD/ADR 变化：** 无。

**下一步入口条件：** 用户检查并提交后，继续阶段 1 的 magic link 校验/一次性消费与会话 Cookie，或先补登录请求限流。

### 2026-12-17 — 基线 SQL 表/列备注与 identity JPA 实体备注

**完成内容：**

- 保持已提交的 `V1__baseline.sql` 不变（避免改变既有 Flyway checksum），新增 `V2__baseline_comments.sql`：为 `app` schema、15 张业务表及其全部列添加中文 PostgreSQL `COMMENT ON SCHEMA/TABLE/COLUMN`，内容说明字段用途、状态枚举、哈希脱敏边界与时间语义。
- 为 identity 现有 JPA 实体 `AppUser`、`LoginToken`、`UserSession` 添加类级与字段级中文 JavaDoc 备注，与数据库注释保持一致；类字段映射和校验规则未改变。
- `DatabaseMigrationIntegrationTest` 更新为断言 V1、V2 均已成功应用，并检查 `app` schema 除 `flyway_schema_history` 外的所有表与列均存在非空数据库注释。
- 同步更新 `docs/05-database.md`、`docs/14-testing.md`、`docs/17-implementation-status.md`。

**实际执行的验证：**

- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B test -Dtest=DatabaseMigrationIntegrationTest` → `Tests run: 4, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。
- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 59, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。

**未验证或阻塞：**

- 本次只补充备注，未新增业务行为；其余 12 张表的 JPA 实体尚未实现，后续实现时须同步类/字段备注；数据库注释仅在嵌入式 PostgreSQL 17.12.0 集成测试中验证，未在独立 PostgreSQL 或 Docker/Compose 实例检查。
- 未修改前端，未重跑前端检查；原版行为 V-01 至 V-10 仍保持 TBD。

**TBD/ADR 变化：** 无新增 ADR；数据库迁移约定补充为通过新版本迁移添加 `COMMENT`，不改写已应用的 V1。

**下一步入口条件：** 用户检查并提交本次改动后，继续阶段 1 的 magic link 校验/一次性消费与会话 Cookie，或先补登录请求限流。

### 2026-12-17 — 阶段 1.2 允许邮箱的 magic link 请求与 SMTP 测试 sink

**完成内容：**

- 新增 `POST /api/v1/auth/magic-link`（`identity.adapter.web.AuthController` → `identity.application.MagicLinkService`）：请求体 `{ "email": "..." }`；允许列表外、格式无效或禁用用户均返回相同的 202 统一确认文案且不创建用户/不发送邮件；空白或超长字段由验证层返回 400 错误包络。未开放匿名注册。
- 邮箱规范化 `identity.domain.EmailAddress` 仅 trim 与域名小写，保留本地部分的点与 `+` 标签；拒绝无效格式、超长地址和未转义空白。当前为候选实现，不宣称与原版一致（V-01 仍 TBD）。
- 允许列表邮箱首次请求时创建 `ACTIVE` 用户；后续请求复用用户。配置中的允许邮箱同样规范化；不允许列表为空时默认无人可登录。禁用用户不生成 token、不发送邮件。
- 生成 32 字节安全随机 token（Base64URL 无填充），数据库只保存 SHA-256 哈希；默认 TTL 15 分钟（`APP_LOGIN_TOKEN_TTL`），`request_ip_hash` 保存远程地址 SHA-256；邮件链接固定基于 `APP_PUBLIC_BASE_URL` 拼接 `/auth/verify?token=...`，不使用请求 Host 头。
- token 投递状态按 `PENDING → SENDING → ACCEPTED/FAILED` 更新；SMTP 异常时保持统一 202 响应，日志只记录 token ID 与异常类型，不记录原始 token、邮箱或 secret。
- 新增 `mail` 模块端口/适配器：`mail.application.MailSender`、`SmtpMailSender` 使用 Spring Boot `spring-boot-starter-mail`；新增 SMTP 配置项（`SMTP_HOST/PORT/USERNAME/PASSWORD/FROM_ADDRESS/AUTH/STARTTLS/timeouts`），SMTP 未配置时应用仍可启动，发送失败标记 token 为 `FAILED`。
- `SMTP_PASSWORD` 纳入 `SecretFileEnvironmentPostProcessor` 白名单，支持 `SMTP_PASSWORD_FILE`（与 `SMTP_PASSWORD` 互斥、同样校验空/超限/占位值）；同步 `.env.example`、`docs/02`、`docs/06`、`docs/11`、`docs/12`、`docs/14`、`ADR-0004`、`DEVELOPMENT.md` 和 `docs/17`。

**实际执行的验证：**

- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B test -Dtest=EmailAddressTest,MagicLinkServiceTest,SecretFileEnvironmentPostProcessorTest,MagicLinkRequestIntegrationTest` → `Tests run: 26, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。
- 集成测试使用嵌入式 PostgreSQL 17.12.0 与本地 GreenMail SMTP sink（动态端口）：允许邮箱 `Alice@Example.COM` 收到来自 `no-reply@example.invalid` 的邮件，链接以 `https://reader.example.test/auth/verify?token=` 开头且不使用恶意 Host；数据库仅保存 token 哈希，TTL 约 15 分钟，`delivery_status=ACCEPTED`，`consumed_at` 为空；未允许/畸形邮箱得到相同 202、无邮件/无用户；禁用用户无 token/无邮件；空白邮箱返回 `VALIDATION_ERROR`。
- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 58, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`；包含既有迁移、identity 持久化、错误格式、架构规则及新增测试。

**未验证或阻塞：**

- 本次尚未实现 `/auth/verify`、token 消费/过期/重放校验、会话 Cookie、CSRF、`/auth/me`、`/auth/logout` 或前端登录页面；token 目前只能生成和发送，不能完成登录。
- 登录请求限流（按 IP/邮箱/全局）尚未实现，SEC-05 仍待完成。
- 仅验证 GreenMail 本地测试 sink；未验证真实外部 SMTP、TLS、认证、`SMTP_PASSWORD_FILE` 对外部 SMTP 的端到端启动或 SMTP 超时不确定分类；当前登录邮件发送失败统一标记 `FAILED`，尚未区分超时后的 `UNCERTAIN`。
- 未执行 Docker/Compose、真实容器验证或远程 CI；未修改前端，未重跑前端检查。
- 原版行为 V-01 至 V-10 保持 TBD。

**TBD/ADR 变化：** 无新增 ADR；在 ADR-0004 测试基线补充 GreenMail 2.1.18 本地 SMTP sink。允许列表首次创建用户、邮箱规范化、15 分钟默认 TTL、哈希存储与错误处理均在 docs/02、docs/06、docs/12 标为本项目候选实现，V-01 仍 TBD。

**下一步入口条件：** 用户检查并提交本任务后，按阶段 1 继续下一小任务（建议：magic link 校验/一次性消费与会话 Cookie，或先补登录请求限流）。

### 2026-12-17 — 阶段 1.1 统一 API 错误格式与请求关联 ID

**完成内容：**

- 新增 `common.web` 基础组件：`ApiError`/`ApiErrorResponse` 定义 docs/06 错误包络 `{ "error": { code, message, requestId, retryable } }`；`ApiException` 承载声明式预期失败；`RequestIdFilter` 为每个请求生成 UUID 请求 ID，写入响应头 `X-Request-Id` 和日志 MDC，并在请求结束时清理；`GlobalApiExceptionHandler` 统一映射字段验证、畸形 JSON、未知路径、方法不允许、媒体类型不支持、不可接受、`ApiException` 与未预期异常。
- 未预期异常只返回通用 500 `INTERNAL_ERROR`，不以异常消息、堆栈、SQL 或类名响应；日志仅记录 `requestId` 与异常类型。错误响应不暴露内部细节；`requestId` 响应体与响应头一致。
- 同步更新 `docs/03`（`common.web` 的职责边界）、`docs/06`（已实现状态与错误码说明）、`docs/14`（错误边界测试）和 `DEVELOPMENT.md` 目录说明。

**实际执行的验证：**

- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B test -Dtest=GlobalApiExceptionHandlerTest` → `Tests run: 8, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`；覆盖字段验证 400、409/429 声明错误、畸形 JSON 400 不泄漏解析器细节、未预期异常 500 不泄漏内部消息、未知路径 404、415、405、成功请求的 `X-Request-Id` 与 MDC 匹配及清理。
- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 42, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`；包含既有迁移、identity 持久化、secret、健康端点、架构测试及新增错误处理测试。

**未验证或阻塞：**

- 尚未实现认证端点，因此 401/403/422 以及安全过滤器链产生的错误尚未接入；当前分支未配置认证/CSRF，不能视为已受保护。
- 未编写 OpenAPI/接口实现；本次仅完成跨切面 HTTP 错误边界。未修改数据库、前端或依赖版本；未重跑前端检查，Docker/Compose/真实容器与远程 CI 仍未执行。
- 原版行为 V-01 至 V-10 保持 TBD。

**TBD/ADR 变化：** 未新增 ADR；错误格式落实 docs/06 现有契约，`common.web` 在 `docs/03` 允许的 `common` 边界内。V-01 至 V-10 无变化。

**下一步入口条件：** 用户检查并提交本任务后，按阶段 1 继续下一小任务（登录请求/magic link 与邮件测试 sink 等）；不得跳过单用 token、限流、用户隔离和 secret 不回显验收。

### 2026-12-17 — 模块依赖规则与 ArchUnit 架构测试

**完成内容：**

- 在后端测试依赖加入 ArchUnit `1.5.1`，新增 `ModuleArchitectureTest`，只导入生产类并按 docs/03 固化规则：
  - 生产代码必须位于已定义业务模块的 `domain`/`application`/`adapter` 分层，或 `config`/`common`；根包只允许 Spring Boot 启动类。
  - 业务模块之间不得有循环依赖；跨模块依赖只能访问对方 `application` 包，禁止直接访问 `domain` 或 `adapter`。
  - `domain` 只依赖 JDK、自身 `domain` 与受限 `common`；`application` 不依赖本模块 `adapter`；`config`/`common` 不反向依赖业务模块。
- 按上述分层迁移 identity 持久化代码：`AppUser`、`LoginToken`、`UserSession` 与三个 Spring Data JPA 仓库从 `identity.domain`/`identity.repository` 移至 `com.openkindlerss.identity.adapter.persistence`；`UserStatus`、`LoginTokenDeliveryStatus` 保留在 `com.openkindlerss.identity.domain`。现有表结构、映射、仓库接口和运行时行为不变，相关集成测试导入同步更新。
- 更新 `docs/03-architecture.md`、`docs/14-testing.md` 与 `DEVELOPMENT.md` 的包布局、依赖方向和架构测试说明。

**实际执行的验证：**

- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B test -Dtest=ModuleArchitectureTest` → `Tests run: 7, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。
- 临时加入一个 `catalog.application` 类直接依赖 `identity.adapter.persistence.AppUser` 后运行同一架构测试 → 在 `crossModuleDependenciesTargetApplicationPackagesOnly` 产生 1 个失败并报告违规依赖；临时类移除后规则重新通过，证明跨模块限制实际生效。
- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 34, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`；包含 `ModuleArchitectureTest` 7 项及既有迁移、identity 持久化、secret 和健康端点测试。
- 既有 identity 持久化集成测试在迁移包后通过，确认 JPA 实体与仓库扫描、唯一约束行为未改变。

**未验证或阻塞：**

- 当前只有 identity 一个业务模块有生产类；其余模块的规则在对应模块首次出现代码时才会实际匹配类并开始约束。
- 本次未修改数据库迁移、配置、前端或运行时业务接口；未重跑前端检查，未重新执行 Docker/Compose 验证；远程 CI 仍未执行。
- 原版行为 V-01 至 V-10 保持 TBD。

**TBD/ADR 变化：** 未新增 ADR；落实 ADR-0001/ADR-0004 的包级模块化要求，并细化 docs/03 的当前约定。V-01 至 V-10 无变化。

**下一步入口条件：** 用户检查并提交本任务后，进入阶段 0 剩余事项（Compose/真实容器验证，需要 Docker 或用户认可的环境）或按用户指定进入阶段 1。

### 2026-12-17 — 环境样例与数据库密码 `_FILE` 读取

**完成内容：**

- 新增根目录 `.env.example`：包含数据源 URL/用户名、`SPRING_DATASOURCE_PASSWORD` 与 `SPRING_DATASOURCE_PASSWORD_FILE` 二选一注释、连接池和端口示例；说明 `.env` 不会被应用自动加载，需由 shell/Compose 注入；占位 secret 为 `change-me`。
- `.gitignore` 增加 `.env`、`.env.*`、`!.env.example` 和 `secrets/` 规则，避免本地配置与 secret 文件进入版本控制。
- 新增 `SecretFileEnvironmentPostProcessor` 并通过 `META-INF/spring.factories` 注册为 Spring Boot `EnvironmentPostProcessor`，在数据源绑定前读取白名单中的 `_FILE` secret（当前仅 `SPRING_DATASOURCE_PASSWORD_FILE`）。遵循 `docs/12`：与直接 `SPRING_DATASOURCE_PASSWORD` 互斥；文件需为 UTF-8 普通文件、非空且不超过 64 KiB；仅移除末尾 CR/LF 并保留其他字符；拒绝示例占位值 `change-me`；异常只指出变量名，不输出值，也不修改 `SPRING_DATASOURCE_PASSWORD` 以外的 secret。
- 新增 `SecretFileEnvironmentPostProcessorTest`（10 个测试）：文件加载与换行处理、未配置文件时保持不变、合法直接变量不被覆盖、直接变量/文件占位值拒绝且不泄漏、直接变量与文件冲突、缺失文件、空文件、超限文件、忽略未纳入白名单的 `SMTP_PASSWORD_FILE`。
- 新增 `SecretFileStartupIntegrationTest`：通过真实 `SpringApplication` 启动，使用命令行传入 `SPRING_DATASOURCE_PASSWORD_FILE`，确认 Spring 环境与 `HikariDataSource` 均获得文件中的密码，并在嵌入式 PostgreSQL 17 上完成上下文启动；同时保留单元测试中不依赖 Spring 内置工厂实例化的做法（首次注册断言会触发 Boot 内置处理器加载问题，已改为实际启动验证）。
- 同步更新 `DEVELOPMENT.md`、`docs/12-configuration-security.md`、`docs/11-deployment-nas.md` 和 `docs/14-testing.md` 的配置、secret 与测试说明。

**实际执行的验证：**

- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 27, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`；日志确认嵌入式 PostgreSQL 17.12.0 启动、Spring 应用上下文启动并在 Hikari 中使用 secret 文件密码。
- `git check-ignore -v .env .env.local .env.example secrets/db_password` → `.env`、`.env.local`、`secrets/db_password` 命中忽略规则；`.env.example` 命中否定规则并在 `git status` 中显示为未跟踪文件。
- 全仓库检索旧项目名（大小写不敏感，排除 `.git`、`node_modules`、`target`、`dist`）→ 无匹配。

**未验证或阻塞：**

- 本机无 Docker；Compose、容器启动、真实容器网络和外部独立 PostgreSQL 实例启动仍未验证。
- 启动集成测试使用嵌入式 PostgreSQL 17.12.0；未验证密码认证受保护的独立数据库，嵌入式实例上的连接认证行为不代表生产数据库的认证配置。
- 只实现了数据库密码的 `_FILE` 读取；`SMTP_PASSWORD_FILE` 等其他 secret 尚未实现，会在对应模块阶段加入白名单并补充测试。
- 本次只验证精确的示例占位值 `change-me`（忽略大小写及首尾空白）被拒绝，尚未实现通用密码强度/泄露检测。
- 本次未修改前端，未重跑前端检查；远程 CI 仍未执行；原版行为 V-01 至 V-10 保持 TBD。

**TBD/ADR 变化：** 未新增 ADR；按 `docs/12-configuration-security.md` 落地配置与 secret 约束；V-01 至 V-10 无变化。

**下一步入口条件：** 用户检查并提交本任务后，再进入阶段 0 剩余事项（模块依赖规则/ArchUnit、Compose；Compose 验证需要 Docker 或用户认可的环境）或按用户指定进入阶段 1。

### 2026-12-17 — 后端接入 Lombok

**完成内容：**

- `open-kindle-rss-backend/pom.xml` 新增 `org.projectlombok:lombok`（`optional=true`，版本由 Spring Boot BOM 管理，当前 1.18.46）。
- 为 `maven-compiler-plugin` 增加 `annotationProcessorPaths` 显式注册 Lombok；`spring-boot-maven-plugin` 配置排除 Lombok，防止进入最终可执行 jar。
- `AppUser`、`LoginToken`、`UserSession` 改用类级 `@Getter`/`@Setter`，删除手写 getter/setter；未使用 `@Data`，保持 JPA 实体相等性/字符串语义不变。
- 更新 ADR-0004 记录 Lombok 使用约束。

**实际执行的验证：**

- 首次执行 `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` 失败：JDK 25 下未显式注册注解处理器，测试编译找不到 Lombok 生成的访问器。
- 增加 `annotationProcessorPaths` 后重新执行同一命令 → `Tests run: 16, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。
- `jar tf target/open-kindle-rss-0.1.0-SNAPSHOT.jar | grep -i lombok` → 无匹配，确认 Lombok 未打入可执行 jar。
- `javap -classpath target/classes com.openkindlerss.identity.domain.AppUser` → 已生成 `getId`/`getEmailNormalized` 等 getter/setter。

**未验证或阻塞：**

- 本任务未改动前端与数据库结构，未重跑前端检查；沿用既有证据。
- 未在远程 CI 运行，未验证其他平台；Lombok 仅作为编译期依赖，无运行时新增配置。
- 原版行为 V-01 至 V-10 保持 TBD。

**TBD/ADR 变化：** ADR-0004 增补 Lombok 使用约束；V-01 至 V-10 无变化。

**下一步入口条件：** 用户检查并提交本任务后，再处理下一子任务。

### 2026-12-17 — 阶段 0.2 PostgreSQL 17 + Flyway + Spring Data JPA 数据层基线

**完成内容：**

- 按用户要求将项目构建/运行基线从 Java 21 同步为 Java 25：`pom.xml` 使用 `java.version=25`、`maven.compiler.release=25`，并同步 `.java-version`、CI、README、AGENTS、DEVELOPMENT、概览和 ADR 记录。
- 后端依赖新增 `spring-boot-starter-data-jpa`、`flyway-core`、`flyway-database-postgresql`、`postgresql` 运行时驱动；测试范围加入 Zonky `embedded-postgres` 2.2.3，并通过 OS profile 固定 PostgreSQL 17.12.0 二进制。
- 数据源配置改为环境变量驱动：`SPRING_DATASOURCE_URL`、`SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_PASSWORD`、`DB_POOL_MAX_SIZE`、`DB_POOL_MIN_IDLE`；Hikari 连接池设置连接/校验超时。仓库未写入真实密码。
- Flyway 从 `classpath:db/migration` 对 `app` schema 执行纯 SQL 迁移，校验迁移命名并自动创建 schema；Hibernate 配置 `open-in-view=false`、`ddl-auto=validate`、UTC 时区和默认 schema，不通过 JPA 自动建表或改表。
- `V1__baseline.sql` 建立 `app` schema 和 15 张业务表（`app_user`、`login_token`、`user_session`、`user_feed_group`、`feed_source`、`subscription`、`feed_entry`、`article_content`、`filter_rule`、`favorite`、`delivery_plan`、`delivery_batch`、`delivery_batch_item`、`delivery_attempt`、`poll_run`）：UUID 主键、UTC `timestamptz`、外键、状态/数值 CHECK 约束、唯一键与文档要求的索引。
- 通过部分唯一索引保证自动批次 `(user_id, window_start, window_end, plan_version)` 唯一、手动批次 `(user_id, trigger_request_id)` 幂等；CHECK 约束要求 MANUAL 批次必须带 `trigger_request_id` 且 `window_end > window_start`。这为 AC-08 提供数据库约束基础，批次业务服务与并发/重启测试尚未实现。
- `app_user.email_normalized` 使用 `varchar(320)` 唯一约束，未引入 CITEXT 扩展；邮箱规范化由应用后续实现。
- 新增 identity 模块 JPA 映射：`AppUser`、`LoginToken`、`UserSession` 实体、对应状态枚举与 Spring Data JPA 仓库（`AppUserRepository`、`LoginTokenRepository`、`UserSessionRepository`）。其他业务表暂不映射实体，随对应模块阶段补充，避免一次性生成未实现模块的持久化代码。
- Actuator 保持仅暴露 `health`、`show-details=never`；readiness 分组显式包含 `readinessState` 与 `db`，数据库不可用时 readiness 不返回 `UP`；liveness 仍只表示进程存活（对应 OPS-04 的当前实现基础，尚未做数据库故障注入测试）。
- 测试支撑：`PostgresIntegrationTest` 每个测试 JVM 启动一个临时 PostgreSQL 17.12.0 实例并通过动态属性注入数据源；原有 context/健康端点测试改为使用真实 PostgreSQL，新增迁移、身份仓库唯一约束、批次部分唯一索引/CHECK 约束集成测试。

**实际执行的验证：**

- 在 macOS arm64、Java 25.0.2 环境首次运行 `./mvnw -B test` 时，旧测试因尝试连接本机 `127.0.0.1:5432` 而失败；改为嵌入式 PostgreSQL 测试支撑后修复。
- `cd open-kindle-rss-backend && JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home ./mvnw -B clean verify` → `Tests run: 16, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`（包含 9 个主源码文件与 6 个测试源码文件编译；测试覆盖迁移、15 张业务表、timestamptz、身份实体读写与唯一约束、批次唯一/CHECK 约束、应用上下文与健康端点）。
- 上述测试日志确认实际使用嵌入式 PostgreSQL 17.12.0（`aarch64-apple-darwin`），Flyway 成功应用 V1，Hibernate `ddl-auto=validate` 初始化通过；第二个 Spring 测试上下文复用同一数据库时 Flyway 校验版本 1 已是最新。
- 全仓库检索旧项目名（大小写不敏感，排除 `.git`、`node_modules`、`target`、`dist`）→ 无匹配。
- 本任务未修改前端源码，因此未重跑前端 format/lint/build；沿用阶段 0.1 的前端检查证据。

**未验证或阻塞：**

- 本机无 Docker，且未安装独立 `psql`/PostgreSQL 服务；Docker Compose、容器启动、真实容器网络和独立 PostgreSQL 实例启动未执行。数据层仅在嵌入式真实 PostgreSQL 17.12.0 上验证，未使用 H2 或 mock 替代。
- 嵌入式 PostgreSQL 测试二进制仅在 macOS arm64 实际运行；Linux/macOS x86_64 profile 已配置但本环境未执行，GitHub Actions 工作流尚未在远程实际运行。
- `_FILE` secret 文件加载、`SPRING_DATASOURCE_PASSWORD_FILE`、`.env.example` 与 Compose 文件尚未实现；当前数据库密码通过 `SPRING_DATASOURCE_PASSWORD` 环境变量读取（`_FILE` 与 `.env.example` 已在同日后继任务完成，Compose 仍待做）。
- 其他 12 张业务表尚无 JPA 实体/仓库和服务层；无 API、登录、业务页面或邮件投递实现。
- 原版行为 V-01 至 V-10 仍未验证，保持 TBD；未默认开启匿名注册或真实 Kindle 邮件发送。

**TBD/ADR 变化：** ADR-0004 已记录 Java 25 基线更新与嵌入式 PostgreSQL 17 本地测试回退方案；新增实现采用应用规范化文本列而非 CITEXT 扩展；V-01 至 V-10 无变化。未新增微服务、消息代理或额外基础设施前提。

**下一步入口条件：** 用户检查并提交本任务后，进入阶段 0 剩余配置/环境基线与最小验证（`.env.example`、secret `_FILE` 读取或明确的注入方式、模块依赖规则/ArchUnit、Compose；Compose 验证需要 Docker 或用户认可的环境），或按用户指定先进入阶段 1 登录/会话功能。在这些入口条件完成前不进入下一阶段业务实现。

### 2026-12-16 — 阶段 0.1 前后端框架骨架（历史记录：Java 基线已于 0.2 升级为 25）

**完成内容：**

- 新增 ADR-0004，固定 Maven 3.9.9、Spring Boot 3.5.16、Java 21、Flyway、Spring Data JPA + JdbcTemplate、Vite 8 + React 19 + Ant Design 6、Apache HttpClient 5、自研 EPUB 3 和测试栈。
- 后端：Maven Wrapper、最小 Spring Boot 服务、Actuator liveness/readiness；仅暴露 health，`show-details=never`。
- 前端：Vite + React + TypeScript + Ant Design SPA 骨架；系统状态页通过 Vite 代理读取后端 readiness；404 页面。
- 目录统一命名为 `open-kindle-rss-backend` 与 `open-kindle-rss-frontend`，同步更新构建命令、CI、忽略规则和文档链接。
- 项目标识统一为 `open-kindle-rss`：Java 包改为 `com.openkindlerss`，Maven `artifactId` 改为 `open-kindle-rss`，前端包名改为 `open-kindle-rss-frontend`，移除全部旧项目名字样。
- 工程基础：根 `.gitignore`、`.editorconfig`、`.java-version`、`DEVELOPMENT.md`、GitHub Actions CI 配置（后端 `verify`、前端 lint/build）。
- 前端使用 oxlint + Prettier；后端编译目标 `--release 21`。

**实际执行的验证：**

- `cd open-kindle-rss-backend && JAVA_HOME=<jdk21> ./mvnw -B clean verify` → `Tests run: 4, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。
- `cd open-kindle-rss-frontend && npm run format:check` → 所有文件符合 Prettier。
- `cd open-kindle-rss-frontend && npm run lint` → 通过，无警告。
- `cd open-kindle-rss-frontend && npm run build` → TypeScript 检查与 Vite 构建通过。
- 手工联调：后端监听 18080、Vite 监听 15173；`GET http://127.0.0.1:15173/actuator/health/readiness` 经代理返回 `{"status":"UP"}`；首页标题为 `Open Kindle RSS`。

**未验证或阻塞：**

- 本机未安装 Docker，PostgreSQL/Flyway/Compose 尚未实现和验证。
- CI 工作流已加入配置，但尚未在远程仓库实际运行。
- 前端目前只有系统状态页，无登录、订阅、文章或投递页面。
- 原版行为 V-01 至 V-10 仍未验证，保持 TBD。

**TBD/ADR 变化：** 新增 ADR-0004；Flyway、ORM、HTTP client 和 EPUB 方案已定案，但尚未落地代码。

## 变更日志模板

~~~text
日期：YYYY-MM-DD
阶段：
改动：
验收 ID：
实际执行的构建/测试/手工检查：
结果及证据：
未执行项/原因：
TBD 或 ADR 变化：
遗留问题：
下一阶段入口条件：
~~~

不得将自动生成的设计内容标记成已实现；更新状态前检查实际代码、迁移和运行证据。
