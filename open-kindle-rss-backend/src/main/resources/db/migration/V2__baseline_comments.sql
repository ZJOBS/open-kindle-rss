-- Phase 1 baseline comments for open-kindle-rss.
-- Adds database comments for the app schema, baseline tables, and columns.
-- V1__baseline.sql is left unchanged so existing Flyway checksums remain valid.

COMMENT ON SCHEMA app IS 'Open Kindle RSS 业务数据 schema；Quartz 表使用独立 schema。';

-- 用户与登录
COMMENT ON TABLE app.app_user IS '应用用户账户；邮箱以规范化形式唯一存储。';
COMMENT ON COLUMN app.app_user.id IS '用户主键（UUID）。';
COMMENT ON COLUMN app.app_user.email_normalized IS '应用规范化后的邮箱（去除首尾空白、域名小写，保留本地部分的点和 + 标签），全局唯一。';
COMMENT ON COLUMN app.app_user.display_name IS '用户展示名称，可空，最长 200 字符。';
COMMENT ON COLUMN app.app_user.status IS '账户状态：ACTIVE 可登录、INVITED 已邀请未激活、DISABLED 已禁用。';
COMMENT ON COLUMN app.app_user.created_at IS '创建时间（UTC timestamptz）。';
COMMENT ON COLUMN app.app_user.updated_at IS '最近更新时间（UTC timestamptz）。';

COMMENT ON TABLE app.login_token IS '一次性 magic link 登录令牌；只保存 token 的 SHA-256 哈希，不保存原始 token。';
COMMENT ON COLUMN app.login_token.id IS '登录令牌主键（UUID）。';
COMMENT ON COLUMN app.login_token.user_id IS '所属用户 ID，外键引用 app.app_user(id)。';
COMMENT ON COLUMN app.login_token.token_hash IS '原始登录 token 的 SHA-256 哈希，唯一；原始 token 仅出现在邮件链接中。';
COMMENT ON COLUMN app.login_token.expires_at IS '登录令牌过期时间（UTC timestamptz）。';
COMMENT ON COLUMN app.login_token.consumed_at IS '登录令牌消费时间（UTC timestamptz）；为空表示尚未使用，写入后不可再次使用。';
COMMENT ON COLUMN app.login_token.created_at IS '登录令牌创建时间（UTC timestamptz）。';
COMMENT ON COLUMN app.login_token.request_ip_hash IS '发起登录请求的客户端 IP 的 SHA-256 哈希，可空。';
COMMENT ON COLUMN app.login_token.delivery_status IS '邮件投递状态：PENDING 待发送、SENDING 发送中、ACCEPTED 已接受、FAILED 失败、UNCERTAIN 结果不确定。';

COMMENT ON TABLE app.user_session IS '用户登录会话；只保存会话令牌哈希，支持过期与撤销。';
COMMENT ON COLUMN app.user_session.id IS '会话主键（UUID）。';
COMMENT ON COLUMN app.user_session.user_id IS '所属用户 ID，外键引用 app.app_user(id)。';
COMMENT ON COLUMN app.user_session.session_hash IS '会话令牌的 SHA-256 哈希，唯一；原始会话令牌不落库。';
COMMENT ON COLUMN app.user_session.created_at IS '会话创建时间（UTC timestamptz）。';
COMMENT ON COLUMN app.user_session.expires_at IS '会话过期时间（UTC timestamptz）。';
COMMENT ON COLUMN app.user_session.last_seen_at IS '会话最近活跃时间（UTC timestamptz）。';
COMMENT ON COLUMN app.user_session.revoked_at IS '会话撤销时间（UTC timestamptz）；为空表示未撤销。';

-- 订阅与源
COMMENT ON TABLE app.user_feed_group IS '用户自定义订阅分组。';
COMMENT ON COLUMN app.user_feed_group.id IS '分组主键（UUID）。';
COMMENT ON COLUMN app.user_feed_group.user_id IS '所属用户 ID，外键引用 app.app_user(id)。';
COMMENT ON COLUMN app.user_feed_group.name IS '分组名称，非空，最长 200 字符。';
COMMENT ON COLUMN app.user_feed_group.position IS '分组展示顺序，非负整数。';
COMMENT ON COLUMN app.user_feed_group.created_at IS '创建时间（UTC timestamptz）。';
COMMENT ON COLUMN app.user_feed_group.updated_at IS '最近更新时间（UTC timestamptz）。';

