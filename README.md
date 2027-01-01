# Open Kindle RSS 工程文档包

本套文档用于指导 AI coding agent 分阶段实现个人部署的 Open Kindle RSS 核心功能复刻版。产品和技术基线已固定；原版行为证据不足处明确标注 TBD / 待验证，避免伪造兼容性承诺。

## 目录

~~~text
open-kindle-rss/
├── AGENTS.md                         # agent 入口和协作规则
├── README.md                         # 本说明和阅读顺序
└── docs/
    ├── 00-overview.md                # 目标、边界、术语、关键约束
    ├── 01-prd.md                     # 用户、需求、范围与质量属性
    ├── 02-functional-rules.md        # 功能和业务规则、待验证清单
    ├── 03-architecture.md            # 模块化单体及运行时设计
    ├── 04-domain-and-states.md       # 领域对象与状态机
    ├── 05-database.md                # PostgreSQL 结构建议与迁移规则
    ├── 06-api.md                     # REST API 契约基线
    ├── 07-rss-fetch-content.md       # RSS、抓取、安全与正文处理
    ├── 08-epub.md                    # EPUB 3 生成规范
    ├── 09-kindle-delivery.md         # SMTP/Kindle 投递与失败处理
    ├── 10-scheduling-recovery.md     # Quartz 调度、幂等、恢复
    ├── 11-deployment-nas.md          # Docker Compose、NAS、升级
    ├── 12-configuration-security.md # 配置、认证、威胁控制
    ├── 13-observability-backup.md    # 日志、监控、备份恢复
    ├── 14-testing.md                 # 分层测试和质量门禁
    ├── 15-implementation-roadmap.md  # 阶段、依赖、交付物
    ├── 16-acceptance.md              # 可执行验收标准
    ├── 17-implementation-status.md   # 实施状态模板
    ├── 18-ai-agent-workflow.md       # agent 逐阶段工作流
    ├── openapi/                      # 版本化 OpenAPI 3 契约快照
    └── decisions/                    # 已记录的关键架构决策
~~~

## 建议阅读顺序

1. [AGENTS.md](AGENTS.md)、[项目概览](docs/00-overview.md)、[PRD](docs/01-prd.md)、[功能规则](docs/02-functional-rules.md)。
2. [架构](docs/03-architecture.md)、[领域和状态](docs/04-domain-and-states.md)、[数据库](docs/05-database.md)、[API](docs/06-api.md)。
3. 专项约束：[RSS 与正文](docs/07-rss-fetch-content.md)、[EPUB](docs/08-epub.md)、[Kindle 投递](docs/09-kindle-delivery.md)、[调度恢复](docs/10-scheduling-recovery.md)、[NAS 部署](docs/11-deployment-nas.md)、[安全](docs/12-configuration-security.md)、[运维](docs/13-observability-backup.md)、[测试策略](docs/14-testing.md)。
4. 按[实施路线图](docs/15-implementation-roadmap.md)执行阶段；用[验收标准](docs/16-acceptance.md)判定完成，用[实施状态](docs/17-implementation-status.md)记录证据。
5. 每个阶段由[AI agent 工作流](docs/18-ai-agent-workflow.md)驱动；不应跳过入口条件或把待验证项默认为原版行为。决策见 [ADR-0001](docs/decisions/ADR-0001-modular-monolith.md)、[ADR-0002](docs/decisions/ADR-0002-processing-pipeline.md)、[ADR-0003](docs/decisions/ADR-0003-kindle-delivery.md)、[ADR-0004](docs/decisions/ADR-0004-engineering-baseline.md)。

## 已知决策与假设边界

个人部署、Kindle 阅读、模块化单体和技术栈是用户已选定基线。已确认的产品范围包含邮件无密码登录、源发现和订阅管理、抓取与正文、筛选、搜索、收藏和定时 Kindle 邮件投递。定时投递的具体时刻、文章切分、重发语义、内容提取成功条件、发现页数据来源、原版登录邮件和所有精确 UI/排序规则均待验证。文档中的候选默认值是本项目实施建议，不代表原版行为。

## 开发入口

直接将本目录作为项目文档根目录，要求 agent 先阅读 AGENTS.md 和 docs/18-ai-agent-workflow.md，再按路线图一次推进一个阶段。实施状态以 docs/17-implementation-status.md 为准。

## 代码结构

