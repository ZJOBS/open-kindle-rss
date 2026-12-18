-- Quartz 2.5 JDBC JobStore 表，独立放在 quartz schema，由 Flyway 版本迁移统一管理。
-- 表结构基于 Quartz 官方 PostgreSQL DDL，去掉 DROP TABLE 语句以保护已持久化调度状态。
CREATE SCHEMA IF NOT EXISTS quartz;

CREATE TABLE quartz.qrtz_job_details (
    sched_name varchar(120) NOT NULL,
    job_name varchar(200) NOT NULL,
    job_group varchar(200) NOT NULL,
    description varchar(250) NULL,
    job_class_name varchar(250) NOT NULL,
    is_durable bool NOT NULL,
    is_nonconcurrent bool NOT NULL,
    is_update_data bool NOT NULL,
    requests_recovery bool NOT NULL,
    job_data bytea NULL,
    PRIMARY KEY (sched_name, job_name, job_group)
);

CREATE TABLE quartz.qrtz_triggers (
    sched_name varchar(120) NOT NULL,
    trigger_name varchar(200) NOT NULL,
    trigger_group varchar(200) NOT NULL,
    job_name varchar(200) NOT NULL,
    job_group varchar(200) NOT NULL,
    description varchar(250) NULL,
    next_fire_time bigint NULL,
    prev_fire_time bigint NULL,
    priority integer NULL,
    trigger_state varchar(16) NOT NULL,
    trigger_type varchar(8) NOT NULL,
    start_time bigint NOT NULL,
    end_time bigint NULL,
    calendar_name varchar(200) NULL,
    misfire_instr smallint NULL,
    job_data bytea NULL,
    PRIMARY KEY (sched_name, trigger_name, trigger_group),
    FOREIGN KEY (sched_name, job_name, job_group)
        REFERENCES quartz.qrtz_job_details (sched_name, job_name, job_group)
);

CREATE TABLE quartz.qrtz_simple_triggers (
    sched_name varchar(120) NOT NULL,
    trigger_name varchar(200) NOT NULL,
    trigger_group varchar(200) NOT NULL,
    repeat_count bigint NOT NULL,
    repeat_interval bigint NOT NULL,
    times_triggered bigint NOT NULL,
    PRIMARY KEY (sched_name, trigger_name, trigger_group),
    FOREIGN KEY (sched_name, trigger_name, trigger_group)
        REFERENCES quartz.qrtz_triggers (sched_name, trigger_name, trigger_group)
);

CREATE TABLE quartz.qrtz_cron_triggers (
    sched_name varchar(120) NOT NULL,
    trigger_name varchar(200) NOT NULL,
    trigger_group varchar(200) NOT NULL,
    cron_expression varchar(120) NOT NULL,
    time_zone_id varchar(80),
    PRIMARY KEY (sched_name, trigger_name, trigger_group),
    FOREIGN KEY (sched_name, trigger_name, trigger_group)
        REFERENCES quartz.qrtz_triggers (sched_name, trigger_name, trigger_group)
);

CREATE TABLE quartz.qrtz_simprop_triggers (
    sched_name varchar(120) NOT NULL,
    trigger_name varchar(200) NOT NULL,
    trigger_group varchar(200) NOT NULL,
    str_prop_1 varchar(512) NULL,
    str_prop_2 varchar(512) NULL,
    str_prop_3 varchar(512) NULL,
    int_prop_1 int NULL,
    int_prop_2 int NULL,
    long_prop_1 bigint NULL,
    long_prop_2 bigint NULL,
    dec_prop_1 numeric(13, 4) NULL,
    dec_prop_2 numeric(13, 4) NULL,
    bool_prop_1 bool NULL,
    bool_prop_2 bool NULL,
    PRIMARY KEY (sched_name, trigger_name, trigger_group),
    FOREIGN KEY (sched_name, trigger_name, trigger_group)
        REFERENCES quartz.qrtz_triggers (sched_name, trigger_name, trigger_group)
);

CREATE TABLE quartz.qrtz_blob_triggers (
    sched_name varchar(120) NOT NULL,
    trigger_name varchar(200) NOT NULL,
    trigger_group varchar(200) NOT NULL,
    blob_data bytea NULL,
    PRIMARY KEY (sched_name, trigger_name, trigger_group),
    FOREIGN KEY (sched_name, trigger_name, trigger_group)
        REFERENCES quartz.qrtz_triggers (sched_name, trigger_name, trigger_group)
);

CREATE TABLE quartz.qrtz_calendars (
    sched_name varchar(120) NOT NULL,
    calendar_name varchar(200) NOT NULL,
    calendar bytea NOT NULL,
    PRIMARY KEY (sched_name, calendar_name)
);