COMMENT ON TABLE app.feed_source IS '共享 RSS/Atom 源定义及轮询调度状态。';
COMMENT ON COLUMN app.feed_source.id IS '源主键（UUID）。';
COMMENT ON COLUMN app.feed_source.feed_url IS '源订阅地址（Feed URL），全局唯一且非空。';
COMMENT ON COLUMN app.feed_source.site_url IS '源站点主页地址，可空。';
COMMENT ON COLUMN app.feed_source.title IS '源标题，可空。';
COMMENT ON COLUMN app.feed_source.description IS '源描述，可空。';
COMMENT ON COLUMN app.feed_source.language IS '源声明的语言代码，可空。';
COMMENT ON COLUMN app.feed_source.status IS '源状态：ACTIVE 启用、DISABLED 禁用、INVALID 无效。';
COMMENT ON COLUMN app.feed_source.poll_status IS '轮询状态：IDLE 空闲、POLLING 轮询中、RETRY_WAIT 等待重试。';
COMMENT ON COLUMN app.feed_source.etag IS '上次响应 ETag，用于条件请求，可空。';
COMMENT ON COLUMN app.feed_source.last_modified IS '上次响应 Last-Modified，用于条件请求，可空。';
COMMENT ON COLUMN app.feed_source.last_polled_at IS '最近一次轮询时间（UTC timestamptz），可空。';
COMMENT ON COLUMN app.feed_source.next_poll_at IS '下次计划轮询时间（UTC timestamptz），可空。';
COMMENT ON COLUMN app.feed_source.failure_count IS '连续轮询失败次数，非负整数。';
COMMENT ON COLUMN app.feed_source.lease_owner IS '当前轮询租约持有者标识，可空。';
COMMENT ON COLUMN app.feed_source.lease_until IS '轮询租约到期时间（UTC timestamptz），可空。';
COMMENT ON COLUMN app.feed_source.last_error_code IS '最近一次轮询失败的错误码，可空，不含敏感信息。';
COMMENT ON COLUMN app.feed_source.created_at IS '创建时间（UTC timestamptz）。';
COMMENT ON COLUMN app.feed_source.updated_at IS '最近更新时间（UTC timestamptz）。';

COMMENT ON TABLE app.subscription IS '用户对源订阅的关系。';
COMMENT ON COLUMN app.subscription.id IS '订阅主键（UUID）。';
COMMENT ON COLUMN app.subscription.user_id IS '所属用户 ID，外键引用 app.app_user(id)。';
COMMENT ON COLUMN app.subscription.feed_source_id IS '订阅的源 ID，外键引用 app.feed_source(id)。';
COMMENT ON COLUMN app.subscription.enabled IS '订阅是否启用。';
COMMENT ON COLUMN app.subscription.display_name IS '用户自定义订阅显示名称，可空。';
COMMENT ON COLUMN app.subscription.group_id IS '所属订阅分组 ID，可空，外键引用 app.user_feed_group(id)。';
COMMENT ON COLUMN app.subscription.created_at IS '创建时间（UTC timestamptz）。';
COMMENT ON COLUMN app.subscription.updated_at IS '最近更新时间（UTC timestamptz）。';

-- 条目与正文
COMMENT ON TABLE app.feed_entry IS '从源解析得到的条目，按源和去重键唯一。';
COMMENT ON COLUMN app.feed_entry.id IS '条目主键（UUID）。';
COMMENT ON COLUMN app.feed_entry.feed_source_id IS '所属源 ID，外键引用 app.feed_source(id)。';
COMMENT ON COLUMN app.feed_entry.dedupe_key IS '条目的稳定去重键，非空；与 feed_source_id 联合唯一。';
COMMENT ON COLUMN app.feed_entry.external_id IS '源提供的条目 ID（如 guid），可空。';
COMMENT ON COLUMN app.feed_entry.canonical_url IS '条目规范链接，可空。';
COMMENT ON COLUMN app.feed_entry.title IS '条目标题，非空。';
COMMENT ON COLUMN app.feed_entry.author IS '条目作者，可空。';
COMMENT ON COLUMN app.feed_entry.summary IS '条目摘要，可空。';
COMMENT ON COLUMN app.feed_entry.published_at IS '条目发布时间（UTC timestamptz），可空。';
COMMENT ON COLUMN app.feed_entry.updated_at_source IS '源声明的条目更新时间（UTC timestamptz），可空。';
COMMENT ON COLUMN app.feed_entry.first_seen_at IS '首次抓取到该条目的时间（UTC timestamptz）。';
COMMENT ON COLUMN app.feed_entry.last_seen_at IS '最近一次在源中看到该条目的时间（UTC timestamptz）。';
COMMENT ON COLUMN app.feed_entry.content_hash IS '条目内容哈希（SHA-256 等），可空。';
COMMENT ON COLUMN app.feed_entry.raw_metadata IS '受限大小的原始元数据 JSONB，可空。';

