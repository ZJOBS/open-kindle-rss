# 15 — 分阶段实施路线图

## 总规则

严格按依赖推进，每个阶段产出可运行或可审查的增量。每阶段先更新 docs/17 状态；结束按 docs/16 验收。agent 工作步骤见 docs/18。新发现的原版行为先记录证据和影响，不能悄悄改需求。

## 阶段 0 — 验证、架构冻结和仓库基线

**目标：** 把不确定性变成清晰的实现约束，并建立可维护工程骨架。

**任务：**

- 将已知技术栈和范围导入 ADR；决定构建工具、依赖版本锁定、迁移框架、React bundler、HTTP client、EPUB 实现方式。
- 对可访问的原版完成登录、发现、订阅、过滤、搜索、收藏、计划、EPUB 邮件流程观察；无法观察则保留 TBD。
- 定义唯一 demo feed/fixture；记录 NAS 型号、架构和可用 SMTP 测试方案。
- 建立前后端目录、格式化/构建/CI、环境配置样例、模块依赖规则和数据库迁移基线。

**交付：** ADR、版本锁定文件、最小可构建服务、配置说明、验证清单。

**退出条件：** 所有会改变身份、租户/分享、核心状态或批次唯一键的决定已定案或明确隔离为不可阻塞 TBD；新机器可复现构建；不会有默认公开登录/邮件投递。

## 阶段 1 — 应用骨架、登录和核心页面框架

实现 Spring Boot 3 + React/TS/AntD 单体交付、PostgreSQL 17 migration、健康端点、错误格式、会话与 magic link、allowlist/初始化管理员、受保护 SPA。SMTP sink 验证登录邮件；不接入实际 Kindle 投递。

**退出条件：** 认证有效、token 单用、两个用户越权测试通过；配置 secret 不回显；本地 Compose 可启动。

## 阶段 2 — Feed 目录、发现与订阅

实现 FeedSource、Subscription、手动 URL 安全发现、RSS/Atom 验证、来源目录浏览、搜索、订阅启停/删除、批量订阅和最近状态页。可先用可追溯的种子目录，避免虚构推荐源。

**退出条件：** URL 防护、重复订阅限制、用户隔离、批量部分成功回执；发现失败可诊断。

## 阶段 3 — 调度轮询与条目标准化

实现 Quartz JDBC JobStore、轮询租约/幂等、Rome RSS/Atom 解析、HTTP validators、dedupe key、PollRun、错误分类和退避。界面可手动刷新；暂不进行自动邮件发送。

**退出条件：** 重复触发不重复条目；单源失败隔离；应用重启恢复；调度频率和并发有上限。

## 阶段 4 — 正文提取、搜索、过滤与收藏

实现安全正文抓取、Jsoup/Readability4J、HTML 净化和版本化状态；文章库、搜索、收藏、分组（如阶段 0 决定）、规则 CRUD 与预览；保留摘要回退。

**退出条件：** SSRF/恶意 HTML 测试；正文不可用显示清楚；搜索与过滤语义一致；收藏授权隔离。

## 阶段 5 — DeliveryPlan 与自定义 EPUB 3

实现窗口规则版本、预览候选、批次快照、基于快照的 EPUB 构建、封面/目录/样式、限制和 artifact 校验；邮件发送仍通过测试 sink 或下载验证。

**退出条件：** 自动批次唯一键、批次重现、EPUBCheck 通过，目标样本中文/图片/长文验证；真实设备结果记录或明确阻塞。

## 阶段 6 — SMTP/Kindle 手动投递

实现实例 SMTP secret、用户 Kindle 地址、配置校验、手动发送、DeliveryAttempt 状态、READY/SENT/FAILED/UNCERTAIN 处理、历史页和重发保护。

**退出条件：** 测试 SMTP 错误场景通过；用户授权下至少一封 Kindle 实机闭环；超时结果不会盲目重复发送。

## 阶段 7 — 自动计划、重启恢复和运维面板

实现用户本地计划、Quartz 计划 upsert、misfire 策略、恢复 job、积压节流、状态视图、清理策略、备份/恢复演练、日志和指标。

