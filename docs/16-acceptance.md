# 16 — 验收标准

## 1. 验收分档

- **A：文档/契约验收**——目录、需求、状态、API、部署文档与实现相符。
- **B：自动化验收**——构建、单元、集成、安全和 EPUB 检查有实际结果。
- **C：手工/设备验收**——浏览器交互、NAS 部署、邮件和 Kindle 实机结果。

未执行的等级须标为未验证，不能以文档齐全替代运行验证。以下是编码阶段目标，不表示当前已经通过。

## 2. 产品核心验收

| ID | 验收条件 | 证据 |
|---|---|---|
| AC-01 | 允许邮箱可收到并使用一次性 magic link 登录；过期/重复 token 失败 | API/邮件 sink 测试 + 手工页面验证 |
| AC-02 | 用户可以浏览来源目录、验证 URL、创建/启停/取消单个及批量订阅 | E2E + 数据库关系检查 |
| AC-03 | RSS/Atom 定时或手动轮询生成标准条目；重复轮询无重复记录 | fixture 集成测试与唯一键查询 |
| AC-04 | 正文成功时展示净化正文；失败时显示状态、feed 摘要和原文入口 | HTML fixture + UI 手测 |
| AC-05 | 搜索支持明确字段/过滤；收藏和取消收藏幂等、按用户隔离 | API 集成 + UI 测试 |
| AC-06 | 规则预览与实际投递候选一致，规则字段和组合有 UI/API 说明 | 单测/集成测试 |
| AC-07 | 预览显示某窗口将包含的文章和估算大小，不发送邮件 | API/E2E + SMTP sink 无消息证明 |
| AC-08 | 同一自动窗口只生成一个批次，批次项顺序和内容快照稳定 | 并发集成测试 + DB 唯一约束检查 |
| AC-09 | 生成的 EPUB 3 通过结构校验和 EPUBCheck；目标 Kindle 阅读结果有记录 | CI 报告 + 实机检查清单 |
| AC-10 | 手动 SMTP 发送成功/失败/不确定状态区分准确；错误不泄露 secret | SMTP sink 故障测试 + 日志审查 |
| AC-11 | Quartz 持久化，重启后可恢复；SMTP 不确定不会自动盲目重发 | 重启故障注入报告 |
| AC-12 | Docker Compose 将 DB 与归档文件放在持久卷；DB 不对公网暴露 | Compose 检查 + NAS 部署记录 |

## 3. 安全验收

| ID | 条件 |
|---|---|
| SEC-01 | 用户 A 无法读取、修改或下载用户 B 的私有资源 |
| SEC-02 | SSRF 用例覆盖 IPv4/IPv6、本地/私网/元数据、重定向及 DNS 变化 |
| SEC-03 | 注入脚本和危险 URL 在网页与 EPUB 中不可执行 |
| SEC-04 | secret、token、正文和完整收件邮箱不出现在日志/错误/API 响应 |
| SEC-05 | 登录接口防枚举、限流，Cookie 和 CSRF 策略有效 |
| SEC-06 | PostgreSQL 默认仅内部网络可达，生产访问走 HTTPS 或可信内网 |

## 4. 恢复与运维验收

| ID | 条件 |
|---|---|
| OPS-01 | DB 与 Quartz 状态备份后能在隔离环境恢复并通过一致性检查 |
| OPS-02 | 恢复后自动投递暂停；UNCERTAIN 批次由人核查，不自动重发 |
| OPS-03 | 清理任务 dry-run 能列出将删除内容，未完成/收藏引用不误删 |
| OPS-04 | 健康端点区分 liveness/readiness，Actuator 细节不公开 |
| OPS-05 | NAS 升级、迁移和恢复按说明完成，数据卷未丢失 |

## 5. 性能和容量验收

目标源数量、日条目量、最大正文/图片/EPUB、NAS CPU/内存和响应延迟待在目标硬件确定。阶段 8 选取代表性 fixture/导入数据，观察峰值内存、处理时长、DB 卷和重启恢复时间，再定默认上限。没有这些数据前性能目标标为 TBD。

## 6. 原版对照验收

原版行为对照使用 docs/02 的 V-01 至 V-10。每项只在取得观察证据后标“已验证”；记录复现步骤、版本/日期、屏幕/邮件证据位置和实现差异。未能访问原版的行为继续保留 TBD，并由用户决定采用本项目建议。

## 7. 交付完成标准

首版只有在 AC-01 至 AC-12、SEC-01 至 SEC-06、OPS-01 至 OPS-05 的适用项目有证据，性能 TBD 已明确接受或定量化，部署文档和实际版本一致，且所有未完成项已转入 docs/17 后，才能声明“首版验收”。

## 8. 阶段 4.1 当前覆盖（截至 2026-12-19，不代表首版验收）

| ID | 当前状态 | 证据/阻塞 |
|---|---|---|
| AC-04 | 后端净化正文与失败状态自动化通过；前端展示与手工验收未执行 | `ReadabilityArticleExtractorTest`（4 项）覆盖中文正文提取与恶意 HTML 净化；`SafeArticleFetcherTest`（3 项）覆盖内容类型/错误映射；`ArticleContentIntegrationTest`（5 项）覆盖 `READY` 净化文本、`GET /api/v1/entries/{id}` 返回元数据/正文状态/原文链接与 feed 摘要、失败状态 `RETRY_WAIT`/`UNAVAILABLE` 与手动重试；前端页面与手工浏览器验证未执行，真实公网文章抓取未执行（docs/17） |
| SEC-01 | 条目详情/正文重试授权自动化通过；搜索/收藏/批次/附件资源待后续阶段 | `ArticleContentIntegrationTest` 验证未认证 401、订阅或收藏关系可见、未订阅且未收藏的他人条目 `GET` 与重试均返回 404 `ENTRY_NOT_FOUND`；搜索、收藏 CRUD、批次与 EPUB 下载授权待阶段 4 后续切片与阶段 5 |
| SEC-02 | 正文抓取复用 SSRF 策略并有单元/模拟集成覆盖；真实网络验证未执行 | `SafeArticleFetcherTest` 验证正文委托 `FeedFetcher` 且类型受限；SSRF/重定向/超时/大小限制由阶段 2/3 的 `FeedUrlPolicyTest`、`SafeFeedFetcherTest`、`ValidatingDnsResolverTest` 覆盖并被正文抓取复用；真实公网文章抓取、DNS rebinding 与容器出站策略未验证 |
| SEC-03 | 净化器自动化覆盖脚本/危险 URL/嵌入内容；前端渲染与 EPUB 未验证 | `ReadabilityArticleExtractorTest` 与 `ArticleContentIntegrationTest` 验证 script/style/form/iframe/input、`onclick`/`onerror`、`javascript:` 链接与内联样式被移除，相对链接绝对化，`plainText` 不含脚本；前端未渲染该 API，EPUB 输出待阶段 5 |
| SEC-04 | 正文错误不返回远端响应体或解析堆栈；独立日志审计未执行 | `ArticleContentService` 日志仅记录条目 UUID 与异常类名，`article_content.last_error_code` 仅稳定错误码，`SafeArticleFetcher` 错误消息通用化；真实公网响应/日志审查未执行 |

## 9. 阶段 4.2 当前覆盖（截至 2026-12-21，不代表首版验收）

| ID | 当前状态 | 证据/阻塞 |
|---|---|---|
| AC-05 | 搜索/过滤/收藏后端 API 与数据库自动化通过；UI 测试与前端接入未执行 | `LibraryCursorTest`（2 项）+ `EntryLibraryIntegrationTest`（3 项，嵌入式 PostgreSQL 17.12.0）验证条目列表游标分页、来源/时间范围/收藏状态/关键词过滤、标题/作者/摘要/`READY` 正文纯文本搜索、无正文元数据命中、`%`/`_` 转义、收藏/取消收藏幂等、跨用户隔离与收藏列表分页；当前搜索为 `ILIKE` 子串匹配，相关度排序 V-05 仍 TBD；前端页面/UI 测试与真实数据规模查询计划未执行 |
| SEC-01 | 条目列表、收藏列表与收藏写端点按用户隔离自动化通过；批次/附件资源待后续阶段 | `EntryLibraryIntegrationTest` 验证两用户订阅来源隔离、收藏关系隔离、未知或他人不可见条目收藏/取消收藏统一 404 `ENTRY_NOT_FOUND`、写端点未认证 401 与缺失 CSRF 403；批次/附件授权待阶段 5–6 |

## 10. 阶段 4.3 当前覆盖（截至 2026-12-21，不代表首版验收）

| ID | 当前状态 | 证据/阻塞 |
|---|---|---|
| AC-06 | 规则 CRUD、校验、作用域与预览后端自动化通过；实际投递候选一致性与前端说明未完成 | `FilterRuleEvaluatorTest`（3 项）+ `FilterRuleIntegrationTest`（4 项，嵌入式 PostgreSQL 17.12.0）验证规则字段/操作符说明与 REGEX 拒绝、启用/禁用/position 排序、订阅作用域与用户级规则、规则间 OR 排除、空字段及 READY 正文边界、预览近期条目命中规则 ID/汇总且不落库、订阅删除时由业务层同事务清理限定规则并保留用户级规则；投递批次尚未实现，预览与实际投递候选一致性需阶段 5 复用同一 `FilterRuleEvaluator` 后验收；前端界面与浏览器验证未执行；V-04 原版规则语义仍 TBD |
| SEC-01 | 过滤规则读写、预览与作用域按用户隔离自动化通过；批次/附件资源待后续阶段 | `FilterRuleIntegrationTest` 验证未认证 401、CSRF 403、两用户规则列表隔离、越权 PATCH/DELETE 404 `FILTER_RULE_NOT_FOUND`、使用他人订阅作为作用域 404 `SUBSCRIPTION_NOT_FOUND`、预览只返回当前用户订阅可见条目并只评估本人规则；批次/附件授权待阶段 5–6 |

