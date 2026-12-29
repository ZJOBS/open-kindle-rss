-- 阶段 7.7：清理审计记录增加受控目录遗留写入临时文件清理计数。
-- 仅新增计数字段与扩展既有 CHECK，不保存临时文件路径、内容或名称；外键与既有语义保持不变。

ALTER TABLE app.cleanup_run
    ADD COLUMN temp_file_candidates integer NOT NULL DEFAULT 0,
    ADD COLUMN temp_file_affected integer NOT NULL DEFAULT 0;

ALTER TABLE app.cleanup_run
    ALTER COLUMN temp_file_candidates DROP DEFAULT,
    ALTER COLUMN temp_file_affected DROP DEFAULT;

ALTER TABLE app.cleanup_run
    DROP CONSTRAINT ck_cleanup_run_counts_non_negative,
    DROP CONSTRAINT ck_cleanup_run_affected_within_candidates,
    DROP CONSTRAINT ck_cleanup_run_dry_run_no_affected;

ALTER TABLE app.cleanup_run
    ADD CONSTRAINT ck_cleanup_run_counts_non_negative CHECK (
        login_token_candidates >= 0 AND login_token_affected >= 0
        AND session_candidates >= 0 AND session_affected >= 0
        AND poll_run_candidates >= 0 AND poll_run_affected >= 0
        AND article_content_candidates >= 0 AND article_content_affected >= 0
        AND feed_entry_candidates >= 0 AND feed_entry_affected >= 0
        AND artifact_candidates >= 0 AND artifact_affected >= 0
        AND temp_file_candidates >= 0 AND temp_file_affected >= 0
        AND failures >= 0
    );

ALTER TABLE app.cleanup_run
    ADD CONSTRAINT ck_cleanup_run_affected_within_candidates CHECK (
        login_token_affected <= login_token_candidates
        AND session_affected <= session_candidates
        AND poll_run_affected <= poll_run_candidates
        AND article_content_affected <= article_content_candidates
        AND feed_entry_affected <= feed_entry_candidates
        AND artifact_affected <= artifact_candidates
        AND temp_file_affected <= temp_file_candidates
    );

ALTER TABLE app.cleanup_run
    ADD CONSTRAINT ck_cleanup_run_dry_run_no_affected CHECK (
        mode <> 'DRY_RUN'
        OR (
            login_token_affected = 0
            AND session_affected = 0
            AND poll_run_affected = 0
            AND article_content_affected = 0
            AND feed_entry_affected = 0
            AND artifact_affected = 0
            AND temp_file_affected = 0
        )
    );

COMMENT ON TABLE app.cleanup_run
    IS '数据、EPUB artifact 与受控临时文件清理运行审计表，记录 dry-run 与应用清理的模式、触发方式、操作者、保留期候选/实际处理计数与失败数。';
COMMENT ON COLUMN app.cleanup_run.temp_file_candidates
    IS '满足保留期清理条件的受控目录遗留写入临时文件候选总数。';
COMMENT ON COLUMN app.cleanup_run.temp_file_affected
    IS '本次实际删除的受控目录遗留写入临时文件数量；dry-run 恒为 0。';