CREATE TABLE quartz.qrtz_paused_trigger_grps (
    sched_name varchar(120) NOT NULL,
    trigger_group varchar(200) NOT NULL,
    PRIMARY KEY (sched_name, trigger_group)
);

CREATE TABLE quartz.qrtz_fired_triggers (
    sched_name varchar(120) NOT NULL,
    entry_id varchar(95) NOT NULL,
    trigger_name varchar(200) NOT NULL,
    trigger_group varchar(200) NOT NULL,
    instance_name varchar(200) NOT NULL,
    fired_time bigint NOT NULL,
    sched_time bigint NOT NULL,
    priority integer NOT NULL,
    state varchar(16) NOT NULL,
    job_name varchar(200) NULL,
    job_group varchar(200) NULL,
    is_nonconcurrent bool NULL,
    requests_recovery bool NULL,
    PRIMARY KEY (sched_name, entry_id)
);

CREATE TABLE quartz.qrtz_scheduler_state (
    sched_name varchar(120) NOT NULL,
    instance_name varchar(200) NOT NULL,
    last_checkin_time bigint NOT NULL,
    checkin_interval bigint NOT NULL,
    PRIMARY KEY (sched_name, instance_name)
);

CREATE TABLE quartz.qrtz_locks (
    sched_name varchar(120) NOT NULL,
    lock_name varchar(40) NOT NULL,
    PRIMARY KEY (sched_name, lock_name)
);

CREATE INDEX idx_qrtz_j_req_recovery ON quartz.qrtz_job_details (sched_name, requests_recovery);
CREATE INDEX idx_qrtz_j_grp ON quartz.qrtz_job_details (sched_name, job_group);
CREATE INDEX idx_qrtz_t_j ON quartz.qrtz_triggers (sched_name, job_name, job_group);
CREATE INDEX idx_qrtz_t_jg ON quartz.qrtz_triggers (sched_name, job_group);
CREATE INDEX idx_qrtz_t_c ON quartz.qrtz_triggers (sched_name, calendar_name);
CREATE INDEX idx_qrtz_t_g ON quartz.qrtz_triggers (sched_name, trigger_group);
CREATE INDEX idx_qrtz_t_state ON quartz.qrtz_triggers (sched_name, trigger_state);
CREATE INDEX idx_qrtz_t_n_state ON quartz.qrtz_triggers (sched_name, trigger_name, trigger_group, trigger_state);
CREATE INDEX idx_qrtz_t_n_g_state ON quartz.qrtz_triggers (sched_name, trigger_group, trigger_state);
CREATE INDEX idx_qrtz_t_next_fire_time ON quartz.qrtz_triggers (sched_name, next_fire_time);
CREATE INDEX idx_qrtz_t_nft_st ON quartz.qrtz_triggers (sched_name, trigger_state, next_fire_time);
CREATE INDEX idx_qrtz_t_nft_misfire ON quartz.qrtz_triggers (sched_name, misfire_instr, next_fire_time);
CREATE INDEX idx_qrtz_t_nft_st_misfire ON quartz.qrtz_triggers (sched_name, misfire_instr, next_fire_time, trigger_state);
CREATE INDEX idx_qrtz_t_nft_st_misfire_grp ON quartz.qrtz_triggers (sched_name, misfire_instr, next_fire_time, trigger_group, trigger_state);
CREATE INDEX idx_qrtz_ft_trig_inst_name ON quartz.qrtz_fired_triggers (sched_name, instance_name);
CREATE INDEX idx_qrtz_ft_inst_job_req_rcvry ON quartz.qrtz_fired_triggers (sched_name, instance_name, requests_recovery);
CREATE INDEX idx_qrtz_ft_j_g ON quartz.qrtz_fired_triggers (sched_name, job_name, job_group);
CREATE INDEX idx_qrtz_ft_jg ON quartz.qrtz_fired_triggers (sched_name, job_group);
CREATE INDEX idx_qrtz_ft_t_g ON quartz.qrtz_fired_triggers (sched_name, trigger_name, trigger_group);
CREATE INDEX idx_qrtz_ft_tg ON quartz.qrtz_fired_triggers (sched_name, trigger_group);