## 10.1 阶段 5.1 当前覆盖（截至 2026-12-21，不代表首版验收）

| ID | 当前状态 | 证据/阻塞 |
|---|---|---|
| AC-06 | 投递只读候选预览复用规则评估自动化通过；实际批次快照尚未实现 | `DeliveryIntegrationTest` 验证投递候选预览与 `FilterRuleService.evaluate`/`FilterRuleEvaluator` 共用启用规则、作用域与 OR 排除语义，`enabledRuleCount`/排除条目与规则预览语义一致；候选范围只含启用订阅（与规则预览包含禁用订阅的差异已在 docs/02/docs/06 说明）；批次选择与快照尚未实现，规则预览与最终批次项一致性待 5.2 批次快照验证；前端未接入；V-04/V-06 仍 TBD |
| AC-07 | 窗口候选、估算大小与“不发送邮件”后端自动化通过；真实 EPUB/UI 未验证 | `DeliveryIntegrationTest` 与 `DeliveryPreviewLimitsIntegrationTest` 验证窗口 `[start, end)`、排序、规则排除、`max-items`/`max-candidates`/`max-epub-bytes` 截断与超限标志、空窗口估算 0、不写入批次/计划且 mock `MailSender` 无交互；估算为粗估，实际 EPUB 构建与 EPUBCheck 待 5.3；前端预览 UI 与浏览器 E2E 未执行；V-08 仍 TBD |
| AC-08 | 数据库部分唯一键已由既有迁移覆盖；批次创建/快照稳定性未实现 | `DatabaseMigrationIntegrationTest` 既有断言覆盖自动批次部分唯一索引与手动批次幂等约束；阶段 5.1 不创建批次，并发创建与快照稳定性待 5.2 集成测试 |
| SEC-01 | 投递计划与预览按用户隔离自动化通过；批次/附件资源待后续阶段 | `DeliveryIntegrationTest` 验证未认证 401、缺失 CSRF 403、两用户计划独立保存互不可见、预览只读取本人启用订阅与本人规则且不暴露他人条目；批次/EPUB 下载授权待 5.2/5.3 |
| SEC-04 | 脱敏邮箱与 secret 边界后端自动化部分通过；独立日志审查未执行 | `DeliveryIntegrationTest` 断言响应与错误不包含完整 Kindle 邮箱或 SMTP 字样的凭据字段，计划表只存用户配置、`POST /preview` 不调用 `MailSender`；`DeliveryPlanTest` 验证 `toString()` 隐藏邮箱；`DeliveryPropertiesTest` 验证上限配置；独立日志/SMTP 实发审查未执行 |

## 10.2 阶段 5.2 当前覆盖（截至 2026-12-21，不代表首版验收）

| ID | 当前状态 | 证据/阻塞 |
|---|---|---|
| AC-06 | 批次快照与预览复用规则评估自动化通过；前端未接入 | `DeliveryBatchIntegrationTest` 先调用 `POST /delivery/preview` 再创建手动批次，逐项断言候选条目顺序、`contentSource` 与 `contentChars` 一致，覆盖启用规则排除、订阅作用域规则、`READY` 净化 HTML→`FULL_TEXT`、非 `READY`/摘要→`SUMMARY`、禁用订阅与跨用户条目排除；`FilterRuleEvaluatorTest`/`FilterRuleIntegrationTest` 既有规则语义保持通过；前端未接入；V-04 仍 TBD |
| AC-08 | 手动幂等、自动批次唯一键并发、快照不可变性自动化通过 | `DeliveryBatchIntegrationTest` 验证手动 `Idempotency-Key` 重放返回 200 同一批次且不重算，计划更新/时间变化/源条目与正文更新不改写历史快照；自动批次同窗口/计划版本重复与两线程并发只落一个批次与一套条目快照，计划版本升级建立新批次；`DatabaseMigrationIntegrationTest` 断言部分唯一索引与 `V4` `content_source` 列/CHECK/中文注释；`DeliveryBatchTest`/`DeliveryBatchCursorTest` 覆盖状态机/领域校验/游标；无 `MailSender` 交互 |
| AC-07 | 批次登记/取消/状态机后端部分通过；实际 EPUB/EPUBCheck/发送未验证 | `DeliveryBatchIntegrationTest` 验证手动创建 201/重放 200、空窗口 409 不落库、批次列表分页与非法参数、详情快照/脱敏 attempts、取消幂等/不可取消 409/清除租约、租约领取与过期回收/续租/完成/失败条件更新；尚不生成 EPUB、不写 `READY` 产物；实际 EPUB 3/EPUBCheck/自动调度/真实邮件与设备阅读未执行；V-06/V-08/V-10 仍 TBD |
| SEC-01 | 批次列表/详情/取消与创建用户隔离自动化通过；EPUB 下载待 5.3 | `DeliveryBatchIntegrationTest` 验证四个批次端点未认证 401、POST 缺失 CSRF 403、两用户同幂等键互不影响、两用户列表/详情/取消隔离、越权与未知批次统一 404 `DELIVERY_BATCH_NOT_FOUND`，响应不暴露其他用户条目/完整正文/`recipient_hash`/完整邮箱/artifact 位置；EPUB 下载授权待 5.3 |
| SEC-04 | 批次响应脱敏与无邮件发送边界自动化通过；独立日志审查未执行 | `DeliveryBatchIntegrationTest` 断言创建/详情响应不含完整正文快照、`recipient_hash`、完整 Kindle 邮箱，`MailSender` 无任何交互；`DeliveryPropertiesTest` 覆盖新增分页/租约范围校验；独立日志审查与真实 SMTP 实发未执行 |

## 10.3 阶段 5.3 当前覆盖（截至 2026-12-22，不代表首版验收）

| ID | 当前状态 | 证据/阻塞 |
|---|---|---|
| AC-09 | EPUB 3 结构校验与固定版本 EPUBCheck 自动化通过；Kindle 实机阅读未验证 | `DefaultEpubGeneratorTest`（4 项）覆盖 ZIP 首项 STORED `mimetype`、`META-INF/container.xml`、OPF 3.0 元数据/manifest/spine、nav、XHTML 安全净化、摘要回退、空标题、分章、限制与字节确定性；`EpubCheckValidationTest`（1 项）与 `DeliveryEpubIntegrationTest`（1 项下载产物复检）使用真实 `org.w3c:epubcheck:5.4.0` API 断言 fatal/error/warning 为 0；模板 `v5`/`v6`、真实 19 篇批次与 EPUBCheck `RSC-005` 修复见 §10.14；目标 Kindle 投递、转换、目录/字体/图片/多篇实际阅读未执行（docs/17） |
| AC-07 | EPUB 生成、artifact 记录与受保护下载后端自动化通过；发送与 UI 未验证 | `DeliveryEpubIntegrationTest` 验证 `PLANNED`→`BUILDING`→`READY`、EPUB 元数据/SHA/大小/版本落库、下载响应头、artifact 篡改/缺失/元数据不完整 409/410、空快照 `EPUB_EMPTY_BATCH` 失败且无残留；`DeliveryBatchBuildServiceTest`（7 项）覆盖生成/存储失败错误码与清理；`FilesystemEpubArtifactStoreTest` 覆盖路径安全；mock `MailSender` 全程无交互；自动调度/真实 SMTP 与前端未接入；V-06/V-08/V-10 仍 TBD |
| AC-08 | 数据库 `V5` 迁移与构建状态转换自动化通过 | `DatabaseMigrationIntegrationTest`（8 项）断言 Flyway `1,2,3,4,5` 与 `delivery_batch` EPUB 元数据列类型/可空/中文注释/`ck_delivery_batch_epub_size`；`DeliveryBatchIntegrationTest` 既有幂等/唯一键/快照稳定/租约测试保持通过；`DeliveryEpubIntegrationTest` 覆盖构建条件完成与失败路径 |
| SEC-01 | EPUB 下载认证、用户隔离与路径防护自动化通过 | `DeliveryEpubIntegrationTest` 验证下载端点未认证 401、他人批次 404 `DELIVERY_BATCH_NOT_FOUND`、所有者未就绪 409；响应/错误不包含 `artifactLocation` 或存储根目录；`FilesystemEpubArtifactStoreTest` 验证绝对路径/`..`/反斜杠/符号链接拒绝；真实反向代理/容器权限未验证 |
| SEC-03 | EPUB 输出净化自动化覆盖；Kindle 渲染未验证 | `DefaultEpubGeneratorTest` 与 `DeliveryEpubIntegrationTest` 验证 `FULL_TEXT` 章节不含 script/事件属性/内联样式/iframe/`javascript:`/远程图片，`SUMMARY` 去除混入标签，原文链接仅安全 http/https 且带 `rel`，封面为内置确定性 PNG（签名与 1200x1600 尺寸校验，不含 SVG，含 legacy cover 元数据与 landmarks）；真实 Kindle 阅读器行为未验证 |
| SEC-04 | 下载不暴露存储路径、构建/下载不发送邮件自动化通过；独立日志审查未执行 | `DeliveryEpubIntegrationTest` 断言详情/下载/错误响应不含 `artifact_location`/目录/完整正文，mock `MailSender` 无交互；`DeliveryPropertiesTest`/`EpubPropertiesTest` 覆盖配置范围；`DeliveryBatchBuildService` 失败日志仅记录批次 ID/错误码/异常类型；独立日志审计与真实 SMTP 未执行 |

