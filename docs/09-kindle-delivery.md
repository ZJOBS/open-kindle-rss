# 09 — Kindle 邮件投递

## 1. 概念和配置边界

- **SMTP 发件配置：** 邮件服务主机、端口、TLS 模式、认证用户名和 secret，属于实例级运维设置。
- **Kindle 收件地址：** 用户在其 Amazon/Kindle 账户取得的 Send-to-Kindle 邮箱，属于 DeliveryPlan 用户配置。
- **允许发件人：** Kindle 账户需接受/允许该发件地址；由用户在外部账户完成。

SMTP 凭据不等于 Kindle 密码。部署界面只提示配置状态，不读取或回显 secret。SMTP 主机/端口/TLS/认证方式由用户选择的邮件服务商决定。

## 2. 投递前置条件

1. 已配置并验证 SMTP 发件设置。
2. 用户提供合法 Kindle 收件邮箱；格式验证仅作第一步，邮箱存在性不可由系统确认。
3. 用户确认已在 Kindle 账户允许当前发件人。
4. DeliveryBatch 已 READY，有可下载 EPUB、哈希和附件大小记录。
5. 目标收件地址、附件扩展名、MIME 类型和内容大小通过检查。

首次配置使用显式测试邮件或用户触发的单批次验证。不要在配置未完成或批次候选为空时自动发信。

## 3. SMTP 发送流程

~~~text
READY batch → 记录 DeliveryAttempt(CREATED)
→ 数据库提交 SENDING/租约
→ 事务外 SMTP 提交 (UTF-8 subject/body + EPUB attachment)
→ 收到明确接收响应：ACCEPTED / batch SENT
→ 明确拒绝：REJECTED / batch FAILED
→ 超时或连接中断，无法判断是否接收：UNKNOWN / batch UNCERTAIN
~~~

邮件正文只需说明批次日期/名称、条目数和必要帮助信息；不要塞入整篇正文。主题和模板可配置/本地化。Message-ID 和脱敏错误信息写入 delivery_attempt；不得记录密码、完整 SMTP 会话或全文附件内容。

### 阶段 6 后端实现语义（本项目候选，非原版事实）