COMMENT ON TABLE app.article_content IS '条目正文抓取与提取结果，每个条目一条记录。';
COMMENT ON COLUMN app.article_content.feed_entry_id IS '所属条目 ID，主键兼外键引用 app.feed_entry(id)。';
COMMENT ON COLUMN app.article_content.status IS '正文状态：PENDING 待抓取、FETCHING 抓取中、READY 可用、UNAVAILABLE 不可用、RETRY_WAIT 等待重试。';
COMMENT ON COLUMN app.article_content.sanitized_html IS '经安全清洗后的正文 HTML，不可信输入，可空。';
COMMENT ON COLUMN app.article_content.plain_text IS '提取出的纯文本正文，可空。';
COMMENT ON COLUMN app.article_content.extractor_name IS '使用的正文提取器名称，可空。';
COMMENT ON COLUMN app.article_content.processor_version IS '处理管线版本标识，可空。';
COMMENT ON COLUMN app.article_content.fetched_at IS '最近一次成功抓取时间（UTC timestamptz），可空。';
COMMENT ON COLUMN app.article_content.attempt_count IS '已尝试抓取次数，非负整数。';
COMMENT ON COLUMN app.article_content.next_attempt_at IS '下次重试时间（UTC timestamptz），可空。';
COMMENT ON COLUMN app.article_content.last_error_code IS '最近一次抓取失败的错误码，可空，不含敏感信息。';
COMMENT ON COLUMN app.article_content.lease_owner IS '当前抓取租约持有者标识，可空。';
COMMENT ON COLUMN app.article_content.lease_until IS '抓取租约到期时间（UTC timestamptz），可空。';
COMMENT ON COLUMN app.article_content.updated_at IS '最近更新时间（UTC timestamptz）。';

-- 规则与收藏
COMMENT ON TABLE app.filter_rule IS '用户配置的条目过滤规则。';
COMMENT ON COLUMN app.filter_rule.id IS '规则主键（UUID）。';
COMMENT ON COLUMN app.filter_rule.user_id IS '所属用户 ID，外键引用 app.app_user(id)。';
COMMENT ON COLUMN app.filter_rule.subscription_id IS '规则适用的订阅 ID，可空（空表示用户级规则），外键引用 app.subscription(id)。';
COMMENT ON COLUMN app.filter_rule.name IS '规则名称，非空，最长 200 字符。';
COMMENT ON COLUMN app.filter_rule.field IS '匹配字段：TITLE 标题、AUTHOR 作者、SUMMARY 摘要、BODY 正文。';
COMMENT ON COLUMN app.filter_rule.operator IS '匹配操作符：CONTAINS、NOT_CONTAINS、EQUALS、REGEX。';
COMMENT ON COLUMN app.filter_rule.value IS '匹配值，非空。';
COMMENT ON COLUMN app.filter_rule.enabled IS '规则是否启用。';
COMMENT ON COLUMN app.filter_rule.position IS '规则展示/应用顺序，非负整数。';
COMMENT ON COLUMN app.filter_rule.created_at IS '创建时间（UTC timestamptz）。';
COMMENT ON COLUMN app.filter_rule.updated_at IS '最近更新时间（UTC timestamptz）；可用于规则版本判断。';

COMMENT ON TABLE app.favorite IS '用户收藏的条目。';
COMMENT ON COLUMN app.favorite.user_id IS '收藏用户 ID，外键引用 app.app_user(id)；与 feed_entry_id 组成主键。';
COMMENT ON COLUMN app.favorite.feed_entry_id IS '被收藏条目 ID，外键引用 app.feed_entry(id)；与 user_id 组成主键。';
COMMENT ON COLUMN app.favorite.created_at IS '收藏时间（UTC timestamptz）。';