## 10.4 阶段 6 当前覆盖（截至 2026-12-24，不代表首版验收）

| ID | 当前状态 | 证据/阻塞 |
|---|---|---|
| AC-10 | 手动 SMTP 发送成功/明确失败/未配置/不确定状态区分自动化通过；真实 SMTP 服务商与独立日志审查未验证 | `SmtpMailSenderTest`（6 项）覆盖 UTF-8 EPUB 附件、Message-ID、未配置、头注入拒绝、附件校验、认证/拒绝/准备失败与超时/断连/未知异常分类且异常不泄露 secret；`DeliverySendIntegrationTest`（5 项）验证 `READY`→`SENDING`→`SENT`/`FAILED`/`UNCERTAIN` 与 attempt `ACCEPTED`/`REJECTED`/`UNKNOWN`、错误码映射、租约过期核对不自动重发、显式确认重发审计、活跃租约/不可发送/跨用户/CSRF 保护及响应脱敏；`DeliverySmtpDeliveryIntegrationTest`（1 项）通过本地 GreenMail 动态端口真实 SMTP sink 接收 EPUB 附件并核对 MIME/文件名/字节/Message-ID/状态；2026-12-31 真实外部 SMTP 已成功发送测试书与 19 篇真实 RSS 批次（见 §10.14），但 Kindle 19 篇批次/模板 `v6` 设备确认与独立日志审查未执行（docs/17） |
| AC-07 | 预览/快照/EPUB/显式发送与重发后端自动化通过；Quartz 自动发送、前端与实机未验证 | `DeliverySendIntegrationTest` 验证 `READY` 批次发送前复核 artifact 大小/SHA-256、篡改时 `DELIVERY_EPUB_UNAVAILABLE` 且不调用发送器、发送成功/失败/不确定回写显式状态、显式重发克隆不可变快照；`DeliverySmtpDeliveryIntegrationTest` 验证实际投递的附件内容与受控 artifact 一致；自动调度/真实 Kindle 与 UI 未验证；V-06/V-08/V-10 仍 TBD |
| SEC-01 | 发送/重发授权与用户隔离自动化通过；真实反向代理/容器未验证 | `DeliverySendIntegrationTest` 验证 `/send` 未认证 401、缺失 CSRF 403、两用户批次隔离（他人批次 404 `DELIVERY_BATCH_NOT_FOUND`）、响应不含完整 Kindle 邮箱/`recipient_hash`/正文/artifact 路径/异常内部细节；`DeliverySmtpDeliveryIntegrationTest` 响应不泄露收件邮箱与 artifact 路径 |
| SEC-04 | 发送日志/错误/响应脱敏与 SQL/租约保护自动化通过；独立日志审查未执行 | `SmtpMailSenderTest` 断言异常仅含稳定错误码且不泄露测试 secret/收件地址/正文/附件；`DeliverySendIntegrationTest` 与 `DeliverySmtpDeliveryIntegrationTest` 断言响应不含完整邮箱/`recipient_hash`/正文/artifact 路径，`delivery_attempt` 仅存 32 字节 `recipient_hash`；`DeliveryPropertiesTest` 覆盖发送租约范围校验；独立日志审计与真实 SMTP 未执行 |
| OPS-02 | 过期/缺失发送租约核对为 `UNCERTAIN` 且不自动重发自动化通过；重启恢复任务未实现 | `DeliverySendIntegrationTest` 先置 `SENDING`+过期租约，`/send` 返回 409 `DELIVERY_BATCH_SEND_UNCERTAIN`、attempt 转 `UNKNOWN`/`SMTP_RESULT_UNKNOWN`、批次转 `UNCERTAIN` 并清租约，未确认不调用发送器；显式 `confirmResend=true` 创建新审计批次且原批次保持 `UNCERTAIN`；Quartz 计划/恢复任务与真实进程重启故障注入未执行（阶段 7） |

## 10.5 阶段 7.1 当前覆盖（截至 2026-12-27，不代表首版验收）

| ID | 当前状态 | 证据/阻塞 |
|---|---|---|
| AC-11 | Quartz 持久化自动计划作业与默认关闭/可暂停后端自动化通过；真实重启/misfire 故障注入未执行 | `DeliveryQuartzSchedulingIntegrationTest`（1 项，独立嵌入式 PostgreSQL 17.12.0）验证 `delivery.automation.enabled=true` 时 `delivery-plan-job`/`delivery-plan-trigger` 写入 `quartz.qrtz_*`（durable、SIMPLE、间隔 1h、重复 -1）；`QuartzSchedulingIntegrationTest` 在默认配置下断言作业/触发器不存在；`DeliveryAutomationDefaultIntegrationTest`（1 项）验证默认关闭时不注册/不扫描；`DeliveryScheduleConfigurationTest`（2 项）与 `DeliveryAutomationPropertiesTest`（4 项）覆盖启用开关与配置范围；`DeliveryAutomationIntegrationTest`（5 项）验证到期扫描、misfire 补跑保留原窗口（`PRESERVE_PLANNED_WINDOW`/`lateSeconds`/`misfireRecovery`）、每轮每计划只推进一个窗口、游标初始化仅一次/条件更新、暂停计划跳过与多用户隔离；真实进程重启/Quartz misfire 实测、多实例集群与容器未验证（docs/17） |
| AC-07 | 自动构建与可选自动发送后端自动化通过；真实 SMTP/前端未验证 | `DeliveryAutomationIntegrationTest` 验证空窗口记录 `WINDOW_EMPTY`、批次创建/命中记录与有界构建；`DeliveryAutomationAutoSendIntegrationTest`（5 项，mock `MailSender`）验证仅显式开启自动发送时发送 `SCHEDULED/READY`（`SENT`）、`UNCERTAIN` 不自动重发、`FAILED` 不自动重试、暂停计划的 READY 批次不发送、`send-batch-size=1` 时跨用户有界发送；真实外部 SMTP/Kindle/前端与 V-06/V-07/V-08/V-10 未验证/TBD |
| AC-08 | 相同计划窗口幂等与 `V6` 迁移自动化通过 | `DeliveryAutomationIntegrationTest` 覆盖相同窗口重复扫描命中既有批次（`BATCH_EXISTING`）不重复创建；`DatabaseMigrationIntegrationTest`（9 项）断言 Flyway `1..6`、`delivery_plan` 游标列类型/可空/CHECK/部分索引及 `delivery_schedule_run` 8 列类型/长度/可空、表/列中文注释、outcome/batch CHECK、唯一键与两个 NO ACTION 外键；既有 `V4`/`V5` 断言保持通过 |
| OPS-02 | 自动发送默认关闭、暂停计划不发送且 `UNCERTAIN` 不自动重发自动化通过；恢复后暂停机制/人工核查流程由阶段 7.2 补齐自动化部分（真实恢复演练未执行） | `DeliveryAutomationDefaultIntegrationTest` 验证默认 `enabled=false`/`auto-send-enabled=false` 时无作业且无自动副作用；`DeliveryAutomationAutoSendIntegrationTest` 验证暂停计划跳过与 READY 批次不发送、`UNCERTAIN` 不重发、`FAILED` 不重试；恢复后暂停机制/`RecoveryJob`/人工核查由阶段 7.2 实现（见 10.6）；真实备份恢复演练未执行（docs/17） |
| SEC-04 | 日志脱敏与配置默认关闭自动化通过；独立日志审查未执行 | `DeliveryAutomationIntegrationTest` 捕获日志断言包含 `PRESERVE_PLANNED_WINDOW`/`misfireRecovery=true`/`lateSeconds` 且不包含收件邮箱、标题、正文、artifact 路径；`DeliveryAutomationPropertiesTest` 断言非法配置错误不泄露 secret；独立日志审查与真实 SMTP 未执行 |

## 10.6 阶段 7.2 当前覆盖（截至 2026-12-28，不代表首版验收）