**当前进度（2027-01-01）：** 7.1 自动投递计划调度薄片后端已完成并通过自动化测试：默认关闭/可暂停的 `delivery.automation.*`、Quartz `DeliveryPlanJob`、持久窗口游标（迁移 `V6`）、逐窗口补跑保留原窗口与 `delivery_schedule_run` 决策记录、有界自动构建与可选自动发送（不自动重发 `UNCERTAIN`/终态，暂停计划不发送）。7.2 恢复作业与备份恢复安全门控后端已完成并通过自动化测试：迁移 `V7` 持久安全门控（默认暂停 `INITIAL_SAFE_DEFAULT`）、审计事件与实例运行令牌；启动时比对本地卷标记文件检测疑似备份恢复并自动暂停/轮换令牌；默认启用的 Quartz 持久化 `RecoveryJob` 报告过期 `POLLING`/`FETCHING`/`BUILDING` 租约并有界核对过期/缺失租约 `SENDING` 为 `UNCERTAIN`（不自动重发）；`/api/v1/operations/delivery-safety` 与 `/api/v1/operations/recovery/run` 人工核查/暂停/确认恢复/手动扫描 API；OpenAPI 契约同步。7.3 数据与 EPUB artifact 清理 dry-run / 保留策略后端已完成并通过自动化测试：`operations.cleanup.*` 独立保留期与默认关闭周期 dry-run 作业、迁移 `V8`（`delivery_batch.artifact_purged_at` 与 `cleanup_run` 审计）、受认证/CSRF 保护的 `POST /api/v1/operations/cleanup/dry-run` 与必须显式 `confirmApply=true` 的 `POST /api/v1/operations/cleanup/apply`，跳过收藏、任何批次快照引用条目、非终态正文与未完成/`UNCERTAIN` 批次正文/产物，终态 artifact 仅安全删除文件成功后标记；OpenAPI 契约同步为 8 标签/32 路径/39 操作/64 schema。7.4 运维状态与指标摘要后端薄片已完成并通过自动化测试：受会话保护的只读 `GET /api/v1/operations/status` 汇总 Quartz 运行/作业与触发器计数/最早下次触发、自动作业开关、Feed 失败/轮询状态/过期租约、正文各状态/过期抓取租约、安全门控与当前会话用户批次计数、SMTP 配置存在性布尔、artifact/临时卷容量与最近清理审计摘要，仅返回计数/枚举/时间/布尔且不泄露路径/邮箱/正文/凭据；无新配置或迁移；OpenAPI 契约同步为 8 标签/33 路径/40 操作/73 schema。7.5 跨窗口积压限速与人工释放后端薄片已完成并通过自动化测试：新增 `delivery.automation.max-backlog-windows`（默认 3，范围 1–365），到期未处理窗口数超过阈值时挂起该计划并保留原窗口（不创建批次、不跳过、不占后续扫描），迁移 `V9` 持久化挂起/释放水位与 `delivery_backlog_release` 审计；受会话保护的 `GET /api/v1/operations/delivery-backlog` 与必须显式确认的 `POST /api/v1/operations/delivery-backlog/release`（未确认 409、未配置计划 404、未挂起幂等、释放写审计不清除安全门控/不发送批次）；释放后仍按原窗口逐窗口补处理；OpenAPI 契约同步为 8 标签/35 路径/42 操作/75 schema。7.6 用户隐私删除后端薄片已完成并通过自动化测试：只读删除预检只返回当前用户各类个人数据与 artifact 计数；确认删除 API 必须 `confirmDelete=true`（否则 409），存在 `BUILDING`/`SENDING` 批次或受控 artifact 无法安全删除时拒绝且不改数据/文件；成功时同事务显式删除本人过滤规则/收藏/订阅/分组/投递计划/批次/条目快照/尝试/调度记录/积压释放审计/登录令牌/会话与受控 artifact，解除他人批次重发关联，将 `app_user` 匿名停用为不可逆墓碑（保留 UUID 行维持实例级审计 NO ACTION 外键），共享 FeedSource/FeedEntry/正文与其他用户数据不变；迁移 `V10` 新增 17 列仅计数隐私删除审计；OpenAPI 契约同步为 8 标签/37 路径/44 操作/78 schema。7.7 受控遗留临时文件清理后端薄片已完成并通过自动化测试：按代码实现修正范围为受控 artifact 根下 UUID 批次目录 `.tmp-*.epub` 与实例标记同目录 `instance-token-*.tmp`（现有抓取在内存处理、无抓取临时目录）；新增 `operations.cleanup.retention.temp-files`（默认 1d，范围 1h–3650d），复用受保护 dry-run/apply 在终态 artifact 后追加 `tempFiles` 类别，仅清理受控非符号链接目录内匹配命名且 mtime 早于截止时间的普通文件，不递归、不跟随符号链接、不删除目录/非匹配文件；候选 ID 为确定性不透明 UUID，响应/审计/日志不输出路径或文件名，apply 删除前重校验、缺失幂等成功、单项异常计入 `failures`；迁移 `V11` 为 `cleanup_run` 增加 `temp_file_candidates`/`temp_file_affected` 并重建三个 CHECK（22 列、中文注释）；OpenAPI 快照保持 8 标签/37 路径/44 操作/78 schema（仅 `tempFiles` 属性与描述变化）；全量 308 项测试通过。7.8 最近备份时间/过期可见性后端薄片已完成并通过自动化测试：新增 `operations.backup.*`（`OPERATIONS_BACKUP_STATUS_FILE` 默认 `data/runtime/last-backup-at`，Compose `app_data` 卷内路径；`OPERATIONS_BACKUP_MAX_AGE` 默认 `7d`，范围 `1h`–`365d`），`FileBackupStatusReader` 仅只读解析外部备份流程原子写入的单行 UTC ISO-8601 时间戳状态文件（非符号链接普通文件、≤64 字节、不晚于当前时刻），缺失/非法/链接/目录/超长/未来时间降级为不可用且过期、不伪造时间、不创建或修改文件、不返回路径；`GET /api/v1/operations/status` 增加 `backup` 摘要（`available`/`lastBackupAt`/`ageSeconds`/`maxAgeSeconds`/`overdue`），OpenAPI 快照更新为 8 标签/37 路径/44 操作/79 schema，无新迁移或路径/错误码；全量 316 项测试通过。7.9 脱敏运维诊断摘要后端薄片已完成并通过自动化测试：新增受会话保护、只读的 `GET /api/v1/operations/diagnostics`，返回应用名称/构建版本（`build-info` 优先、JAR manifest 回退、否则 `unknown`）/Java 运行时版本、JDBC metadata 数据库可达性与产品名称/版本、Flyway 版本化迁移当前版本/已应用数/待应用数/是否最新、liveness/readiness 探针状态码（不读取含邮件健康检查的聚合健康、不触发外部 SMTP）及既有 `OperationsStatus` 摘要；各观测点独立隔离异常并安全降级，日志仅记异常类名，响应不含邮箱、正文、token、凭据、完整 URL 查询参数、连接串/主机/用户名/密码、路径或异常消息；`pom.xml` 为 `spring-boot-maven-plugin` 增加 `build-info`；无新迁移/配置/错误码，OpenAPI 快照同步为 8 标签/38 路径/45 操作/84 schema；全量 324 项测试通过。当前仅交付摘要 API，ZIP 诊断包下载、错误码样例与配置存在性布尔导出未实现。2026-12-31 真实公网 `https://www.tmtpost.com/rss.xml` 已完成发现→订阅→刷新→19 篇正文→19 条批次→EPUB→真实 SMTP 接受，修复 `SafeFeedFetcher` 响应 `charset` 丢失与模板 `v6` 列表结构（真实 `v5` EPUB 的 2 个 EPUBCheck `RSC-005`）缺陷；全量 327 项测试通过，真实 `v6` 重生成/发送与 Kindle 设备确认仍待用户复核（2027-01-01 真实 `v7` 含图片批次已发送并由用户目标 Kindle 实机确认图片正常加载、清晰度与排版正常）。2027-01-01 前端单页 SPA 已完成「纸张与墨绿」设计系统并接入文章库、订阅管理、投递与批次、过滤规则与系统设置/运维视图，组件测试、lint、构建与格式检查通过，真实浏览器 E2E 与真实后端联调未执行。剩余：真实备份/恢复演练、真实长时间关机积压、真实进程重启/misfire/容器/多实例验证与前端真实浏览器/后端联调。

