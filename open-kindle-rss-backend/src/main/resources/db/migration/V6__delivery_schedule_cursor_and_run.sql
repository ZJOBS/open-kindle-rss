-- 阶段 7.1：自动投递计划持久化下一待处理窗口游标，并记录每个窗口的调度决策。
-- 所有新列与表均带中文注释；外键保持默认 NO ACTION，不使用数据库级联删除。

ALTER TABLE app.delivery_plan
    ADD COLUMN next_window_start timestamptz,
    ADD COLUMN next_window_end timestamptz;

ALTER TABLE app.delivery_plan
    ADD CONSTRAINT ck_delivery_plan_next_window CHECK (
        (next_window_start IS NULL AND next_window_end IS NULL)
        OR (
            next_window_start IS NOT NULL
            AND next_window_end IS NOT NULL
            AND next_window_end > next_window_start
        )
    );

CREATE INDEX idx_delivery_plan_due_schedule
    ON app.delivery_plan (next_window_end, user_id)
    WHERE enabled = true AND next_window_end IS NOT NULL;

CREATE TABLE app.delivery_schedule_run (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app.app_user (id),
    plan_version integer NOT NULL,
    window_start timestamptz NOT NULL,
    window_end timestamptz NOT NULL,
    outcome varchar(32) NOT NULL,
    batch_id uuid REFERENCES app.delivery_batch (id),
    processed_at timestamptz NOT NULL,
    CONSTRAINT ck_delivery_schedule_run_plan_version CHECK (plan_version > 0),
    CONSTRAINT ck_delivery_schedule_run_window CHECK (window_end > window_start),
    CONSTRAINT ck_delivery_schedule_run_outcome CHECK (
        outcome IN ('BATCH_CREATED', 'BATCH_EXISTING', 'WINDOW_EMPTY')
    ),
    CONSTRAINT ck_delivery_schedule_run_batch CHECK (
        (outcome = 'WINDOW_EMPTY' AND batch_id IS NULL)
        OR (outcome IN ('BATCH_CREATED', 'BATCH_EXISTING') AND batch_id IS NOT NULL)
    ),
    CONSTRAINT uq_delivery_schedule_run_window UNIQUE (
        user_id, plan_version, window_start, window_end
    )
);

CREATE INDEX idx_delivery_schedule_run_user_processed
    ON app.delivery_schedule_run (user_id, processed_at DESC);

COMMENT ON COLUMN app.delivery_plan.next_window_start IS '自动调度下一待处理窗口起点（UTC timestamptz），可空；与 next_window_end 同时为空或同时存在。';
COMMENT ON COLUMN app.delivery_plan.next_window_end IS '自动调度下一待处理窗口终点（UTC timestamptz），可空；到达该时刻后由自动投递任务按原窗口补处理。';

COMMENT ON TABLE app.delivery_schedule_run IS '自动投递计划窗口处理记录，显式记录新建批次、命中既有批次或空窗口决策。';
COMMENT ON COLUMN app.delivery_schedule_run.id IS '调度记录主键（UUID）。';
COMMENT ON COLUMN app.delivery_schedule_run.user_id IS '所属用户 ID，外键引用 app.app_user(id)。';
COMMENT ON COLUMN app.delivery_schedule_run.plan_version IS '处理该窗口时使用的计划版本号，正整数。';
COMMENT ON COLUMN app.delivery_schedule_run.window_start IS '被处理计划窗口的起点（UTC timestamptz，含）。';
COMMENT ON COLUMN app.delivery_schedule_run.window_end IS '被处理计划窗口的终点（UTC timestamptz，不含），同时是计划触发边界。';
COMMENT ON COLUMN app.delivery_schedule_run.outcome IS '处理结果：BATCH_CREATED 新建批次、BATCH_EXISTING 已存在批次、WINDOW_EMPTY 空窗口未创建批次。';
COMMENT ON COLUMN app.delivery_schedule_run.batch_id IS '关联投递批次 ID，可空；非空窗口结果时必填，外键引用 app.delivery_batch(id)。';
COMMENT ON COLUMN app.delivery_schedule_run.processed_at IS '实际处理时间（UTC timestamptz）。';