| ID | 当前状态 | 证据/阻塞 |
|---|---|---|
| OPS-02 | 恢复后默认暂停自动投递、疑似备份恢复检测、人工确认核查恢复与保守核对 `UNCERTAIN` 自动化通过；真实备份/恢复演练与多卷/换 NAS 未验证 | `DeliverySafetyIntegrationTest`（1 项，嵌入式 PostgreSQL 17.12.0 + MockMvc）验证门控读取未认证 401、写端点缺 CSRF 403、初始 `INITIAL_SAFE_DEFAULT` 暂停状态、`GET` 返回当前用户各状态批次计数且响应不含邮箱、`resume` 缺 `confirmBacklogReviewed=true` 409 `DELIVERY_SAFETY_CONFIRMATION_REQUIRED`、存在 `SENDING` 409 `DELIVERY_SAFETY_SENDING_IN_PROGRESS`、成功恢复写入 `last_resumed_by_user_id` 与 `MANUAL_RESUME` 审计及全局 `UNCERTAIN`/`SENDING` 计数快照、重复恢复/暂停幂等、暂停写入 `MANUAL_PAUSE` 事件与审计及快照；`DeliverySafetyStartupIntegrationTest`（1 项，独立嵌入式 PostgreSQL 17.12.0）验证首次启动初始化令牌并写标记文件且门控为 `INITIAL_SAFE_DEFAULT`、匹配不轮换、标记文件缺失与令牌不一致均触发 `BACKUP_RESTORE_SUSPECTED` 暂停、`BACKUP_RESTORE_DETECTED` 审计（含全局 `UNCERTAIN`/`SENDING` 快照）、令牌轮换与文件重写且日志不泄露令牌；`RecoveryIntegrationTest`（2 项，独立嵌入式 PostgreSQL 17.12.0）验证跨用户过期/缺失租约 `SENDING` 核对为 `UNCERTAIN`/`SMTP_RESULT_UNKNOWN` 并清租约、有效租约保留、过期 `POLLING`/`FETCHING`/`BUILDING` 仅报告计数不改状态、`batch-size` 分批处理与后续扫描继续、`MailSender` 零交互；`DeliveryAutomationAutoSendIntegrationTest` 新增 `pausedSafetyGateBlocksScheduledWindowsBuildAndAutoSend`（暂停门控阻止自动计划窗口/构建/自动发送，不产生批次/调度记录/尝试、计划游标不推进且 `MailSender` 零交互）；`RecoveryScheduleConfigurationTest`（3 项）与 `OperationsRecoveryPropertiesTest`（3 项）、`DeliverySafetyPropertiesTest`（2 项）覆盖开关/范围/默认注册；`QuartzSchedulingIntegrationTest` 验证 `recovery-job`/`recovery-trigger` 持久化注册；`DatabaseMigrationIntegrationTest`（10 项）覆盖 `V7` 三表类型/CHECK/中文注释/NO ACTION 外键/索引与默认数据；真实进程崩溃重启、真实 `pg_dump` 恢复/换 NAS/卷权限、Quartz misfire 实测与容器未执行（docs/17） |
| AC-11 | 独立 `RecoveryJob`、启动恢复扫描与 Quartz 持久化自动化通过；真实进程中断/misfire 未执行 | `RecoveryScheduleConfigurationTest`（3 项）验证默认启用注册 `operations/recovery-job`/`operations/recovery-trigger`（固定间隔、`NEXT_WITH_REMAINING_COUNT`）、显式关闭不创建；`QuartzSchedulingIntegrationTest` 验证持久化表写入；`DeliverySafetyStartupIntegrationTest` 验证启动时先核对实例标记再执行恢复扫描且异常隔离不阻断启动；`RecoveryJob` 带 `@DisallowConcurrentExecution`；真实进程中断重启、Quartz misfire 实测与集群未验证 |
| SEC-01 | 运维 API 受认证/CSRF 保护与响应脱敏自动化通过；反向代理/容器与跨用户计数隔离未单独验证 | `DeliverySafetyIntegrationTest` 验证门控读取未认证 401、暂停/恢复/扫描写端点缺 CSRF 403、`GET` 仅返回当前用户批次状态计数且响应不含邮箱；`RecoveryIntegrationTest` 验证恢复扫描跨用户核对过期 `SENDING` 但报告仅含计数；真实浏览器/nginx/HTTPS 与两用户计数隔离未执行 |
| SEC-04 | 门控审计/恢复/标记日志脱敏与默认安全基线自动化通过；独立日志审查未执行 | `DeliverySafetyStartupIntegrationTest` 以 `CapturedOutput` 断言日志不包含数据库/文件实例令牌；`DeliverySafetyIntegrationTest` 断言审计事件仅含事件类型/操作者/原因/计数且响应不含邮箱；`RecoveryIntegrationTest` 断言报告仅含计数；`DeliverySafetyPropertiesTest`/`OperationsRecoveryPropertiesTest` 断言非法配置错误不泄露 secret；独立日志审查与真实 SMTP 未执行 |
| AC-07 | 自动投递安全门控阻止暂停期间的自动计划/构建/发送；真实 SMTP/前端未验证 | `DeliveryAutomationAutoSendIntegrationTest` 新增 `pausedSafetyGateBlocksScheduledWindowsBuildAndAutoSend`（断言暂停时无新批次、无 `delivery_schedule_run`、无发送尝试、计划游标不推进且不调用 `MailSender`）；`DeliverySafetyIntegrationTest` 验证暂停/恢复 API 状态机；真实外部 SMTP/Kindle、前端页面与 V-06/V-07/V-08/V-10 未验证/TBD |

## 11. 阶段 1/2/3 当前覆盖（截至 2026-12-18，不代表首版验收）

| ID | 当前状态 | 证据/阻塞 |
|---|---|---|
| AC-01 | 自动化部分通过；手工浏览器验证未执行 | magic link 请求/一次性消费/重放/过期/禁用用户集成测试、GreenMail 登录邮件 sink、前端登录/验证页组件测试；真实浏览器与真实 SMTP 手工验证未执行（docs/17） |
| AC-02 | 后端 API 与数据库关系自动化通过；前端 E2E/手工验证未执行 | `CatalogSubscriptionIntegrationTest`（5 项）覆盖目录浏览/搜索/游标分页、手动 URL 发现 upsert、订阅创建/启停/重命名/取消、批量逐项部分成功、状态页条目数、共享源保留与用户隔离；目录仅来自已发现来源，未接前端页面与真实公网 Feed，用户要求本阶段暂不做前端（docs/17） |
| AC-03 | RSS/Atom 解析与重复轮询幂等自动化通过；真实定时/重启验证部分阻塞 | 阶段 3 `PollingIntegrationTest`（6 项）覆盖首次入库、重复轮询不重复、条件请求/304、失败退避与单源隔离、永久失败 `/refresh` 拒绝/成功；`FeedEntryNormalizerTest`（5 项）、`RomeFeedParserTest`（5 项）覆盖去重键与条目字段；`QuartzSchedulingIntegrationTest` 验证 JDBC 持久化作业/触发器；真实公网 Feed 条件请求、进程重启故障注入未执行（docs/17） |
| AC-11 | Quartz JDBC schema 与租约恢复部分通过；重启/misfire 故障注入未执行 | `DatabaseMigrationIntegrationTest` 验证 `quartz` schema 表与注释；`QuartzSchedulingIntegrationTest` 验证作业/触发器持久化；`PollingIntegrationTest` 验证过期租约回收；未执行应用进程中断、Quartz misfire、SMTP UNCERTAIN 恢复（后续阶段）（docs/17） |
| AC-12 | 配置基线完成；运行验证阻塞 | `compose.yaml` 含 `postgres_data`/`app_data` 持久卷、db 不映射端口、app 仅内部网络、web 绑定 loopback；本机无 Docker，未执行 Compose 启动/NAS 部署记录 |
| SEC-01 | 身份、订阅、条目详情/正文重试与搜索/收藏授权自动化通过；批次/附件资源待后续阶段 | 两用户 `/auth/me`、同用户其他会话、跨用户 CSRF 令牌隔离测试；阶段 2 两用户对 catalog 搜索、订阅列表、PATCH/DELETE/status/bulk 越权返回 404 或逐项 `SUBSCRIPTION_NOT_FOUND` 的集成测试通过；阶段 4.1/4.2 `ArticleContentIntegrationTest`、`EntryLibraryIntegrationTest` 与 `FilterRuleIntegrationTest` 验证条目详情/重试 404、条目列表/收藏列表与收藏写入按用户隔离、跨用户收藏不可见条目 404 `ENTRY_NOT_FOUND`、过滤规则 CRUD/作用域/预览越权 404；batch/artifact 授权测试待阶段 5–6 |
| SEC-02 | 单元与模拟抓取自动化覆盖；真实网络/容器验证未执行 | `FeedUrlPolicyTest`、`SafeFeedFetcherTest`、`ValidatingDnsResolverTest`、`CatalogSubscriptionIntegrationTest` 覆盖 IPv4/IPv6、本机/私网/CGNAT/metadata/文档/组播/IPv4-mapped、HTTPS→HTTP 降级、私网重定向、重定向上限与连接时 DNS 二次校验；真实公网/DNS rebinding 服务器与容器出站策略未验证 |
| SEC-04 | 阶段 1/2 范围自动化覆盖并通过；未做独立日志审计 | secret `_FILE` 白名单/错误不回显、token 仅存哈希、API 不返回原始 token/secret、登录限流与统一 202 防枚举测试；发现 API 错误不返回远端响应体，日志仅记录异常类/错误码；真实日志/SMTP/浏览器验证未执行 |
| SEC-05 | 自动化测试覆盖；实机网络硬化待验证 | 统一 202 防枚举、IP/邮箱/全局限流、Cookie HttpOnly/Secure/SameSite、CSRF 同步器令牌、默认认证拦截、安全响应头与前端 token 清理测试；阶段 2 写端点均受认证与 CSRF 保护；反向代理后单 IP 限流、真实 HTTPS/浏览器行为未验证 |
| SEC-06 | Compose 配置静态检查完成；运行验证阻塞 | db/app 不映射主机端口、仅 web 绑定 `127.0.0.1`、nginx 仅暴露 `/api` 与健康端点；尚未在 Docker/反向代理环境执行 |
| OPS-04 | 自动化通过当前实现部分 | liveness 仅进程、readiness 含 db、`show-details=never`、nginx 不代理其他 Actuator；故障注入/容器健康检查运行验证未执行 |

## 10.7 阶段 7.3 当前覆盖（截至 2026-12-28，不代表首版验收）