COMMENT ON SCHEMA quartz IS 'Quartz 调度持久化 schema，与业务表隔离。';
COMMENT ON TABLE quartz.qrtz_job_details IS 'Quartz 作业详情表。';
COMMENT ON COLUMN quartz.qrtz_job_details.sched_name IS '调度器实例名称。';
COMMENT ON COLUMN quartz.qrtz_job_details.job_name IS '作业名称。';
COMMENT ON COLUMN quartz.qrtz_job_details.job_group IS '作业分组。';
COMMENT ON COLUMN quartz.qrtz_job_details.description IS '作业描述。';
COMMENT ON COLUMN quartz.qrtz_job_details.job_class_name IS '作业实现类名。';
COMMENT ON COLUMN quartz.qrtz_job_details.is_durable IS '作业是否持久化。';
COMMENT ON COLUMN quartz.qrtz_job_details.is_nonconcurrent IS '作业是否禁止并发执行。';
COMMENT ON COLUMN quartz.qrtz_job_details.is_update_data IS '作业数据是否允许更新。';
COMMENT ON COLUMN quartz.qrtz_job_details.requests_recovery IS '失败后是否请求恢复。';
COMMENT ON COLUMN quartz.qrtz_job_details.job_data IS 'Quartz 作业数据字节。';
COMMENT ON TABLE quartz.qrtz_triggers IS 'Quartz 触发器表。';
COMMENT ON COLUMN quartz.qrtz_triggers.sched_name IS '调度器实例名称。';
COMMENT ON COLUMN quartz.qrtz_triggers.trigger_name IS '触发器名称。';
COMMENT ON COLUMN quartz.qrtz_triggers.trigger_group IS '触发器分组。';
COMMENT ON COLUMN quartz.qrtz_triggers.job_name IS '关联作业名称。';
COMMENT ON COLUMN quartz.qrtz_triggers.job_group IS '关联作业分组。';
COMMENT ON COLUMN quartz.qrtz_triggers.description IS '触发器描述。';
COMMENT ON COLUMN quartz.qrtz_triggers.next_fire_time IS '下次触发时间（毫秒时间戳）。';
COMMENT ON COLUMN quartz.qrtz_triggers.prev_fire_time IS '上次触发时间（毫秒时间戳）。';
COMMENT ON COLUMN quartz.qrtz_triggers.priority IS '触发优先级。';
COMMENT ON COLUMN quartz.qrtz_triggers.trigger_state IS '触发器状态。';
COMMENT ON COLUMN quartz.qrtz_triggers.trigger_type IS '触发器类型。';
COMMENT ON COLUMN quartz.qrtz_triggers.start_time IS '开始时间（毫秒时间戳）。';
COMMENT ON COLUMN quartz.qrtz_triggers.end_time IS '结束时间（毫秒时间戳）。';
COMMENT ON COLUMN quartz.qrtz_triggers.calendar_name IS '关联日历名称。';
COMMENT ON COLUMN quartz.qrtz_triggers.misfire_instr IS 'misfire 指令。';
COMMENT ON COLUMN quartz.qrtz_triggers.job_data IS '触发器作业数据字节。';
COMMENT ON TABLE quartz.qrtz_simple_triggers IS 'Quartz 简单触发器表。';
COMMENT ON COLUMN quartz.qrtz_simple_triggers.sched_name IS '调度器实例名称。';
COMMENT ON COLUMN quartz.qrtz_simple_triggers.trigger_name IS '触发器名称。';
COMMENT ON COLUMN quartz.qrtz_simple_triggers.trigger_group IS '触发器分组。';
COMMENT ON COLUMN quartz.qrtz_simple_triggers.repeat_count IS '重复次数。';
COMMENT ON COLUMN quartz.qrtz_simple_triggers.repeat_interval IS '重复间隔（毫秒）。';
COMMENT ON COLUMN quartz.qrtz_simple_triggers.times_triggered IS '已触发次数。';
COMMENT ON TABLE quartz.qrtz_cron_triggers IS 'Quartz Cron 触发器表。';
COMMENT ON COLUMN quartz.qrtz_cron_triggers.sched_name IS '调度器实例名称。';
COMMENT ON COLUMN quartz.qrtz_cron_triggers.trigger_name IS '触发器名称。';
COMMENT ON COLUMN quartz.qrtz_cron_triggers.trigger_group IS '触发器分组。';
COMMENT ON COLUMN quartz.qrtz_cron_triggers.cron_expression IS 'Cron 表达式。';
COMMENT ON COLUMN quartz.qrtz_cron_triggers.time_zone_id IS 'Cron 时区。';
COMMENT ON TABLE quartz.qrtz_simprop_triggers IS 'Quartz 简单属性触发器表。';
COMMENT ON COLUMN quartz.qrtz_simprop_triggers.sched_name IS '调度器实例名称。';
COMMENT ON COLUMN quartz.qrtz_simprop_triggers.trigger_name IS '触发器名称。';
COMMENT ON COLUMN quartz.qrtz_simprop_triggers.trigger_group IS '触发器分组。';
COMMENT ON COLUMN quartz.qrtz_simprop_triggers.str_prop_1 IS '字符串属性 1。';
COMMENT ON COLUMN quartz.qrtz_simprop_triggers.str_prop_2 IS '字符串属性 2。';
COMMENT ON COLUMN quartz.qrtz_simprop_triggers.str_prop_3 IS '字符串属性 3。';
COMMENT ON COLUMN quartz.qrtz_simprop_triggers.int_prop_1 IS '整数属性 1。';
COMMENT ON COLUMN quartz.qrtz_simprop_triggers.int_prop_2 IS '整数属性 2。';
COMMENT ON COLUMN quartz.qrtz_simprop_triggers.long_prop_1 IS '长整数属性 1。';
COMMENT ON COLUMN quartz.qrtz_simprop_triggers.long_prop_2 IS '长整数属性 2。';
COMMENT ON COLUMN quartz.qrtz_simprop_triggers.dec_prop_1 IS '小数属性 1。';
COMMENT ON COLUMN quartz.qrtz_simprop_triggers.dec_prop_2 IS '小数属性 2。';
COMMENT ON COLUMN quartz.qrtz_simprop_triggers.bool_prop_1 IS '布尔属性 1。';
COMMENT ON COLUMN quartz.qrtz_simprop_triggers.bool_prop_2 IS '布尔属性 2。';
COMMENT ON TABLE quartz.qrtz_blob_triggers IS 'Quartz 二进制触发器表。';
COMMENT ON COLUMN quartz.qrtz_blob_triggers.sched_name IS '调度器实例名称。';
COMMENT ON COLUMN quartz.qrtz_blob_triggers.trigger_name IS '触发器名称。';
COMMENT ON COLUMN quartz.qrtz_blob_triggers.trigger_group IS '触发器分组。';
COMMENT ON COLUMN quartz.qrtz_blob_triggers.blob_data IS '二进制触发器数据。';
COMMENT ON TABLE quartz.qrtz_calendars IS 'Quartz 日历表。';
COMMENT ON COLUMN quartz.qrtz_calendars.sched_name IS '调度器实例名称。';
COMMENT ON COLUMN quartz.qrtz_calendars.calendar_name IS '日历名称。';
COMMENT ON COLUMN quartz.qrtz_calendars.calendar IS '序列化日历数据。';
COMMENT ON TABLE quartz.qrtz_paused_trigger_grps IS 'Quartz 暂停触发器分组表。';
COMMENT ON COLUMN quartz.qrtz_paused_trigger_grps.sched_name IS '调度器实例名称。';
COMMENT ON COLUMN quartz.qrtz_paused_trigger_grps.trigger_group IS '暂停的触发器分组。';
COMMENT ON TABLE quartz.qrtz_fired_triggers IS 'Quartz 已触发触发器表。';
COMMENT ON COLUMN quartz.qrtz_fired_triggers.sched_name IS '调度器实例名称。';
COMMENT ON COLUMN quartz.qrtz_fired_triggers.entry_id IS '触发实例条目 ID。';
COMMENT ON COLUMN quartz.qrtz_fired_triggers.trigger_name IS '触发器名称。';
COMMENT ON COLUMN quartz.qrtz_fired_triggers.trigger_group IS '触发器分组。';
COMMENT ON COLUMN quartz.qrtz_fired_triggers.instance_name IS '调度器实例名称。';
COMMENT ON COLUMN quartz.qrtz_fired_triggers.fired_time IS '触发时间（毫秒时间戳）。';
COMMENT ON COLUMN quartz.qrtz_fired_triggers.sched_time IS '计划时间（毫秒时间戳）。';
COMMENT ON COLUMN quartz.qrtz_fired_triggers.priority IS '触发优先级。';
COMMENT ON COLUMN quartz.qrtz_fired_triggers.state IS '触发状态。';
COMMENT ON COLUMN quartz.qrtz_fired_triggers.job_name IS '关联作业名称。';
COMMENT ON COLUMN quartz.qrtz_fired_triggers.job_group IS '关联作业分组。';
COMMENT ON COLUMN quartz.qrtz_fired_triggers.is_nonconcurrent IS '是否禁止并发执行。';
COMMENT ON COLUMN quartz.qrtz_fired_triggers.requests_recovery IS '是否请求恢复。';
COMMENT ON TABLE quartz.qrtz_scheduler_state IS 'Quartz 调度器状态表。';
COMMENT ON COLUMN quartz.qrtz_scheduler_state.sched_name IS '调度器实例名称。';
COMMENT ON COLUMN quartz.qrtz_scheduler_state.instance_name IS '运行实例名称。';
COMMENT ON COLUMN quartz.qrtz_scheduler_state.last_checkin_time IS '最近心跳时间（毫秒时间戳）。';
COMMENT ON COLUMN quartz.qrtz_scheduler_state.checkin_interval IS '心跳间隔（毫秒）。';
COMMENT ON TABLE quartz.qrtz_locks IS 'Quartz 锁表。';
COMMENT ON COLUMN quartz.qrtz_locks.sched_name IS '调度器实例名称。';
COMMENT ON COLUMN quartz.qrtz_locks.lock_name IS '锁名称。';