~~~text
compose.yaml                Docker Compose 基线（web + app + db；尚未在本机 Docker 验证）
open-kindle-rss-backend/    Spring Boot 3 + Java 25（Maven Wrapper）
open-kindle-rss-frontend/   Vite + React + TypeScript + Ant Design
~~~

当前包含阶段 0 的前后端可构建骨架、PostgreSQL 17 + Flyway + Spring Data JPA 数据层基线、统一 API 错误格式，阶段 1 的 magic link 请求/校验、会话 Cookie、`/auth/me`、登出、登录请求限流、默认认证拦截、CSRF 同步器令牌、前端登录/验证页与受保护 SPA、两用户隔离测试和 Compose/Dockerfile/nginx 配置基线（SMTP 测试 sink），阶段 2 后端（Feed 来源目录浏览/搜索/游标分页、手动 URL 安全发现与 RSS/Atom/RDF 解析、HTML 替代 Feed 探测、订阅创建/启停/重命名/取消/批量部分成功/最近状态、SSRF 与重定向/DNS/大小/超时限制），阶段 3 后端（Quartz JDBC JobStore 与独立 `quartz` schema `V3` 迁移、自动轮询与租约恢复、ETag/Last-Modified 条件请求与 304、Rome 条目字段解析、带版本去重键与幂等入库、`poll_run` 诊断、指数退避与永久错误标记、`POST /api/v1/subscriptions/{id}/refresh`、过期租约回收），阶段 4.1 后端（受限正文抓取复用 SSRF/重定向/超时/响应体上限、Readability4J 提取、Jsoup allowlist 净化、`article_content` 租约/重试/状态回写与 Quartz 自动任务、`GET /api/v1/entries/{id}` 条目详情、`POST /api/v1/entries/{id}/content/retry` 正文重试与用户可见性隔离），阶段 4.2 后端（`GET /api/v1/entries` 游标分页/来源/时间/收藏/关键词过滤与搜索、`PUT/DELETE /api/v1/entries/{id}/favorite` 幂等收藏、`GET /api/v1/favorites` 收藏分页与用户隔离），阶段 4.3 后端（过滤规则 CRUD、字段/操作符/长度/作用域校验、启用/排序、`POST /api/v1/filter-rules/preview` 只读预览近期条目、订阅删除时由 Java 业务层同事务清理限定规则（不使用数据库级联删除）），以及阶段 5.1 后端（投递计划 `GET/PUT /api/v1/delivery-plan`、Kindle 邮箱/IANA 时区/本地时间/白名单调度配置校验与版本递增、脱敏邮箱返回、版本化每日窗口规则 `DAILY_V1`、`POST /api/v1/delivery/preview` 只读候选/规则排除/正文或摘要回退/字节估算/上限截断且不落库不发送邮件），阶段 5.2 后端（`POST/GET /api/v1/delivery/batches`、`GET /api/v1/delivery/batches/{id}`、`POST /api/v1/delivery/batches/{id}/cancel`，手动 `Idempotency-Key` 与自动窗口唯一键幂等、与预览一致的不可变条目快照与 `content_source`（迁移 `V4`）、批次列表游标分页/用户隔离/可取消状态、`FOR UPDATE SKIP LOCKED` 构建租约与条件状态转换、无数据库级联删除且不发送邮件），以及阶段 5.3 后端（JDK `java.util.zip` 自行生成确定性 EPUB 3：`mimetype` 首项 STORED、`META-INF/container.xml`、EPUB 3.0 OPF、nav、CSS、确定性 PNG 封面（模板 `v5` 起 1200x1600，模板 `v6` 修复 `ul`/`ol` 直接子元素结构）与按快照 `ordinal` 排版的章节；`FULL_TEXT` 再按 allowlist 净化、`SUMMARY` 安全回退与空标题回退；分章与 ZIP/大小限制错误码；迁移 `V5` 记录 EPUB 大小/生成器版本/模板版本；租约内构建、续租、受控 artifact 原子写入与大小/SHA-256 校验、条件 `markReady`/`markFailed` 与取消/租约丢失清理；受保护下载 `GET /api/v1/delivery/batches/{id}/download` 的 404/409/410 语义与安全响应头；固定版本 EPUBCheck `5.4.0` 实际校验生成/下载产物通过），以及阶段 6 后端（`POST /api/v1/delivery/batches/{id}/send` 显式发送 `READY` 批次，事务内登记 `delivery_attempt` 与发送租约、投递尝试 `ACCEPTED`/`REJECTED`/`UNKNOWN` 与批次 `SENT`/`FAILED`/`UNCERTAIN` 状态映射、发送前 EPUB 大小/SHA-256 复核、UTF-8 纯文本与 `application/epub+zip` MIME 附件、SMTP 异常稳定错误码与敏感信息脱敏；`SENT`/`FAILED`/`UNCERTAIN` 必须 `confirmResend=true` 克隆不可变快照创建带 `resent_from_batch_id` 的新批次并审计；过期/缺失发送租约保守核对为 `UNCERTAIN` 且不自动重发；本地 GreenMail SMTP sink 验证真实附件投递与 Message-ID 记录），阶段 7.1 后端（默认关闭的自动投递计划调度薄片：`delivery.automation.*` 配置与启动范围校验、迁移 `V6` 的 `delivery_plan` 下一窗口游标/部分索引与 `delivery_schedule_run` 处理记录、Quartz `DeliveryPlanJob` 仅在显式启用时注册并按持久游标保留原计划窗口逐窗口补处理（空窗口记录 `WINDOW_EMPTY`、每计划每轮一个窗口）、有界自动构建与可选自动发送 `SCHEDULED/READY` 且计划启用的批次且不自动重发 `UNCERTAIN`/终态、暂停计划不发送），阶段 7.2 后端（恢复作业与备份恢复安全门控：迁移 `V7` 创建 `runtime_instance_state` 实例令牌、默认暂停 `INITIAL_SAFE_DEFAULT` 的持久门控 `delivery_safety_state` 与审计事件 `delivery_safety_event`；启动时比对本地卷标记文件 `delivery.safety.instance-marker-file` 检测疑似备份恢复并自动暂停/轮换令牌；默认启用的 Quartz 持久化 `operations/recovery-job` 报告过期轮询/正文/构建租约并有界将过期或缺失租约的 `SENDING` 批次保守核对为 `UNCERTAIN`（不调用 SMTP、不自动重发）；受认证与 CSRF 保护的 `GET /api/v1/operations/delivery-safety`、`POST /api/v1/operations/delivery-safety/pause`、`POST /api/v1/operations/delivery-safety/resume`（必须 `confirmBacklogReviewed=true` 且无 `SENDING` 批次）与 `POST /api/v1/operations/recovery/run`，门控暂停只阻断自动计划/构建/发送，手动端点不受影响），阶段 7.3 后端（数据与 EPUB artifact 清理 dry-run / 保留策略： `operations.cleanup.*` 六类独立保留期与默认关闭的周期 dry-run Quartz 作业；迁移 `V8` 新增 `delivery_batch.artifact_purged_at` 与 `cleanup_run` 审计表；受认证/CSRF 保护的 `POST /api/v1/operations/cleanup/dry-run` 列出各类候选与截断标志、`POST /api/v1/operations/cleanup/apply` 必须显式 `confirmApply=true` 才执行；清理正文跳过收藏及 `PLANNED`/`BUILDING`/`READY`/`SENDING`/`UNCERTAIN` 批次引用，清理条目跳过收藏/任何批次快照引用/非终态正文并在同事务先删正文，仅对终态批次安全删除受控目录 artifact 文件成功后才写 `artifact_purged_at`；响应/审计/日志不含邮箱、token、正文或 artifact 路径），阶段 7.4 后端（只读运维状态与指标摘要：受会话保护的 `GET /api/v1/operations/status` 汇总 Quartz 运行/作业与触发器计数/最早下次触发、自动任务开关、Feed 轮询状态/失败来源/过期租约、正文各状态/过期抓取租约、安全门控与当前用户批次计数、SMTP 配置存在性布尔、artifact/临时卷可用与总字节及最近清理审计摘要，仅计数/枚举/时间/布尔且不含邮箱、正文、凭据、URL 或路径；无新配置/迁移），阶段 7.5 后端（跨窗口积压限速与人工释放：新增 `delivery.automation.max-backlog-windows` 默认 3、范围 1–365；到期未处理窗口数超过阈值且未被释放水位覆盖时挂起计划并保留原窗口，不创建批次/不跳过/不占后续扫描；迁移 `V9` 增加 `delivery_plan` 可空挂起/释放水位列与 CHECK 及 `delivery_backlog_release` 释放审计表；受会话保护的只读 `GET /api/v1/operations/delivery-backlog` 与受会话+CSRF 保护、必须显式 `confirmBacklogReviewed=true` 的 `POST /api/v1/operations/delivery-backlog/release`（未确认 409、未配置计划 404、未挂起幂等不写审计、实际释放锁计划写水位/清挂起/追加审计）；释放不解除实例级安全门控、不发送或重发批次，随后按原窗口逐窗口补处理；仅改邮箱保留积压状态，规则变更/禁用/重启用清空），阶段 7.6 后端（用户隐私删除：受会话保护的只读 `GET /api/v1/operations/privacy/deletion-preview` 仅返回当前用户各类个人数据、将解除的跨用户重发关联与 artifact 文件计数；受会话+CSRF 保护的 `POST /api/v1/operations/privacy/delete` 必须显式 `confirmDelete=true`，存在 `BUILDING`/`SENDING` 批次返回 409 `PRIVACY_DELETION_IN_PROGRESS`、受控 artifact 无法安全删除返回 409 `PRIVACY_DELETION_ARTIFACT_FAILED` 且不修改数据/文件；确认后同事务显式删除本人过滤规则/收藏/订阅/分组/投递计划/批次/条目快照/尝试/调度记录/积压释放审计/登录令牌/会话与受控 artifact，解除他人批次 `resent_from_batch_id` 关联，将 `app_user` 匿名停用为不可逆墓碑（清空展示名、`deleted+<uuid>@deleted.invalid`、`DISABLED`、保留 UUID 行以维持实例级审计 NO ACTION 外键），共享 FeedSource/FeedEntry/正文与其他用户数据保留；迁移 `V10` 新增 17 列仅计数 `privacy_deletion_audit`（唯一用户、非负 CHECK、NO ACTION 外键、索引、中文注释）），以及跨阶段待办任务 Swagger/OpenAPI（`springdoc-openapi-starter-webmvc-ui 2.10.3` 生成 OpenAPI 3.1 描述，默认 `OPENAPI_ENABLED=false`，显式启用后文档/UI 只读入口允许匿名查看（默认 `/api/v1/openapi`、`/api/v1/openapi.yaml`、`/api/v1/swagger-ui.html` 与 `/api/v1/swagger-ui/**`），业务 API 仍受会话/CSRF 保护，全部控制器与 API 模型补齐 Swagger 注解，关闭默认静态资源映射与独立 `SPRINGDOC_*` 绕过；契约快照 `docs/openapi/open-kindle-rss-v1.json` 纳入版本控制）。阶段 7.7 后端（受控遗留临时文件清理，OPS-03/AC-12/SEC-01/SEC-04）：新增 `operations.cleanup.retention.temp-files`（默认 `1d`，范围 `1h`–`3650d`）；按代码实现修正范围为受控 artifact 根下 UUID 批次目录 `.tmp-*.epub` 与实例标记同目录 `instance-token-*.tmp`（现有抓取在内存处理、无抓取临时目录）；`FilesystemTempFileCleanupStore` 仅扫描/重校验删除受控非符号链接目录内匹配命名且 mtime 早于 cutoff 的普通文件，不递归、不跟随符号链接、不删除目录/非匹配文件，候选 ID 为确定性不透明 UUID，响应/审计/日志不输出路径或文件名；`OperationsCleanupService` 在终态 artifact 后追加 `tempFiles` 类别，apply 异常隔离且缺失幂等成功；迁移 `V11` 为 `cleanup_run` 增加 `temp_file_candidates`/`temp_file_affected` 并重建三个 CHECK（22 列、中文注释）；OpenAPI 快照仍为 8 标签/37 路径/44 操作/78 schema（仅 `tempFiles` 属性与描述变化）。阶段 7.8 后端（最近备份时间/过期可见性，OPS-04/SEC-04）：新增 `operations.backup.*`（`OPERATIONS_BACKUP_STATUS_FILE` 默认 `data/runtime/last-backup-at`，Compose 注入 `app_data` 卷内 `/var/lib/open-kindle-rss/runtime/last-backup-at`；`OPERATIONS_BACKUP_MAX_AGE` 默认 `7d`，范围 `1h`–`365d`），应用不执行备份，仅只读解析外部备份流程确认成功后以原子替换写入的单行 UTC ISO-8601 时间戳状态文件（非符号链接普通文件、1–64 字节、不晚于当前时刻）；缺失/不可读/目录/符号链接/非法/多行/超长/未来时间返回 `available=false`、`lastBackupAt=null`、`ageSeconds=null`、`overdue=true`，不伪造时间、不创建或修改文件、不返回路径，异常日志只记异常类名；`GET /api/v1/operations/status` 增加 `backup` 摘要（`available`/`lastBackupAt`/`ageSeconds`/`maxAgeSeconds`/`overdue`）；无新迁移/API 路径/错误码，OpenAPI 快照更新为 8 标签/37 路径/44 操作/79 schema（新增 `BackupStatusSummary`），该摘要仅反映备份时间记录与阈值、不代表备份可恢复或恢复演练通过。阶段 7.9 后端（脱敏运维诊断摘要，OPS-04/AC-11/SEC-04）：新增受会话保护、只读的 `GET /api/v1/operations/diagnostics`，返回应用名称/构建版本（`build-info` 优先、JAR manifest 回退、否则 `unknown`）/Java 版本、JDBC metadata 数据库可达性与产品名称/版本、Flyway 版本化迁移当前版本/已应用数/待应用数/是否最新、liveness/readiness 探针状态码（不读取含邮件健康检查的聚合健康）及既有 `OperationsStatus` 摘要；各观测点独立隔离异常并安全降级，响应不含邮箱、正文、token、凭据、完整 URL 查询参数、连接串、路径或异常消息，不触发抓取/邮件/清理或状态写入；`pom.xml` 增加 `build-info` 生成；无新迁移/配置/错误码，OpenAPI 快照同步为 8 标签/38 路径/45 操作/84 schema，全量 324 项测试通过；当前不生成/下载 ZIP 诊断包，不含错误码样例与配置存在性布尔导出。阶段 4.1 与 5.3/6 进一步扩展正文图片能力（2027-01-01，本项目候选）：迁移 `V12` 新增 `article_image` 与 `delivery_batch_item_image`；正文抓取按 `content.fetch.*`（默认开启、单篇最多 8 张、单图 2 MiB、单篇 6 MiB、16,000,000 像素）复用 SSRF/重定向/超时/响应体限制下载并校验 JPEG/PNG，内存重编码去元数据后按 SHA-256 命名保存，失败图片跳过且不阻断正文 `READY`；批次创建/重发复制不可变图片快照，手动重试/正文保留期清理/条目删除/隐私删除按所有者清理；EPUB 模板提升为 `v7`，按哈希去重写入 `EPUB/images/<hash>.<jpg|png>` 并登记 manifest，章节按原始 URL 精确映射本地图片、缺失显示占位，校验器拒绝远程/越界/未登记/哈希 MIME 冲突，旧 `v1`–`v6` 产物不自动重建；全量 337 项测试通过，真实 `v7` 含图片批次已生成并经真实 SMTP 接受，2027-01-01 用户目标 Kindle 实机确认图片正常加载、清晰度可以、排版正常。2027-01-01 前端单页 SPA 已完成「纸张与墨绿」设计系统改造并接入文章库、订阅管理（含发现 Feed）、投递与批次、过滤规则与系统设置（运维状态/诊断/安全门控/积压/清理/隐私删除/恢复扫描），组件测试、lint、构建与格式检查通过，真实浏览器 E2E 与真实后端联调未执行；2026-12-31 已真实抓取 `https://www.tmtpost.com/rss.xml`（19 篇正文 `READY`、生成 EPUB 并经真实外部 SMTP 接受），2027-01-01 真实 `v7` 含图片批次已生成并发送且用户已在目标 Kindle 实机确认图片正常加载、清晰度与排版正常，但真实 `v5`/`v6` 批次的 Kindle 设备确认、真实进程重启/Quartz misfire 故障注入、真实外部备份脚本写入与备份恢复演练、浏览器 E2E 与 Docker/Compose 运行验证仍未执行；原版 V-01 至 V-10 保持 TBD。代码与配置注释统一为中文，数据库表/列与 identity、catalog、subscription 实体已有中文备注，Quartz 表/列在迁移中带中文注释。构建与运行命令见 [DEVELOPMENT.md](DEVELOPMENT.md)，实际验证证据、阻塞项与后续入口见 [docs/17-implementation-status.md](docs/17-implementation-status.md)。