| ID | 当前状态 | 证据/阻塞 |
|---|---|---|
| OPS-03 | 清理 dry-run 列出将删除内容、确认后执行、收藏/未完成/批次引用不误删自动化通过；真实大规模数据量与容器/磁盘压力场景未验证（受控临时文件清理于 §10.11 阶段 7.7 覆盖） | `CleanupIntegrationTest`（2 项，嵌入式 PostgreSQL 17.12.0 + MockMvc）验证未认证 401、缺 CSRF 403、dry-run 按 `batch-size=2` 列出六类候选总数/候选 UUID/截断标志且不改数据与文件、写入 `DRY_RUN` 审计（操作者为当前用户）；apply 缺失/`false` 确认返回 409 `CLEANUP_CONFIRMATION_REQUIRED` 且不改数据/不写审计；`confirmApply=true` 后按保留期删除过期登录令牌、过期/已撤销会话、已完成轮询记录，保留未到期/进行中记录；清空合格 `READY` 正文载荷并置 `UNAVAILABLE`/`CONTENT_RETENTION_EXPIRED`、清 `feed_entry.content_hash`，跳过收藏引用（B）与 `UNCERTAIN` 批次引用（D）正文；删除合格旧条目 A/F 及其同事务正文，保留收藏引用 B、终态批次快照引用 C、`UNCERTAIN` 批次引用 D、进行中正文条目 E 与未到期 G；删除终态 `SENT`/`FAILED` 批次受控目录 artifact 文件并写 `artifact_purged_at`/清 `artifact_location`，保留超批次剩余 `CANCELLED` 候选及 `UNCERTAIN`/`SENDING`/`READY`/未到期批次 artifact；验证 `totalAffected=11`/`failures=0`、响应与审计不含邮箱/正文/artifact 目录或 `.epub`、审计表写入 APPLY 记录；周期 `dryRunScheduled` 候选统计后不删除令牌/正文/条目/artifact，写系统 `SCHEDULED`/`DRY_RUN` 审计且 `actor_user_id` 为空；`CleanupQuartzSchedulingIntegrationTest`（1 项，独立嵌入式 PostgreSQL 17.12.0）验证显式启用时 `cleanup-job`/`cleanup-trigger` 持久化写入 `quartz.qrtz_*`（durable、SIMPLE、间隔 6h、重复 -1），`CleanupScheduleConfigurationTest`（2 项）与 `QuartzSchedulingIntegrationTest` 验证默认关闭不注册；`OperationsCleanupPropertiesTest`（3 项）覆盖默认值/边界/非法配置；`FilesystemEpubArtifactStoreTest` 覆盖 `deleteIfPresent` 幂等删除、缺失视为成功、越界/符号链接/目录拒绝；`DatabaseMigrationIntegrationTest` 扩展覆盖 `V8` `artifact_purged_at` 约束与 `cleanup_run` 20 列/CHECK/NO ACTION 外键/索引/中文注释；真实 NAS 磁盘压力、旧临时文件清理、真实大规模表查询计划与容器未执行（docs/17） |
| SEC-01 | 清理 API 受认证/CSRF 保护、候选与响应仅含 UUID/计数自动化通过；反向代理/容器与两用户隔离未单独验证 | `CleanupIntegrationTest` 验证两个清理端点未认证 401（`UNAUTHENTICATED`）、携带会话缺 CSRF 403（`CSRF_FAILED`）、成功路径返回 `CleanupRunReport` 仅含模式/触发/时间/批量/计数/候选 UUID，断言响应与审计不包含用户邮箱、正文文本、artifact 目录或 `.epub`；运维 API 跨用户访问未显式测试（候选本身为实例级清理，不返回对象内容）；真实浏览器/nginx/HTTPS 未验证 |
| SEC-04 | 清理响应/审计/日志脱敏自动化部分通过；独立日志审查未执行 | `CleanupIntegrationTest` 断言 dry-run/apply 响应与 `cleanup_run` 审计仅存计数/UUID/操作者 ID，不存邮箱、token、正文或 artifact 路径；`OperationsCleanupService` 日志仅记录运行 UUID、模式、触发、类别计数与异常类名；`OperationsCleanupPropertiesTest` 非法配置错误不泄露 secret；独立日志审计与真实 SMTP 未执行 |
| AC-11 | 清理周期 Quartz 作业默认关闭、显式启用持久化且只能 dry-run 自动化通过；真实 misfire/重启/多实例未执行 | `CleanupScheduleConfigurationTest` 验证默认 `enabled=false` 不注册、启用时注册持久化 `cleanup-job`/`cleanup-trigger`（`NEXT_WITH_REMAINING_COUNT`）；`CleanupQuartzSchedulingIntegrationTest` 验证 `quartz.qrtz_job_details`/`qrtz_triggers`/`qrtz_simple_triggers` 持久化；`CleanupIntegrationTest` 验证周期服务只统计不修改数据；`CleanupJob` 带 `@DisallowConcurrentExecution`；真实进程重启/Quartz misfire 实测与集群未验证 |
| AC-12 | 归档 EPUB 卷清理仅删除受控目录文件并保留非终态自动化通过；NAS 卷权限/容器未验证 | `CleanupIntegrationTest` 验证终态 artifact 删除后 `artifact_location` 为空且 `artifact_purged_at` 非空、非终态与受保护批次文件保留；`FilesystemEpubArtifactStoreTest` 验证只删除配置根目录内普通文件、拒绝符号链接/目录/越界/绝对路径；真实 Docker 卷权限与备份恢复演练未执行 |

## 10.8 阶段 7.4 当前覆盖（截至 2026-12-28，不代表首版验收）

| ID | 当前状态 | 证据/阻塞 |
|---|---|---|
| OPS-04 | 健康端点隔离与受保护运维状态摘要自动化通过；阶段 7.8 最近备份时间/过期可见性自动化通过；Actuator/Micrometer 详细指标开放、真实备份/恢复演练与真实磁盘/Quartz 故障场景未验证 | `HealthEndpointTest` 保持 liveness 仅进程、readiness 含 `readinessState`/`db`、`show-details=never`、`/actuator/env` 404；`OperationsStatusIntegrationTest` 验证 `GET /api/v1/operations/status` 未认证 401、认证后 200 只读返回 Quartz 运行与作业/触发器计数、自动开关、Feed/正文/投递/邮件/存储容量/最近备份与清理摘要，且响应不含邮箱、正文、`secret`、SMTP 主机或 artifact/备份状态文件路径；`QuartzSchedulerStatusReaderTest` 覆盖运行/最早触发与 standby/异常/空指针安全降级；阶段 7.8 见 §10.12；真实磁盘不足、卷变化、故障注入、外部备份写入流程与前端状态页面未执行 |
| AC-11 | Quartz 状态可观测（运行/作业触发器计数/最早下次触发）自动化通过；真实 misfire/重启/集群未执行 | `OperationsStatusIntegrationTest` 在嵌入式 PostgreSQL 17.12.0 验证运行中调度器 `running=true` 且默认零作业/零触发器；`QuartzSchedulerStatusReaderTest` 验证作业/触发器计数和最早 `nextFireTime`，standby/异常降级 `running=false`；真实进程重启、Quartz misfire 与多实例集群未验证（docs/17） |
| SEC-04 | 运维状态响应脱敏与 SMTP 配置布尔边界自动化通过；独立日志审查未执行 | `OperationsStatusIntegrationTest` 断言响应不含两个用户邮箱、正文文本、`secret`、artifact 目录路径或 SMTP 主机，且当前用户批次计数与另一用户隔离；`SmtpMailConfigurationStatusProviderTest` 断言主机/用户名/密码/发件地址不出现在状态对象 `toString()`，默认占位发件地址不算已配置；`QuartzSchedulerStatusReader` 日志仅记录异常类名；独立日志审查与真实 SMTP 未执行 |
| OPS-02 | 状态摘要复用安全门控与当前用户批次计数、不对 UNCERTAIN 做任何自动操作自动化通过；真实恢复演练未执行 | `OperationsStatusIntegrationTest` 验证门控状态 `autoDeliveryPaused`/`pauseReason` 与 `batchCounts`（含 `UNCERTAIN`/`SENDING`/`READY`）随持久门控返回且按当前会话用户隔离；读取状态不触发计划/构建/发送/清理；真实备份恢复与进程重启未执行 |
| AC-12 | 状态容量探测只读、不创建目录/不返回路径、失败降级自动化覆盖；容器卷权限未验证 | `OperationsStatusIntegrationTest` 断言 artifact/临时卷返回可用与总字节且响应不含 artifact 目录路径；`FileStoreStorageStatusReader` 沿不存在路径向上查询父目录、读取失败返回 `available=false`/0；真实 Docker/NAS 卷容量告警未验证 |

## 10.9 阶段 7.5 当前覆盖（截至 2026-12-29，不代表首版验收）