-- 投递计划、批次与邮件
COMMENT ON TABLE app.delivery_plan IS '用户 EPUB 定时投递计划，每用户最多一条。';
COMMENT ON COLUMN app.delivery_plan.id IS '计划主键（UUID）。';
COMMENT ON COLUMN app.delivery_plan.user_id IS '所属用户 ID，唯一，外键引用 app.app_user(id)。';
COMMENT ON COLUMN app.delivery_plan.enabled IS '计划是否启用。';
COMMENT ON COLUMN app.delivery_plan.kindle_email IS '接收 EPUB 的 Kindle 邮箱，非空。';
COMMENT ON COLUMN app.delivery_plan.timezone IS '计算计划日历日使用的 IANA 时区，非空。';
COMMENT ON COLUMN app.delivery_plan.local_time IS '计划在配置时区内的本地投递时间。';
COMMENT ON COLUMN app.delivery_plan.schedule_config IS '服务端校验后的调度配置 JSONB。';
COMMENT ON COLUMN app.delivery_plan.rule_version IS '规则版本号，正整数。';
COMMENT ON COLUMN app.delivery_plan.plan_version IS '计划版本号，正整数；每次修改递增。';
COMMENT ON COLUMN app.delivery_plan.updated_at IS '最近更新时间（UTC timestamptz）。';

COMMENT ON TABLE app.delivery_batch IS '一次 EPUB 生成与投递批次及其状态机。';
COMMENT ON COLUMN app.delivery_batch.id IS '批次主键（UUID）。';
COMMENT ON COLUMN app.delivery_batch.user_id IS '所属用户 ID，外键引用 app.app_user(id)。';
COMMENT ON COLUMN app.delivery_batch.trigger_type IS '触发类型：SCHEDULED 定时、MANUAL 手动。';
COMMENT ON COLUMN app.delivery_batch.trigger_request_id IS '手动批次幂等请求 ID；MANUAL 时必须非空。';
COMMENT ON COLUMN app.delivery_batch.window_start IS '批次内容窗口开始时间（UTC timestamptz）。';
COMMENT ON COLUMN app.delivery_batch.window_end IS '批次内容窗口结束时间（UTC timestamptz），必须晚于 window_start。';
COMMENT ON COLUMN app.delivery_batch.timezone IS '计算该批次窗口使用的 IANA 时区，非空。';
COMMENT ON COLUMN app.delivery_batch.plan_version IS '生成批次时的计划版本号，正整数。';
COMMENT ON COLUMN app.delivery_batch.status IS '批次状态：PLANNED、BUILDING、READY、SENDING、SENT、PARTIAL、FAILED、UNCERTAIN、CANCELLED。';
COMMENT ON COLUMN app.delivery_batch.created_at IS '批次创建时间（UTC timestamptz）。';
COMMENT ON COLUMN app.delivery_batch.build_started_at IS 'EPUB 构建开始时间（UTC timestamptz），可空。';
COMMENT ON COLUMN app.delivery_batch.ready_at IS 'EPUB 构建完成时间（UTC timestamptz），可空。';
COMMENT ON COLUMN app.delivery_batch.sent_at IS '邮件投递完成时间（UTC timestamptz），可空。';
COMMENT ON COLUMN app.delivery_batch.epub_filename IS '生成的 EPUB 文件名，可空。';
COMMENT ON COLUMN app.delivery_batch.epub_sha256 IS '生成的 EPUB 的 SHA-256 哈希，可空。';
COMMENT ON COLUMN app.delivery_batch.artifact_location IS '生成成品（归档或临时文件）的存储位置，可空。';
COMMENT ON COLUMN app.delivery_batch.last_error_code IS '最近一次失败的错误码，可空，不含敏感信息。';
COMMENT ON COLUMN app.delivery_batch.lease_owner IS '当前处理租约持有者标识，可空。';
COMMENT ON COLUMN app.delivery_batch.lease_until IS '处理租约到期时间（UTC timestamptz），可空。';
COMMENT ON COLUMN app.delivery_batch.resent_from_batch_id IS '手动重发来源批次 ID，可空，外键引用 app.delivery_batch(id)。';

