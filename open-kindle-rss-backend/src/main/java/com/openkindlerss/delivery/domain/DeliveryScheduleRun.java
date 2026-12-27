package com.openkindlerss.delivery.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * 自动投递计划窗口处理记录，映射 {@code app.delivery_schedule_run}。
 *
 * @param id          记录主键
 * @param userId      所属用户
 * @param planVersion 处理窗口时使用的计划版本号
 * @param windowStart 被处理窗口起点（含，UTC）
 * @param windowEnd   被处理窗口终点（不含，UTC），同时是计划触发边界
 * @param outcome     处理结果
 * @param batchId     关联批次 ID；空窗口时为空
 * @param processedAt 实际处理时间（UTC）
 * @author zhangjie
 */
public record DeliveryScheduleRun(
    UUID id,
    UUID userId,
    int planVersion,
    Instant windowStart,
    Instant windowEnd,
    DeliveryScheduleOutcome outcome,
    UUID batchId,
    Instant processedAt) {

    public DeliveryScheduleRun {
        if (id == null || userId == null || windowStart == null || windowEnd == null
            || outcome == null || processedAt == null) {
            throw new IllegalArgumentException(
                "Delivery schedule run required fields must not be null");
        }
        if (planVersion <= 0) {
            throw new IllegalArgumentException("Delivery schedule run plan version must be positive");
        }
        if (!windowEnd.isAfter(windowStart)) {
            throw new IllegalArgumentException(
                "Delivery schedule run window must end after it starts");
        }
        boolean empty = outcome == DeliveryScheduleOutcome.WINDOW_EMPTY;
        if (empty != (batchId == null)) {
            throw new IllegalArgumentException(
                "Delivery schedule run batch id must be present only for batch outcomes");
        }
    }
}