| ID | 当前状态 | 证据/阻塞 |
|---|---|---|
| AC-11 | 跨窗口积压超阈值挂起、保留原窗口与人工释放后逐窗口补处理自动化通过；真实长时间关机/重启/misfire 未验证 | `DeliveryBacklogIntegrationTest`（4 项，嵌入式 PostgreSQL 17.12.0 + MockMvc + mock `MailSender`）验证 5 个到期窗口超过默认阈值 3 时挂起计划（不创建批次、不写 `delivery_schedule_run`、不发送、保留原窗口）、已挂起计划被后续扫描排除且不重复挂起、释放后自动调度按原窗口逐轮逐窗口补处理（窗口起止不变，首窗创建批次、其余空窗口记录 `WINDOW_EMPTY`）；`DeliveryAutomationPropertiesTest` 验证 `max-backlog-windows` 默认 3、范围 1–365 与非法配置；`DeliveryWindowPolicyTest` 验证 `countDueWindows` 边界/时区；真实长时间关机跨多日、进程重启/Quartz misfire 与多实例集群未执行 |
| OPS-02 | 释放仅解除计划积压挂起、不解除实例级安全门控、不自动发送/重发；真实恢复演练未执行 | `DeliveryBacklogIntegrationTest` 验证人工释放后 `delivery_safety_state.auto_delivery_paused` 与 `pause_reason` 保持 `true`/`MANUAL_PAUSE`、不创建批次（`delivery_schedule_run` 为空）、`MailSender` 零交互；`DeliveryAutomationAutoSendIntegrationTest` 保留门控暂停时自动调度跳过与 `UNCERTAIN` 不自动重发保护；真实备份恢复与进程重启未执行 |
| AC-08 | 窗口游标/计划版本推进保留原窗口且不与既有自动批次唯一键冲突自动化通过；并发压力未单独执行 | `DeliveryBacklogIntegrationTest` 验证挂起期间不写 `delivery_schedule_run`/不建批次，释放后第一批次窗口起止等于挂起前原窗口，后续按日边界逐窗口推进；`DatabaseMigrationIntegrationTest` 验证 `V9` `delivery_plan` 积压状态 CHECK 与 `delivery_backlog_release` 迁移约束；既有 `DeliveryAutomationIntegrationTest` 的自动批次唯一键/空窗口记录保持通过 |
| SEC-01 | 积压状态读取与释放按当前会话用户隔离、受认证/CSRF 保护、仅改邮箱不能绕过人工确认自动化通过；反向代理/浏览器未验证 | `DeliveryBacklogIntegrationTest` 验证未认证 401、缺 CSRF 403、确认缺失/`false`/空体 409 `DELIVERY_BACKLOG_CONFIRMATION_REQUIRED` 且先于计划存在性、未配置计划 404 `DELIVERY_PLAN_NOT_FOUND`；两用户场景下 Bob 无法读取 Alice 释放状态或写 Alice 审计，Bob 确认释放幂等且不写审计；仅改邮箱保留积压挂起/释放水位 |
| SEC-04 | 积压状态/释放响应、审计与日志脱敏自动化覆盖；独立日志审查未执行 | `DeliveryBacklogIntegrationTest` 断言状态与释放响应不含用户邮箱、Kindle 邮箱或条目标题，输出日志含 `decision=BACKLOG_HOLD`/`pendingWindows`/`maxBacklogWindows`/`PRESERVE_PLANNED_WINDOW` 且不含邮箱/标题；`delivery_backlog_release` 仅保存计划版本、释放水位、到期窗口数、操作者与时间；独立日志审查与真实 SMTP 未执行 |

## 10.10 阶段 7.6 当前覆盖（截至 2026-12-29，不代表首版验收）

| ID | 当前状态 | 证据/阻塞 |
|---|---|---|
| AC-11 | 隐私删除预检只读、显式确认后清理本人数据与受控 artifact 自动化通过；真实容器/备份演练未验证 | `PrivacyDeletionIntegrationTest`（3 项，嵌入式 PostgreSQL 17.12.0 + MockMvc + 临时 artifact 目录）验证预检只读且仅返回计数、`confirmDelete` 缺失/`false` 409 `PRIVACY_DELETION_CONFIRMATION_REQUIRED`、`BUILDING`/`SENDING` 409 `PRIVACY_DELETION_IN_PROGRESS` 且数据库/文件不变、符号链接 artifact 409 `PRIVACY_DELETION_ARTIFACT_FAILED` 且数据库/文件不变、确认后清理本人数据与 artifact 并写入删除审计；真实 Docker、备份恢复与并发压力未执行 |
| OPS-02 | 拒绝条件、当前用户并发锁与删除后账号不可复用自动化通过；真实多实例并发未验证 | `PrivacyDeletionIntegrationTest` 验证 `BUILDING`/`SENDING` 拒绝且数据不变、确认删除后 `app_user` 状态为 `DISABLED` 且保留原 UUID 行及墓碑邮箱、原会话失效、原邮箱再次 magic link 统一 202 且不创建令牌/不恢复旧账号；`UserPrivacyDeletionService` 先锁计划/批次再锁 `ACTIVE` 用户行串行化同用户并发；多实例并发删除未实测 |
| SEC-01 | 认证/CSRF/用户隔离与匿名停用自动化通过；反向代理/浏览器未验证 | `PrivacyDeletionIntegrationTest` 验证未认证 401、缺 CSRF 403、删除仅影响当前用户且 Bob 的订阅/收藏/规则/计划/批次/会话保留、跨用户重发关联被解除、共享 FeedSource/FeedEntry/正文保留；`OpenApiIntegrationTest` 断言隐私端点声明 `cookieSession` 且删除端点声明必填 `X-CSRF-Token`；真实浏览器/nginx 未验证 |
| SEC-04 | 响应/日志/审计脱敏自动化通过；独立日志审查未执行 | `PrivacyDeletionIntegrationTest` 捕获日志断言不含邮箱、姓名、正文或签名值；响应结构与 `privacy_deletion_audit` 仅含计数/时间/用户 UUID，无邮箱/姓名/正文/令牌/路径；`DatabaseMigrationIntegrationTest` 断言迁移 `V10` 17 列/唯一用户/非负 CHECK/中文注释/NO ACTION 外键/索引；独立日志审查未执行 |
| OPS-03 | 删除范围、共享数据保留与脱敏审计自动化通过；备份副本清理未验证 | `PrivacyDeletionIntegrationTest` 验证仅删除当前用户过滤规则/收藏/订阅/分组/投递计划/批次/条目快照/尝试/调度记录/积压释放审计/登录令牌/会话与受控 artifact，保留共享来源/条目/正文与他人数据，并写入 `privacy_deletion_audit`；`docs/05` §6 与 `docs/13` 明确历史备份副本不随在线删除消失、需按备份轮换策略处理；真实备份副本清理未执行 |

## 10.11 阶段 7.7 当前覆盖（截至 2026-12-29，不代表首版验收）

| ID | 当前状态 | 证据/阻塞 |
|---|---|---|
| AC-12 | 受控临时文件保留期与 dry-run 只读、apply 隔离异常并保护非匹配/最新/符号链接/目录/外部文件自动化通过；真实 NAS 磁盘压力与并发写入竞争未验证 | `OperationsCleanupPropertiesTest`（3 项）验证 `temp-files` 默认 `1d`/边界/越界；`FilesystemTempFileCleanupStoreTest`（2 项，JUnit 临时目录）验证仅匹配 artifact 批次 `.tmp-*.epub` 与实例标记目录 `instance-token-*.tmp` 且 mtime 早于 cutoff、只读查询不删除、排序截断确定、候选 `toString()` 不含路径/批次 ID/文件名、候选 ID 篡改与相对路径越界拒绝、删除前重校验 mtime 与缺失幂等成功。真实长时间运行/多实例/磁盘压力与并发写入竞争未执行 |
| OPS-03 | 七类清理 dry-run 不删除、apply 逐项删除与异常隔离、防误删保护与审计计数自动化通过；真实大规模数据/容器卷验证未执行 | `CleanupIntegrationTest`（3 项，嵌入式 PostgreSQL 17.12.0 + MockMvc）新增临时文件场景验证 batch-size 截断与按 mtime 分批删除、非匹配/目录/符号链接/最新/外部文件保留、响应与审计不泄露目录/批次 ID/临时文件前缀、`cleanup_run` 新两列 dry-run=3/0 与 apply=3/2；既有用例保持 `affected <= candidates` 与 dry-run affected 恒为 0；`DatabaseMigrationIntegrationTest`（13 项）断言 V1–V11、`cleanup_run` 22 列/两新列类型与注释/三个 CHECK；真实故障注入与独立日志审查未执行 |
| SEC-01 | 清理端点认证/CSRF 保护与受控目录/符号链接防护自动化通过；反向代理/浏览器未验证 | `CleanupIntegrationTest` 验证未认证 401 与缺少/错误 CSRF 403；`FilesystemTempFileCleanupStoreTest` 验证符号链接文件、符号链接批次目录、符号链接受控目录、非 UUID 批次目录、目录与非匹配文件被跳过且不跟随；`OpenApiIntegrationTest` 断言清理端点声明会话与 `X-CSRF-Token`；真实浏览器/nginx 未验证 |
| SEC-04 | 响应/审计/日志不含路径或文件名自动化与代码检查通过；独立日志审查未执行 | `CleanupIntegrationTest` 断言临时文件清理响应与 `cleanup_run` 审计不含测试目录路径、批次 ID 或 `.tmp-`/`instance-token-` 名称片段；`FilesystemTempFileCleanupStoreTest` 断言候选 `toString()` 脱敏；`OperationsCleanupService`/适配器日志仅输出计数、类别与异常类名，不输出路径/文件名；`DatabaseMigrationIntegrationTest` 断言迁移 `V11` 表/列中文注释；独立日志审查未执行 |

## 10.12 阶段 7.8 当前覆盖（截至 2026-12-31，不代表首版验收）

