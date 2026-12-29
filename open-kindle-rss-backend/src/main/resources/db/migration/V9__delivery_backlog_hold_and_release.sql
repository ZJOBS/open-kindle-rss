-- 阶段 7.5：跨窗口积压限速与人工释放策略。
-- 所有新列与表均带中文注释；外键保持默认 NO ACTION，不使用数据库级联删除。

ALTER TABLE app.delivery_plan
    ADD COLUMN backlog_hold_since timestamptz,
    ADD COLUMN backlog_released_through timestamptz;

ALTER TABLE app.delivery_plan
    ADD CONSTRAINT ck_delivery_plan_backlog_state CHECK (
        (backlog_hold_since IS NULL OR (enabled = true AND next_window_end IS NOT NULL))
        AND (backlog_released_through IS NULL OR (enabled = true AND next_window_end IS NOT NULL))
    );

CREATE TABLE app.delivery_backlog_release (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app.app_user (id),
    plan_version integer NOT NULL,
    released_through timestamptz NOT NULL,
    pending_windows integer NOT NULL,
    actor_user_id uuid NOT NULL REFERENCES app.app_user (id),
    released_at timestamptz NOT NULL,
    CONSTRAINT ck_delivery_backlog_release_plan_version CHECK (plan_version > 0),
    CONSTRAINT ck_delivery_backlog_release_pending CHECK (pending_windows > 0)
);

CREATE INDEX idx_delivery_backlog_release_user_released
    ON app.delivery_backlog_release (user_id, released_at DESC);

COMMENT ON COLUMN app.delivery_plan.backlog_hold_since IS '自动调度因跨窗口积压超过阈值而挂起该计划的时间（UTC timestamptz），可空；人工释放或计划重设/禁用时清空。';
COMMENT ON COLUMN app.delivery_plan.backlog_released_through IS '人工确认释放积压后的允许处理水位（UTC timestamptz），可空；仅允许处理窗口终点不晚于该水位的原计划窗口。';

COMMENT ON TABLE app.delivery_backlog_release IS '自动投递跨窗口积压人工释放审计记录，保存操作者、释放水位与当时积压窗口数。';
COMMENT ON COLUMN app.delivery_backlog_release.id IS '释放审计记录主键（UUID）。';
COMMENT ON COLUMN app.delivery_backlog_release.user_id IS '所属用户 ID，外键引用 app.app_user(id)。';
COMMENT ON COLUMN app.delivery_backlog_release.plan_version IS '执行释放时的投递计划版本号，正整数。';
COMMENT ON COLUMN app.delivery_backlog_release.released_through IS '释放水位（UTC timestamptz）；自动调度仅可处理终点不晚于该水位的已挂起积压窗口。';
COMMENT ON COLUMN app.delivery_backlog_release.pending_windows IS '释放时尚未处理的到期计划窗口数量，正整数。';
COMMENT ON COLUMN app.delivery_backlog_release.actor_user_id IS '执行人工释放的用户 ID，外键引用 app.app_user(id)。';
COMMENT ON COLUMN app.delivery_backlog_release.released_at IS '人工释放时间（UTC timestamptz）。';
