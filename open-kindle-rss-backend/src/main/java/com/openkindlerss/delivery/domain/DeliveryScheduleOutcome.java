package com.openkindlerss.delivery.domain;

/**
 * 自动投递窗口处理结果，映射 {@code app.delivery_schedule_run.outcome}。
 *
 * <p>空窗口同样记录为 {@code WINDOW_EMPTY}，避免调度游标推进时静默丢失窗口决策；
 * 命中自动批次唯一键时记录 {@code BATCH_EXISTING}，不重复写入条目快照。
 *
 * @author zhangjie
 */
public enum DeliveryScheduleOutcome {
    /** 本次窗口新建了 SCHEDULED 批次。 */
    BATCH_CREATED,
    /** 同一用户、窗口与计划版本已有批次，返回既有批次。 */
    BATCH_EXISTING,
    /** 窗口内没有通过订阅与过滤规则的候选条目，未创建批次，但保留显式决策记录。 */
    WINDOW_EMPTY
}