| ID | 当前状态 | 证据/阻塞 |
|---|---|---|
| OPS-04 | 最近备份时间/过期可见性与缺失/非法/未来/符号链接降级自动化通过；真实外部备份脚本、真实恢复演练与时间推进未执行 | `OperationsBackupPropertiesTest`（3 项）验证 `operations.backup.status-file` 默认路径/空值/超长/空字符与 `max-age` 默认 `7d`/范围 `1h`–`365d`；`FileBackupStatusReaderTest`（4 项，JUnit 临时目录）验证单行 UTC 时间戳读取、`ageSeconds`、最大间隔边界（恰好等于不算过期、超过 1 秒即过期）、缺失不创建文件/目录、非法/空/多行/未来/超长/目录/符号链接返回不可用且过期且 `toString()` 不含路径；`OperationsStatusIntegrationTest`（共 3 项，嵌入式 PostgreSQL 17.12.0 + MockMvc + 临时状态文件）验证状态端点缺失时 `available=false`/`overdue=true` 且不创建文件、近期备份 `available=true`/`overdue=false` 且响应不含状态文件路径、超期备份 `overdue=true` 且状态文件内容未被修改；`OpenApiIntegrationTest` 断言快照与 `backup` 属性/`BackupStatusSummary` schema（8 标签/37 路径/44 操作/79 schema）一致；真实外部备份脚本原子写入、真实恢复演练、容器卷挂载与运维前端未执行 |
| SEC-04 | 备份状态读取仅脱敏时间/秒数/布尔、不返回路径或内容且只读不创建文件自动化通过；独立日志审查未执行 | `FileBackupStatusReaderTest` 断言摘要 `toString()` 不含状态文件目录或文件名、缺失时不创建路径；`OperationsStatusIntegrationTest` 断言响应不含状态文件路径与文件名且读取前后文件内容不变；`FileBackupStatusReader` 异常日志仅记录异常类名，不记录路径或文件内容；`FileBackupStatusReader` 拒绝符号链接/目录，`operations.backup.*` 仅由配置注入、不含 secret；独立日志审查与实际 `app_data` 卷权限未执行 |

## 10.13 阶段 7.9 当前覆盖（截至 2026-12-31，不代表首版验收）

| ID | 当前状态 | 证据/阻塞 |
|---|---|---|
| OPS-04 | 受会话保护的只读脱敏诊断摘要汇总应用/数据库/迁移/健康/运维状态自动化通过；真实数据库不可用、Actuator 故障注入与 ZIP 诊断包未执行 | `JdbcDatabaseStatusReaderTest`（2 项）、`FlywayMigrationStatusReaderTest`（2 项）、`ActuatorHealthStatusReaderTest`（2 项）、`OperationsDiagnosticsServiceTest`（1 项）验证版本/产品/迁移计数/探针状态码读取、各观测点独立降级与不调用聚合 `health()`；`OperationsDiagnosticsIntegrationTest`（1 项，嵌入式 PostgreSQL 17.12.0 + MockMvc）验证未认证 401、授权 200 摘要内容与不修改状态；`OpenApiIntegrationTest` 断言快照为 8 标签/38 路径/45 操作/84 schema；全量 `./mvnw -B clean verify` 通过 324 项；真实 DB/Actuator 故障注入、ZIP 诊断包下载、错误码样例、配置存在性布尔导出与运维前端未实现或未执行 |
| AC-11 | 诊断摘要仅读取 liveness/readiness 探针状态码与既有 Quartz 等运维状态摘要，不读取聚合健康避免触发邮件健康检查自动化通过；真实 misfire/重启/集群未执行 | `ActuatorHealthStatusReaderTest` 验证仅读取两项探针状态码、不调用聚合健康 `health()`、失败降级 `UNKNOWN`；`OperationsDiagnosticsIntegrationTest` 验证响应 `health` 仅含 `livenessStatus`/`readinessStatus`；`OperationsDiagnosticsServiceTest` 验证既有 `OperationsStatus` 读取失败隔离为 `null`；真实 Quartz 调度器故障、进程重启与多实例集群未验证 |
| SEC-04 | 诊断摘要认证保护、脱敏输出与异常隔离自动化通过；独立日志审查未执行 | `OperationsDiagnosticsIntegrationTest` 断言未认证 401、响应不含邮箱、正文、token、凭据、JDBC URL/用户名/密码、迁移脚本路径或异常消息；`JdbcDatabaseStatusReaderTest`/`FlywayMigrationStatusReaderTest`/`ActuatorHealthStatusReaderTest`/`OperationsDiagnosticsServiceTest` 验证失败仅记录异常类名并降级为安全默认值；`OpenApiIntegrationTest` 断言诊断端点声明 `cookieSession` 且写操作仍要求 CSRF；真实数据库不可用/Actuator 故障注入、独立日志审查、容器与反向代理未验证 |

## 10.14 2026-12-31 真实 RSS 全链路、响应字符集与模板 `v6` 覆盖（不代表首版验收）

| ID | 当前状态 | 证据/阻塞 |
|---|---|---|
| AC-03 | 真实 `https://www.tmtpost.com/rss.xml` 单次轮询入库与字符集修复通过；条件请求/重启故障注入未执行 | `SafeFeedFetcherTest`（7 项）与 `RomeFeedParserTest`（6 项）覆盖响应 `Content-Type` 保留/规范化 `charset`（`text/xml;charset=UTF-8`/`text/html; charset=gbk`）及中文 RSS 解析；真实轮询 `SUCCESS`/HTTP 200、`entriesSeen=19`、`entriesInserted=19`；真实公网 304/ETag 与进程重启/Quartz misfire 未验证 |
| AC-04 | 真实 RSS 19 篇正文抓取与净化 `READY=19` 通过；前端与恶意压力样本未验证 | 临时验证类（已删除）复用真实 `SafeArticleFetcher`/`ReadabilityArticleExtractor`，19 篇正文全部 `READY`；前端未接入，真实 HTTP 客户端异常/重定向与超大恶意页面未执行 |
| SEC-02 | tmtpost 真实 Feed/文章抓取通过；其他真实网络边界未验证 | 真实抓取复用既有 SSRF/重定向/超时/响应体限制；真实 DNS rebinding/跨域重定向服务器与容器出站策略仍未验证 |
| AC-09 | 自动化与真实 19 篇 `v5` EPUBCheck 复检暴露 2 个 `RSC-005`，模板 `v6` 修复通过自动化/EPUBCheck 测试；真实 `v6` 重生成与 Kindle 设备确认未执行 | `DefaultEpubGeneratorTest`（5 项）断言模板 `v6` 并覆盖 `ul`/`ol` 非法直接子元素归并；`EpubCheckValidationTest` 覆盖非法列表输入且 EPUBCheck `5.4.0` 为 0 fatal/error/warning；真实 `v5` EPUB `chapter-0012.xhtml`/`chapter-0016.xhtml` 报 2 个 `RSC-005`，修复后尚未重新生成/发送该真实批次；全量 `./mvnw -B clean verify` 通过 327 项（2026-12-31T23:13:07+08:00） |
| AC-10 | 手动真实 SMTP 发送 `SENT`/`ACCEPTED` 通过；长期服务商行为、独立日志审查未验证 | 真实 19 篇 `v5` 批次发送记录 `SEND_BATCH_STATUS=SENT`、`SEND_ATTEMPT_STATUS=ACCEPTED`、Message-ID `<1838057990.2.1798729751365@mac>`；SMTP 接受不等同于 Kindle 设备收到，设备接收/阅读未确认；自动化仍覆盖 mock/GreenMail 失败/不确定分类 |
| SEC-03 | EPUB 输出净化与 `v6` 列表规范化自动化通过；Kindle 渲染未验证 | `EpubCheckValidationTest` 与 `DefaultEpubGeneratorTest` 验证非法列表归并、脚本/事件/远程资源移除；真实 `v5` 19 篇在 EPUBCheck 发现列表结构错误，`v6` 修复后尚未设备验证；真实 Kindle 渲染未验证 |
| SEC-04 | 真实发送日志脱敏检查未发现 secret，独立日志审查仍未执行 | 真实链路临时日志已检查无 secret/异常泄露（唯一 WARN 为 Flyway schema 已存在），临时类与日志已清理；未执行独立日志审计，真实 `v5` 19 篇批次响应/日志未做独立第三方审查 |

## 10.15 2027-01-01 正文图片抓取、图片快照与模板 `v7` 覆盖（不代表首版验收）