**退出条件：** 时区/DST、NAS 关机补跑、发送不确定、数据库恢复演练均有结果；自动计划默认可关闭且可暂停。

## 阶段 8 — NAS 发布与首版收尾

固定镜像版本、多架构验证、Compose secrets/卷/反向代理、升级与回滚说明、用户操作手册、受控小规模导入及容量观察。

**退出条件：** 按 docs/11 可从备份重建；公网暴露面受控；部署、备份和 Kindle 端到端记录齐全；剩余 TBD 列表可接受。

## 依赖关系

阶段 0 → 1 → 2 → 3 → 4 → 5 → 6 → 7 → 8。阶段 5 可先用内存/测试 SMTP 验证，不等待阶段 6；阶段 8 的部分 Compose/构建配置可在阶段 1 提前搭建，但 NAS 发布验收仍在阶段 8。

## 跨阶段待办任务

- **引入 Swagger/OpenAPI 接口文档**（2026-12-27 完成）：后端引入 `org.springdoc:springdoc-openapi-starter-webmvc-ui:2.10.3`，生成 OpenAPI 3.1.0 描述并提供 Swagger UI；默认 `OPENAPI_ENABLED=false`，显式启用后文档/UI 只读入口允许匿名查看（默认 `/api/v1/openapi`、`/api/v1/openapi.yaml`、`/api/v1/openapi/swagger-config`、`/api/v1/swagger-ui.html`、`/api/v1/swagger-ui/**`），业务 API 仍由全局 `AuthInterceptor` 与 CSRF 保护；关闭 Spring Boot 默认静态资源映射避免 `/webjars/**`、`/v3/api-docs` 等公开绕过，并校验 `openapi.*` 路径及 `springdoc.*` 配置一致性；全部控制器补齐 `@Tag`/`@Operation`/`@Parameter`，全部 API 请求/响应模型及字段补齐 `@Schema` 说明并拆分重名请求模型 schema；契约快照 [docs/openapi/open-kindle-rss-v1.json](openapi/open-kindle-rss-v1.json) 纳入版本控制并由 `OpenApiIntegrationTest` 比对；配置校验与安全/集成测试、docs/06、docs/14、docs/17 已同步。未执行真实浏览器加载 Swagger UI、容器/外部 CI 验证（与其他任务阻塞相同）。

## 每阶段固定交付物

- 代码、迁移、配置或用户文档中与该阶段相关的可审查差异。
- 需求/验收 ID 与实现的对应关系。
- 实际运行的构建/测试/手工验证证据；未执行项和原因。
- ADR 或 TBD 变更、风险、后续工作项。
- 更新 docs/17-implementation-status.md，并明确下一阶段入口条件。
