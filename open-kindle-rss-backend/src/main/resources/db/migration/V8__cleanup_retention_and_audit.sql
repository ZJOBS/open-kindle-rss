-- 阶段 7.3：数据与 EPUB artifact 保留期清理记录，以及终态批次 artifact 清理标记。
-- 清理记录仅保存计数/操作者/模式，不保存文章内容、邮箱、令牌或存储路径。
-- 外键保持默认 NO ACTION，不使用数据库级联删除。

ALTER TABLE app.delivery_batch
    ADD COLUMN artifact_purged_at timestamptz;

ALTER TABLE app.delivery_batch
    ADD CONSTRAINT ck_delivery_batch_artifact_purged CHECK (
        artifact_purged_at IS NULL
        OR (
            artifact_location IS NULL
            AND status IN ('SENT', 'PARTIAL', 'FAILED', 'CANCELLED')
        )
    );

COMMENT ON COLUMN app.delivery_batch.artifact_purged_at
    IS 'EPUB artifact 因保留期清理被删除的时间（UTC timestamptz）；仅终态批次且 artifact_location 为空时可设置。';

CREATE TABLE app.cleanup_run (
    id uuid PRIMARY KEY,
    mode varchar(16) NOT NULL,
    trigger_type varchar(16) NOT NULL,
    actor_user_id uuid REFERENCES app.app_user (id),
    batch_size integer NOT NULL,
    started_at timestamptz NOT NULL,
    finished_at timestamptz NOT NULL,
    login_token_candidates integer NOT NULL,
    login_token_affected integer NOT NULL,
    session_candidates integer NOT NULL,
    session_affected integer NOT NULL,
    poll_run_candidates integer NOT NULL,
    poll_run_affected integer NOT NULL,
    article_content_candidates integer NOT NULL,
    article_content_affected integer NOT NULL,
    feed_entry_candidates integer NOT NULL,
    feed_entry_affected integer NOT NULL,
    artifact_candidates integer NOT NULL,
    artifact_affected integer NOT NULL,
    failures integer NOT NULL,
    CONSTRAINT ck_cleanup_run_mode CHECK (mode IN ('DRY_RUN', 'APPLY')),
    CONSTRAINT ck_cleanup_run_trigger_type CHECK (trigger_type IN ('MANUAL', 'SCHEDULED')),
    CONSTRAINT ck_cleanup_run_batch_size CHECK (batch_size BETWEEN 1 AND 1000),
    CONSTRAINT ck_cleanup_run_time CHECK (finished_at >= started_at),
    CONSTRAINT ck_cleanup_run_counts_non_negative CHECK (
        login_token_candidates >= 0 AND login_token_affected >= 0
        AND session_candidates >= 0 AND session_affected >= 0
        AND poll_run_candidates >= 0 AND poll_run_affected >= 0
        AND article_content_candidates >= 0 AND article_content_affected >= 0
        AND feed_entry_candidates >= 0 AND feed_entry_affected >= 0
        AND artifact_candidates >= 0 AND artifact_affected >= 0
        AND failures >= 0
    ),
    CONSTRAINT ck_cleanup_run_affected_within_candidates CHECK (
        login_token_affected <= login_token_candidates
        AND session_affected <= session_candidates
        AND poll_run_affected <= poll_run_candidates
        AND article_content_affected <= article_content_candidates
        AND feed_entry_affected <= feed_entry_candidates
        AND artifact_affected <= artifact_candidates
    ),
    CONSTRAINT ck_cleanup_run_dry_run_no_affected CHECK (
        mode <> 'DRY_RUN'
        OR (
            login_token_affected = 0
            AND session_affected = 0
            AND poll_run_affected = 0
            AND article_content_affected = 0
            AND feed_entry_affected = 0
            AND artifact_affected = 0
        )
    ),
    CONSTRAINT ck_cleanup_run_actor CHECK (
        (trigger_type = 'MANUAL' AND actor_user_id IS NOT NULL)
        OR (trigger_type = 'SCHEDULED' AND actor_user_id IS NULL)
    ),
    CONSTRAINT ck_cleanup_run_scheduled_dry_run CHECK (
        trigger_type <> 'SCHEDULED' OR mode = 'DRY_RUN'
    )
);