| ID | 当前状态 | 证据/阻塞 |
|---|---|---|
| AC-04 | 正文图片受限抓取、校验、重编码、持久化与失败隔离自动化通过；真实公网图片抓取与 Kindle 实机显示已确认 | `SafeArticleImageFetcherTest`（3 项）验证 JPEG/PNG 重编码、内容哈希、MIME/实际格式不符、畸形/空字节、超字节/超像素、禁用开关、SSRF 与非法 URL；`ContentFetchPropertiesTest`（2 项）验证图片配置默认值/边界/非法组合；`ArticleContentIntegrationTest`（7 项）验证 `article_image` 持久化、重试清除、单篇数量/总字节上限及单张失败仍 `READY`；2027-01-01 真实 `v7` 批次因源站 RSS 当时为空 `channel`，使用同源首页 19 篇真实文章链接抓取，正文 `READY=19`、`article_image` 48 张（45 JPEG/3 PNG、16 篇含图、6,168,096 字节）；2027-01-01 用户目标 Kindle 实机确认图片正常加载、清晰度可以、排版正常 |
| AC-09 | 模板 `v7` 图片按哈希去重、manifest 登记、URL 精确映射、缺失占位、哈希/MIME 冲突失败与 EPUBCheck 通过；真实 `v7` 批次已生成/发送并经 Kindle 实机确认 | `DefaultEpubGeneratorTest`（6 项）断言模板 `v7` 与图片资源/mapping/确定性字节；`EpubCheckValidationTest` 使用真实 PNG 内嵌通过 EPUBCheck `5.4.0`（0 fatal/error/warning）；`DeliveryBatchIntegrationTest`（5 项）验证批次图片快照不可变、源图片删除后仍可生成 `v7` EPUB；真实批次 `959d25f0-de41-43e0-9d98-1c7013da3266` 生成 `open-kindle-rss-2026-12-31-959d25f0.epub`（5,434,703 字节、模板 `v7`、ZIP 71 项、19 章、45 个去重图片文件），EPUBCheck `5.4.0` 0 fatal/error/warning；2027-01-01 用户目标 Kindle 实机确认图片正常加载、清晰度可以、排版正常 |
| SEC-02 | 图片抓取复用 SSRF/重定向/超时/响应体限制并仅接受 JPEG/PNG、拒绝超像素/畸形图片自动化通过；真实恶意图片/网络边界未验证 | `SafeArticleImageFetcher` 委托 `FeedFetcher`/`SafeFeedFetcher`，单张失败返回空不影响正文；`SafeArticleImageFetcherTest` 覆盖 SSRF 拦截与非法 URL；真实公网 tmtpost 图片抓取已执行（48 张通过校验并重编码）；真实 DNS rebinding/恶意超大图片/解码炸弹与容器出站策略未执行 |
| SEC-03 | EPUB 拒绝脚本/远程资源/SVG 与未登记或越界图片引用，正文图片经重编码去除元数据自动化通过；真实 `v7` 目标 Kindle 渲染已确认正常 | `EpubValidator`/`DefaultEpubGenerator` 校验 manifest 图片 MIME、所有 `EPUB/images/*` 登记、XHTML `<img>` 仅本地有效路径、哈希与 MIME 冲突失败；`DefaultEpubGeneratorTest`/`EpubCheckValidationTest` 及真实 `v7` 批次 EPUBCheck `5.4.0` 通过；2027-01-01 用户目标 Kindle 实机确认图片加载、清晰度与排版正常 |
| OPS-03 | 正文保留期清理、条目删除与手动重试同步清理 `article_image` 自动化通过；真实清理部署未执行 | `CleanupIntegrationTest`（3 项）断言超期正文清理与旧条目删除删除 `article_image`，收藏/批次引用仍受保护；`ArticleContentIntegrationTest` 验证手动重试清空图片；真实 NAS 数据量与磁盘压力未执行 |
| OPS-02 | 用户隐私删除清理本人批次图片快照并保留共享源图片与他批次快照自动化通过；真实部署未执行 | `PrivacyDeletionIntegrationTest`（3 项）断言 `delivery_batch_item_image` 随本人投递数据先于条目删除、`article_image` 与其他用户/批次图片保留；真实进程并发删除与备份副本清理未执行 |
| AC-10 | 重发克隆图片快照自动化通过；真实 `v7` 批次已通过 SMTP 发送并被接受，目标 Kindle 已确认图片加载与排版正常 | `DeliverySendIntegrationTest`（5 项）验证显式重发克隆原批次图片快照并归属新批次；真实 `v7` 批次发送 `SENT`/`ACCEPTED`、Message-ID `<769463695.2.1798775071371@mac>`；2027-01-01 用户目标 Kindle 实机确认图片正常加载、清晰度可以、排版正常 |

## 10.16 2027-01-01 前端单页 SPA 覆盖（不代表首版验收）

| ID | 当前状态 | 证据/阻塞 |
|---|---|---|
| AC-01 | 既有 magic link 登录/验证页行为保留且样式改造；组件测试通过，真实浏览器与真实登录邮箱未验证 | `npm run test` 7 个文件 20 项通过，其中 `App.test.tsx` 4 项覆盖未登录重定向 `/login`、登录请求 202 防枚举确认、429 `Retry-After` 提示、验证页 `StrictMode` 下只提交一次 token 并清理地址栏参数；`api/client.test.ts` 5 项覆盖请求头/CSRF、错误包络/`Retry-After`、204、401 会话过期事件、网络错误；未执行真实浏览器 E2E、真实登录邮箱/SMTP 与真实后端联调 |
| AC-02 | 前端订阅管理/发现 Feed 页面接入既有 API 并有组件测试；未实现批量订阅 UI，真实后端/浏览器未验证 | `SubscriptionsPage.test.tsx` 2 项覆盖订阅列表与条目数、启停 `PATCH` 携带 `X-CSRF-Token`、发现 Feed 模态框调用 `POST /api/v1/catalog/discover` 并订阅来源（`POST /api/v1/subscriptions`）；页面支持刷新/删除单个订阅，但组件测试未覆盖全部操作；批量订阅 UI 未接入（后端 API 已存在）；真实后端/浏览器 E2E 未执行 |
| AC-04 | 文章库列表/详情抽屉/正文重试页面接入并有组件测试；真实后端/浏览器未验证 | `LibraryPage.test.tsx` 1 项覆盖加载列表与摘要、收藏 `PUT` 携带 CSRF、打开详情抽屉请求 `GET /api/v1/entries/{id}` 并展示正文纯文本；正文重试按钮与状态展示已实现但组件测试未覆盖；未执行真实浏览器手工验收 |
| AC-05 | 收藏/搜索/筛选页面前端接入，收藏组件测试通过；真实后端与数据规模未验证 | 收藏切换 `PUT` 携带 CSRF 并在 `LibraryPage.test.tsx` 断言；搜索/来源/时间/收藏筛选与收藏视图已实现；未对搜索/筛选交互编写组件测试，真实数据规模查询计划与浏览器 E2E 未执行 |
| AC-06 | 规则页新建/预览/启停/删除接入并有组件测试；真实后端语义一致性由后端测试覆盖，浏览器 E2E 未验证 | `RulesPage.test.tsx` 2 项覆盖全局规则 `POST /api/v1/filter-rules` 提交 `subscriptionId: null` 与 CSRF、规则预览 `POST /api/v1/filter-rules/preview` 提交 `{ limit: 30 }` 并展示命中、启停 `PATCH`、删除 204 与 CSRF；前端类型不包含 `REGEX`；真实投递候选一致性由后端集成测试覆盖，真实浏览器 E2E 未执行 |
| AC-07 / AC-10 | 投递计划、批次、重发确认与受保护下载页面前端接入并有组件测试；真实 SMTP/Kindle 与浏览器 E2E 未验证 | `DeliveryPage.test.tsx` 3 项覆盖保存计划强制重新输入完整 Kindle 邮箱并提交完整字段（`PUT /api/v1/delivery-plan`）、已发送批次重发必须勾选确认并提交 `{ confirmResend: true }`、批次详情受保护 EPUB 下载（`GET .../download` + blob 文件名）；创建/取消/预览/发送等操作已实现但未逐项组件测试；真实 SMTP/Kindle 结果见 §10.15，真实后端/浏览器 E2E 未执行 |
| AC-11 / OPS-02 / OPS-03 / OPS-04 | 系统设置页运维状态/安全门控/恢复扫描/清理/隐私删除接入并有组件测试；真实后端/浏览器与部署演练未执行 | `SettingsPage.test.tsx` 3 项覆盖运维状态与诊断摘要展示、暂停自动投递、确认核查后恢复（勾选门控后提交 `{ confirmBacklogReviewed: true }`）、恢复扫描、清理必须先 dry-run 再勾选确认提交 `{ confirmApply: true }`、隐私删除勾选确认提交 `{ confirmDelete: true }` 并在报告后返回登录；积压释放操作已实现但组件测试未单独覆盖；真实备份恢复、真实清理部署、真实后端/浏览器联调未执行 |
| SEC-04 | 前端不输出密钥/路径/完整 Kindle 邮箱（仅展示脱敏值，编辑计划必须重输完整邮箱）组件测试通过；侧栏保留既有展示当前登录用户邮箱行为待确认 | `DeliveryPage.test.tsx` 断言计划编辑时邮箱输入框为空且空值校验失败，并断言完整提交体仅在保存请求中；页面仅展示 API 返回的脱敏 `kindleEmailMasked`，不展示 artifact 路径或密钥；`AppLayout` 沿用既有展示当前登录用户邮箱行为（与 `docs/design-preview.html` 示例一致），本次未改为脱敏，如需隐藏需用户确认；未执行真实日志/浏览器审查 |
| SEC-05 | 前端写操作沿用会话 Cookie 与 `X-CSRF-Token`，401 会话过期跳转登录组件测试通过；真实反向代理/浏览器未验证 | `api/client.test.ts` 覆盖 401 `UNAUTHENTICATED` 触发会话过期事件；页面组件测试断言收藏 `PUT`、订阅 `PATCH/POST`、计划 `PUT`、规则 `POST`/删除、发送/清理/隐私删除等写操作携带 `X-CSRF-Token`；真实 Cookie/CSRF 与 nginx HTTPS 未验证 |
| SEC-01 | 前端隐藏不作为权限边界，所有授权仍由后端执行；组件测试仅 mock `fetch`，真实跨用户隔离由后端集成测试覆盖 | 前端不实现权限判断，API 401/403/404 统一由 `api/client.ts` 错误包络与 UI 提示处理；mock 组件测试不验证跨用户隔离，真实后端/浏览器跨用户场景未执行 |
| 阻塞 | 本机无 Docker，真实浏览器 E2E、响应式/无障碍手工验收、真实后端联调与容器部署未执行；构建存在 chunk 体积警告（JS 约 900.87 kB）；`docs/design-preview.html` 为未跟踪文件待确认 | `npm run lint` 0 错误 0 警告、`npm run test` 7 文件 20 项通过、`npm run build` 成功、`npm run format:check` 通过；完整命令输出与遗留说明见 `docs/17` 对应变更记录 |