COMMENT ON TABLE app.delivery_batch_item IS '批次包含的条目快照，用于离线重构 EPUB。';
COMMENT ON COLUMN app.delivery_batch_item.batch_id IS '所属批次 ID，外键引用 app.delivery_batch(id)；与 feed_entry_id 组成主键。';
COMMENT ON COLUMN app.delivery_batch_item.feed_entry_id IS '条目 ID，外键引用 app.feed_entry(id)；与 batch_id 组成主键。';
COMMENT ON COLUMN app.delivery_batch_item.ordinal IS '条目在批次内的排序序号，非负整数；批次内唯一。';
COMMENT ON COLUMN app.delivery_batch_item.title_snapshot IS '生成批次时的条目标题快照，非空。';
COMMENT ON COLUMN app.delivery_batch_item.author_snapshot IS '生成批次时的作者快照，可空。';
COMMENT ON COLUMN app.delivery_batch_item.source_title_snapshot IS '生成批次时的源标题快照，可空。';
COMMENT ON COLUMN app.delivery_batch_item.url_snapshot IS '生成批次时的条目链接快照，可空。';
COMMENT ON COLUMN app.delivery_batch_item.published_at_snapshot IS '生成批次时的发布时间快照（UTC timestamptz），可空。';
COMMENT ON COLUMN app.delivery_batch_item.sanitized_content_snapshot IS '生成批次时的清洗后正文快照；正文不可用时存安全摘要及缺失标记，非空。';

COMMENT ON TABLE app.delivery_attempt IS '批次每次 SMTP 投递尝试的审计记录。';
COMMENT ON COLUMN app.delivery_attempt.id IS '投递尝试主键（UUID）。';
COMMENT ON COLUMN app.delivery_attempt.batch_id IS '所属批次 ID，外键引用 app.delivery_batch(id)。';
COMMENT ON COLUMN app.delivery_attempt.attempt_no IS '批次内尝试序号，从 1 开始；批次内唯一。';
COMMENT ON COLUMN app.delivery_attempt.status IS '投递尝试状态：CREATED、SENDING、ACCEPTED、REJECTED、UNKNOWN。';
COMMENT ON COLUMN app.delivery_attempt.started_at IS '投递开始时间（UTC timestamptz），可空。';
COMMENT ON COLUMN app.delivery_attempt.finished_at IS '投递结束时间（UTC timestamptz），可空。';
COMMENT ON COLUMN app.delivery_attempt.smtp_message_id IS 'SMTP 服务器返回的消息 ID，可空。';
COMMENT ON COLUMN app.delivery_attempt.recipient_hash IS '收件地址的哈希，避免保存完整敏感邮箱，可空。';
COMMENT ON COLUMN app.delivery_attempt.error_code IS '失败错误码，可空，不含敏感信息。';
COMMENT ON COLUMN app.delivery_attempt.sanitized_detail IS '脱敏后的错误详情，可空；不保存 SMTP 密码或完整敏感对话。';

COMMENT ON TABLE app.poll_run IS '源轮询运行记录，用于排错与统计。';
COMMENT ON COLUMN app.poll_run.id IS '轮询记录主键（UUID）。';
COMMENT ON COLUMN app.poll_run.feed_source_id IS '被轮询源 ID，外键引用 app.feed_source(id)。';
COMMENT ON COLUMN app.poll_run.started_at IS '轮询开始时间（UTC timestamptz）。';
COMMENT ON COLUMN app.poll_run.finished_at IS '轮询结束时间（UTC timestamptz），可空。';
COMMENT ON COLUMN app.poll_run.status IS '轮询状态：SUCCESS 成功、NOT_MODIFIED 未变化、FAILED 失败。';
COMMENT ON COLUMN app.poll_run.http_status IS 'HTTP 响应状态码（100-599），可空。';
COMMENT ON COLUMN app.poll_run.entries_seen IS '解析到的条目总数，非负整数。';
COMMENT ON COLUMN app.poll_run.entries_inserted IS '新插入的条目数，非负整数，不大于 entries_seen。';
COMMENT ON COLUMN app.poll_run.duration_ms IS '轮询耗时（毫秒），可空。';
COMMENT ON COLUMN app.poll_run.error_code IS '失败错误码，可空，不含敏感信息。';
COMMENT ON COLUMN app.poll_run.response_etag IS '本次响应返回的 ETag，可空。';
COMMENT ON COLUMN app.poll_run.response_last_modified IS '本次响应返回的 Last-Modified，可空。';
