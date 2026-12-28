-- 阶段 7.2：备份恢复后自动投递默认暂停门控、人工核查恢复审计与实例运行标记。
-- 所有新表/列均带中文注释；外键保持默认 NO ACTION，不使用数据库级联删除。

CREATE TABLE app.runtime_instance_state (
    id smallint PRIMARY KEY,
    instance_token uuid NOT NULL,
    updated_at timestamptz NOT NULL,
    CONSTRAINT ck_runtime_instance_state_singleton CHECK (id = 1)
);

CREATE TABLE app.delivery_safety_state (
    id smallint PRIMARY KEY,
    auto_delivery_paused boolean NOT NULL,
    pause_reason varchar(64),
    paused_at timestamptz,
    updated_at timestamptz NOT NULL,
    last_resumed_at timestamptz,
    last_resumed_by_user_id uuid REFERENCES app.app_user (id),
    CONSTRAINT ck_delivery_safety_state_singleton CHECK (id = 1),
    CONSTRAINT ck_delivery_safety_state_pause_consistency CHECK (
        (
            auto_delivery_paused = true
            AND pause_reason IS NOT NULL
            AND paused_at IS NOT NULL
        )
        OR (
            auto_delivery_paused = false
            AND pause_reason IS NULL
            AND paused_at IS NULL
        )
    ),
    CONSTRAINT ck_delivery_safety_state_pause_reason CHECK (
        pause_reason IS NULL
        OR pause_reason IN (
            'INITIAL_SAFE_DEFAULT',
            'BACKUP_RESTORE_SUSPECTED',
            'MANUAL_PAUSE'
        )
    )
);

INSERT INTO app.delivery_safety_state (
    id,
    auto_delivery_paused,
    pause_reason,
    paused_at,
    updated_at
) VALUES (
    1,
    true,
    'INITIAL_SAFE_DEFAULT',
    now(),
    now()
);

CREATE TABLE app.delivery_safety_event (
    id uuid PRIMARY KEY,
    event_type varchar(32) NOT NULL,
    actor_user_id uuid REFERENCES app.app_user (id),
    pause_reason varchar(64),
    uncertain_batch_count integer NOT NULL,
    sending_batch_count integer NOT NULL,
    occurred_at timestamptz NOT NULL,
    CONSTRAINT ck_delivery_safety_event_type CHECK (
        event_type IN (
            'INITIAL_PAUSED',
            'BACKUP_RESTORE_DETECTED',
            'MANUAL_PAUSE',
            'MANUAL_RESUME'
        )
    ),
    CONSTRAINT ck_delivery_safety_event_counts CHECK (
        uncertain_batch_count >= 0 AND sending_batch_count >= 0
    ),
    CONSTRAINT ck_delivery_safety_event_pause_reason CHECK (
        (
            event_type IN ('INITIAL_PAUSED', 'BACKUP_RESTORE_DETECTED', 'MANUAL_PAUSE')
            AND pause_reason IS NOT NULL
            AND pause_reason IN (
                'INITIAL_SAFE_DEFAULT',
                'BACKUP_RESTORE_SUSPECTED',
                'MANUAL_PAUSE'
            )
        )
        OR (event_type = 'MANUAL_RESUME' AND pause_reason IS NULL)
    ),
    CONSTRAINT ck_delivery_safety_event_actor CHECK (
        (
            event_type IN ('MANUAL_PAUSE', 'MANUAL_RESUME')
            AND actor_user_id IS NOT NULL
        )
        OR (
            event_type IN ('INITIAL_PAUSED', 'BACKUP_RESTORE_DETECTED')
            AND actor_user_id IS NULL
        )
    )
);

CREATE INDEX idx_delivery_safety_event_occurred
    ON app.delivery_safety_event (occurred_at DESC);

INSERT INTO app.delivery_safety_event (
    id,
    event_type,
    actor_user_id,
    pause_reason,
    uncertain_batch_count,
    sending_batch_count,
    occurred_at
) VALUES (
    gen_random_uuid(),
    'INITIAL_PAUSED',
    NULL,
    'INITIAL_SAFE_DEFAULT',
    0,
    0,
    now()
);

COMMENT ON TABLE app.runtime_instance_state IS '应用实例运行标记表，保存数据库侧随机实例令牌并与本地卷标记文件比对以发现疑似备份恢复。';
COMMENT ON COLUMN app.runtime_instance_state.id IS '单例行主键，恒为 1。';
COMMENT ON COLUMN app.runtime_instance_state.instance_token IS '数据库侧实例随机令牌（UUID），与本地标记文件不一致或文件缺失时视为疑似备份恢复。';
COMMENT ON COLUMN app.runtime_instance_state.updated_at IS '最近一次写入实例令牌的时间（UTC timestamptz）。';

COMMENT ON TABLE app.delivery_safety_state IS '自动投递安全门控状态表（单例），持久化自动投递是否暂停、暂停原因与最近恢复信息。';
COMMENT ON COLUMN app.delivery_safety_state.id IS '单例行主键，恒为 1。';
COMMENT ON COLUMN app.delivery_safety_state.auto_delivery_paused IS '自动投递是否暂停；为 true 时自动计划扫描、自动构建与自动发送全部跳过。';
COMMENT ON COLUMN app.delivery_safety_state.pause_reason IS '当前暂停原因：INITIAL_SAFE_DEFAULT、BACKUP_RESTORE_SUSPECTED 或 MANUAL_PAUSE；恢复后为空。';
COMMENT ON COLUMN app.delivery_safety_state.paused_at IS '当前暂停开始时间（UTC timestamptz）；恢复后为空。';
COMMENT ON COLUMN app.delivery_safety_state.updated_at IS '最近一次状态更新时间（UTC timestamptz）。';
COMMENT ON COLUMN app.delivery_safety_state.last_resumed_at IS '最近一次人工恢复自动投递的时间（UTC timestamptz），可为空。';
COMMENT ON COLUMN app.delivery_safety_state.last_resumed_by_user_id IS '最近一次人工恢复自动投递的操作者用户 ID，外键引用 app.app_user(id)，可为空。';

COMMENT ON TABLE app.delivery_safety_event IS '自动投递安全门控审计事件表，记录初始暂停、疑似恢复暂停、人工暂停与人工恢复及当时积压快照。';
COMMENT ON COLUMN app.delivery_safety_event.id IS '安全门控审计事件主键（UUID）。';
COMMENT ON COLUMN app.delivery_safety_event.event_type IS '事件类型：INITIAL_PAUSED、BACKUP_RESTORE_DETECTED、MANUAL_PAUSE 或 MANUAL_RESUME。';
COMMENT ON COLUMN app.delivery_safety_event.actor_user_id IS '人工操作者用户 ID，外键引用 app.app_user(id)；系统事件为空。';
COMMENT ON COLUMN app.delivery_safety_event.pause_reason IS '暂停原因；人工恢复事件为空。';
COMMENT ON COLUMN app.delivery_safety_event.uncertain_batch_count IS '事件发生时状态为 UNCERTAIN 的投递批次数量快照。';
COMMENT ON COLUMN app.delivery_safety_event.sending_batch_count IS '事件发生时状态为 SENDING 的投递批次数量快照。';
COMMENT ON COLUMN app.delivery_safety_event.occurred_at IS '事件发生时间（UTC timestamptz）。';