- **显式触发与租约**：`POST /api/v1/delivery/batches/{id}/send` 仅允许当前用户 `READY` 批次在行锁事务内进入 `SENDING`；同一事务登记 `delivery_attempt`（`CREATED→SENDING`、递增 `attempt_no`、写入规范化 Kindle 邮箱 UTF-8 的 SHA-256 `recipient_hash`）并写入批次发送租约（复用 `lease_owner`/`lease_until`，时长 `delivery.send-lease-duration`，默认 2m、范围 10s–1h），事务提交后执行校验与 SMTP。活跃发送租约下重复请求返回 409 `DELIVERY_BATCH_SEND_IN_PROGRESS`。
- **附件校验**：调用 SMTP 前要求批次 EPUB 文件名非空、哈希为 32 字节、大小 > 0 且 `artifact_location` 非空；从受控 artifact 目录读取后再次校验实际字节数等于记录大小且 SHA-256 一致。缺失、不可读、大小/哈希不符或附件元数据非法（文件名/控制字符/MIME/空字节/非 `.epub`）时尝试写 `REJECTED`、批次写 `FAILED`（`DELIVERY_EPUB_UNAVAILABLE`），不调用 `MailSender`。
- **邮件格式**：`SmtpMailSender` 使用 `MimeMessageHelper` 以 UTF-8 纯文本正文与 MIME 附件打包；主题 `"Open Kindle RSS delivery <YYYY-MM-DD> (<n> item|items)"`，日期为批次 `windowEnd` 在批次时区的本地日历日；正文仅含日期、批次 ID、条目数、时区与帮助提示，不包含标题/摘要/正文；附件 MIME `application/epub+zip`、文件名来自批次安全文件名。发件地址使用实例配置 `app.mail-from-address`，收件地址使用计划中的规范化 Kindle 邮箱。
- **结果分类**：SMTP 成功（`MailSender.send` 正常返回）才写尝试 `ACCEPTED`、批次 `SENT`、`sent_at` 并清空错误码/租约，同时记录可选 `smtp_message_id`（非控制字符、去首尾空白、≤998，否则忽略）；认证失败/明确拒绝或附件邮件拒绝为 `REJECTED` + 批次 `FAILED`（`MAIL_SEND_REJECTED`）；SMTP 未配置、发件人或收件地址缺失/空白主机为 `MAIL_NOT_CONFIGURED`；邮件准备/解析/头字段非法为 `MAIL_SEND_FAILED`；认证/明确拒绝/准备失败均属明确未接受，记尝试 `REJECTED` + 批次 `FAILED`。超时、连接中断、IO/未知运行时异常或无法归类为 `MailDeliveryException` 时记尝试 `UNKNOWN` + 批次 `UNCERTAIN`（`MAIL_SEND_UNCERTAIN` 或 `SMTP_RESULT_UNKNOWN`），不自动重发。适配器异常消息仅保留稳定错误码，`MailMessage`/`MailAttachment` 的 `toString()` 不输出完整收件地址、正文或附件字节。
- **失败/不确定后的保护**：进行中的发送持有有效租约时不允许并发发送；租约已过期或缺失的 `SENDING` 批次在下次发送请求时事务内核对，将当前 `SENDING` 尝试转 `UNKNOWN`（`SMTP_RESULT_UNKNOWN`）、批次转 `UNCERTAIN` 并清租约，返回 409 `DELIVERY_BATCH_SEND_UNCERTAIN`，不自动重发。SMTP `ACCEPTED` 仅表示服务器接受，不代表 Kindle 设备已收到或阅读。
- **显式重发审计**：`SENT`/`FAILED`/`UNCERTAIN` 批次禁止隐式重发，必须 `{"confirmResend":true}`；服务先确认投递计划仍存在，再克隆原不可变条目快照创建新的 `MANUAL`/`PLANNED` 批次（新 `trigger_request_id`、`resent_from_batch_id` 指向原批次，保留窗口/时区/计划版本），同步构建并发送；成功发送/发送后明确失败或不确定返回 201 新批次详情，构建失败返回 201 新批次 `FAILED`（无 attempt），原批次状态不变。每次确认调用都会创建新审计批次，不要求 `Idempotency-Key`。
- **脱敏**：API、错误与日志不包含完整 Kindle 邮箱、`recipient_hash`、邮件正文/标题快照、附件字节、内部 artifact 路径或 SMTP secret；响应中的尝试记录只含 `id/attemptNo/status/startedAt/finishedAt/smtpMessageId/errorCode/sanitizedDetail`。发送/构建日志仅记录批次 ID、尝试 ID、结果状态与稳定错误码。
- **尚未实现/未验证**：尚无自动重试策略；阶段 7.1 自动计划调度默认关闭，仅在显式 `delivery.automation.enabled=true` 且 `auto-send-enabled=true` 时对计划仍启用的 `SCHEDULED/READY` 批次调用既有发送服务，`UNCERTAIN` 与终态批次不自动重发；自动化测试使用本地 GreenMail SMTP sink 与 mock `MailSender`。2026-12-31 已通过真实外部 SMTP 成功发送多封测试 EPUB 与 19 篇真实 RSS 批次，并在目标 Kindle 上获得 v1–v4 接收/可重排及 v5 封面可见反馈；2027-01-01 真实 19 篇含图片 `v7` 批次已发送，用户实机确认图片正常加载、清晰度可以、排版正常；真实 19 篇 `v5` 批次与修复后的 `v6` 设备确认仍待完成；真实 SMTP 长期/异常场景、TLS/认证细节、独立日志审查与原版 V-10 重发/重试语义仍 TBD/未验证。

## 4. 重试和重复投递

- SMTP 明确拒绝且确认未接收，可按退避策略重试；超时/连接断开且接收结果不明则设为 UNKNOWN/UNCERTAIN，不自动盲目重复。
- 用户可查看原批次和最近 attempt。手动重发需再次确认会造成 Kindle 重复书籍，并生成新的 attempt/显式重发事件；不得把原批次伪装成从未发送。阶段 6 通过创建带 `resent_from_batch_id` 的新批次及新 attempt 实现审计隔离，原批次状态与尝试保持不变。
- 同一自动时间窗口创建批次具有数据库唯一键。调度重复触发只返回既有批次状态。
- 多个收件人是否支持、部分成功策略、自动重试次数和窗口、邮件归档策略均 TBD；首版按单收件人建模。

