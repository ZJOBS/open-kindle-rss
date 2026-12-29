-- 阶段 7.6：用户隐私删除审计记录。
-- 仅保存被删除用户的内部 UUID、删除时间与各类别删除计数，不保存邮箱、姓名、正文、令牌或存储路径。
-- 外键保持默认 NO ACTION，不使用数据库级联删除；用户行被匿名停用后仍可保留审计引用。

CREATE TABLE app.privacy_deletion_audit (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app.app_user (id),
    deleted_at timestamptz NOT NULL,
    login_tokens integer NOT NULL,
    sessions integer NOT NULL,
    subscriptions integer NOT NULL,
    feed_groups integer NOT NULL,
    filter_rules integer NOT NULL,
    favorites integer NOT NULL,
    delivery_plans integer NOT NULL,
    delivery_batches integer NOT NULL,
    delivery_batch_items integer NOT NULL,
    delivery_attempts integer NOT NULL,
    delivery_schedule_runs integer NOT NULL,
    delivery_backlog_releases integer NOT NULL,
    delivery_resend_links_unlinked integer NOT NULL,
    artifact_files integer NOT NULL,
    CONSTRAINT uq_privacy_deletion_audit_user UNIQUE (user_id),
    CONSTRAINT ck_privacy_deletion_audit_counts CHECK (
        login_tokens >= 0
        AND sessions >= 0
        AND subscriptions >= 0
        AND feed_groups >= 0
        AND filter_rules >= 0
        AND favorites >= 0
        AND delivery_plans >= 0
        AND delivery_batches >= 0
        AND delivery_batch_items >= 0
        AND delivery_attempts >= 0
        AND delivery_schedule_runs >= 0
        AND delivery_backlog_releases >= 0
        AND delivery_resend_links_unlinked >= 0
        AND artifact_files >= 0
    )
);

CREATE INDEX idx_privacy_deletion_audit_deleted_at
    ON app.privacy_deletion_audit (deleted_at DESC);

COMMENT ON TABLE app.privacy_deletion_audit
    IS '用户隐私删除审计表，记录被删除用户 UUID、删除时间与各类个人数据删除计数，不含邮箱、正文或路径。';
COMMENT ON COLUMN app.privacy_deletion_audit.id
    IS '隐私删除审计记录主键（UUID）。';
COMMENT ON COLUMN app.privacy_deletion_audit.user_id
    IS '被删除用户 UUID，外键引用匿名停用后的 app.app_user(id)；每个用户最多一条删除审计。';
COMMENT ON COLUMN app.privacy_deletion_audit.deleted_at
    IS '隐私删除完成时间（UTC timestamptz）。';
COMMENT ON COLUMN app.privacy_deletion_audit.login_tokens
    IS '本次删除的登录令牌数量。';
COMMENT ON COLUMN app.privacy_deletion_audit.sessions
    IS '本次删除的浏览器会话数量。';
COMMENT ON COLUMN app.privacy_deletion_audit.subscriptions
    IS '本次删除的个人订阅数量。';
COMMENT ON COLUMN app.privacy_deletion_audit.feed_groups
    IS '本次删除的个人订阅分组数量。';
COMMENT ON COLUMN app.privacy_deletion_audit.filter_rules
    IS '本次删除的个人过滤规则数量。';
COMMENT ON COLUMN app.privacy_deletion_audit.favorites
    IS '本次删除的个人收藏关系数量。';
COMMENT ON COLUMN app.privacy_deletion_audit.delivery_plans
    IS '本次删除的个人投递计划数量。';
COMMENT ON COLUMN app.privacy_deletion_audit.delivery_batches
    IS '本次删除的个人投递批次数量。';
COMMENT ON COLUMN app.privacy_deletion_audit.delivery_batch_items
    IS '本次删除的个人投递批次不可变条目快照数量。';
COMMENT ON COLUMN app.privacy_deletion_audit.delivery_attempts
    IS '本次删除的个人投递尝试记录数量。';
COMMENT ON COLUMN app.privacy_deletion_audit.delivery_schedule_runs
    IS '本次删除的个人自动投递窗口处理记录数量。';
COMMENT ON COLUMN app.privacy_deletion_audit.delivery_backlog_releases
    IS '本次删除的个人跨窗口积压人工释放审计数量。';
COMMENT ON COLUMN app.privacy_deletion_audit.delivery_resend_links_unlinked
    IS '本次解除的其他用户批次指向被删除用户批次的重发审计关联数量，始终大于等于 0。';
COMMENT ON COLUMN app.privacy_deletion_audit.artifact_files
    IS '本次删除的个人 EPUB artifact 文件数量。';