CREATE INDEX idx_cleanup_run_started_at
    ON app.cleanup_run (started_at DESC);

COMMENT ON TABLE app.cleanup_run
    IS '数据与 EPUB artifact 清理运行审计表，记录 dry-run 与应用清理的模式、触发方式、操作者、保留期候选/实际处理计数与失败数。';
COMMENT ON COLUMN app.cleanup_run.id
    IS '清理运行审计记录主键（UUID）。';
COMMENT ON COLUMN app.cleanup_run.mode
    IS '清理模式：DRY_RUN 仅统计与列出候选；APPLY 在显式确认后执行清理。';
COMMENT ON COLUMN app.cleanup_run.trigger_type
    IS '触发方式：MANUAL 由已认证运维 API 显式触发；SCHEDULED 由默认关闭的周期 dry-run 作业触发。';
COMMENT ON COLUMN app.cleanup_run.actor_user_id
    IS '手动触发清理的操作者用户 ID，外键引用 app.app_user(id)；周期作业为空。';
COMMENT ON COLUMN app.cleanup_run.batch_size
    IS '本次清理每个类别最多列出/处理的候选数量上限。';
COMMENT ON COLUMN app.cleanup_run.started_at
    IS '清理运行开始时间（UTC timestamptz）。';
COMMENT ON COLUMN app.cleanup_run.finished_at
    IS '清理运行结束时间（UTC timestamptz）。';
COMMENT ON COLUMN app.cleanup_run.login_token_candidates
    IS '满足保留期清理条件的过期登录令牌候选总数。';
COMMENT ON COLUMN app.cleanup_run.login_token_affected
    IS '本次实际删除的过期登录令牌数量；dry-run 恒为 0。';
COMMENT ON COLUMN app.cleanup_run.session_candidates
    IS '满足保留期清理条件的过期或已撤销会话候选总数。';
COMMENT ON COLUMN app.cleanup_run.session_affected
    IS '本次实际删除的过期或已撤销会话数量；dry-run 恒为 0。';
COMMENT ON COLUMN app.cleanup_run.poll_run_candidates
    IS '满足保留期清理条件的已完成轮询记录候选总数。';
COMMENT ON COLUMN app.cleanup_run.poll_run_affected
    IS '本次实际删除的已完成轮询记录数量；dry-run 恒为 0。';
COMMENT ON COLUMN app.cleanup_run.article_content_candidates
    IS '满足保留期清理条件且未被收藏或未完成/UNCERTAIN 批次引用的正文候选总数。';
COMMENT ON COLUMN app.cleanup_run.article_content_affected
    IS '本次实际清空正文载荷并标记保留期过期的正文数量；dry-run 恒为 0。';
COMMENT ON COLUMN app.cleanup_run.feed_entry_candidates
    IS '满足保留期清理条件且未被收藏、任何投递批次快照或进行中正文引用的 Feed 条目候选总数。';
COMMENT ON COLUMN app.cleanup_run.feed_entry_affected
    IS '本次实际删除的 Feed 条目数量；dry-run 恒为 0。';
COMMENT ON COLUMN app.cleanup_run.artifact_candidates
    IS '满足保留期清理条件的终态投递批次 EPUB artifact 候选总数。';
COMMENT ON COLUMN app.cleanup_run.artifact_affected
    IS '本次实际删除文件并标记已清理的 EPUB artifact 数量；dry-run 恒为 0。';
COMMENT ON COLUMN app.cleanup_run.failures
    IS '本次清理中被隔离的单项异常数量。';