## 5. 文件和容量

- ZIP/EPUB 在发送前校验哈希和大小；避免将整个大文件重复载入内存，优先流式 MIME 附件发送。阶段 6 发送前按记录复核大小与 SHA-256，并限制读取上限沿用 `delivery.max-epub-bytes`；当前实现通过 `MailAttachment` 防御性字节拷贝与 `ByteArrayResource` 组装 MIME，未声称大文件流式内存优化，真实大附件内存需后续验证/优化。
- SMTP 提供商会对附件 MIME 编码产生额外开销；可配置最大原始 EPUB 字节数并留安全裕量。
- 超限时批次保持 READY 或进入明确的 DELIVERY_TOO_LARGE 失败，不自动裁切内容。阶段 6 已构建产物在发送前若元数据缺失、大小与记录不符或哈希不匹配，记 `DELIVERY_EPUB_UNAVAILABLE` 失败；后续可按体积拆书，但要单独实现并可审计。
- SMTP 客户端的 message timeout、连接 timeout、TLS 证书校验、重试和并发需有配置及诊断。当前配置为 `SMTP_CONNECTION_TIMEOUT_MS`/`SMTP_TIMEOUT_MS`/`SMTP_WRITE_TIMEOUT_MS`（默认均 5000ms）；自动重试与并发控制未实现。

## 6. 邮件安全

- 认证 secret 从容器 secret 文件或环境变量注入，严禁进入 Git、日志、健康端点或普通 API。当前 `SMTP_PASSWORD`/`SMTP_PASSWORD_FILE` 二选一，文件仅读取非空 ≤64 KiB UTF-8 普通文件并拒绝 `change-me`，错误只指出变量名。
- 使用 STARTTLS/SMTPS 按服务商设置，证书链校验开启；不允许无认证开放 relay 作为默认。当前默认 `SMTP_STARTTLS=true`、`SMTP_AUTH=false`、端口 587；生产需按服务商配置认证与 TLS。
- 防止标题/地址头注入；用户字段经邮箱 parser 校验，拒绝 CR/LF。`SmtpMailSender` 发送前拒绝发件/收件/主题中的 CR/LF/ISO 控制字符与超长头字段，`MailAttachment` 拒绝路径分隔符/控制字符/空字节与不安全 MIME。
- 日志对收件人做哈希或部分遮蔽；邮件正文、附件内容不进入日志。阶段 6 尝试记录只保存 `recipient_hash`，日志/错误/响应不输出完整邮箱、secret、正文或附件。
- SMTP 凭据轮换时，旧凭据失效过程由服务商控制；应用启动可做非破坏性的连通性检查。当前未实现启动连通性检查。

## 7. 可观测性与用户反馈

展示：当前配置是否已填写（不展示值）、最近连接检查时间、最近投递时间、批次状态、条目数、大小、attempt 次数、错误类别和可操作建议。应用只能确认 SMTP 接收，不应标为“Kindle 已阅读/已送达设备”。

## 8. 实机验证清单

- 配置允许发件人后，从目标 SMTP 向 Kindle 邮箱发 EPUB。
- 检查目标邮件/设备端转换结果、中文、图片、长文、链接和目录。
- 通过无效凭据、明确 SMTP 拒绝、网络超时模拟确认失败状态。
- 记录 Kindle 收件限制、最大附件大小和处理时长；此数据可能随服务变化，应在实施时按实际账户验证。
- 最终结论分为“SMTP 已接受”和“设备端已验证”两级，避免混淆。2026-12-31 真实 RSS 19 篇批次已记录 SMTP `ACCEPTED`；测试书已有 v4 可重排、v5 封面可见的设备反馈；2027-01-01 真实 `v7` 含图片 19 篇批次已由用户目标 Kindle 实机确认图片正常加载、清晰度可以、排版正常，但 v5/v6 设备确认仍待完成，记录见 docs/17。
