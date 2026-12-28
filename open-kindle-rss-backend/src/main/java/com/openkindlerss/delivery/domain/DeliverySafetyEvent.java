package com.openkindlerss.delivery.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * 自动投递安全门控审计事件，映射 {@code app.delivery_safety_event}。
 *
 * <p>事件记录当时全局 {@code UNCERTAIN}/{@code SENDING} 批次数量，不包含收件邮箱、正文、
 * 异常细节或 secret。系统事件操作者为空；人工暂停/恢复必须带操作者。
 *
 * @param id                  事件主键
 * @param eventType           事件类型
 * @param actorUserId         人工操作者用户 ID，系统事件为空
 * @param pauseReason         暂停原因，人工恢复事件为空
 * @param uncertainBatchCount 事件发生时 UNCERTAIN 批次数量快照
 * @param sendingBatchCount   事件发生时 SENDING 批次数量快照
 * @param occurredAt          事件发生时间（UTC）
 * @author zhangjie
 */
public record DeliverySafetyEvent(
    UUID id,
    DeliverySafetyEventType eventType,
    UUID actorUserId,
    DeliverySafetyPauseReason pauseReason,
    int uncertainBatchCount,
    int sendingBatchCount,
    Instant occurredAt) {

    public DeliverySafetyEvent {
        if (id == null || eventType == null || occurredAt == null) {
            throw new IllegalArgumentException("id, eventType and occurredAt must not be null");
        }
        if (uncertainBatchCount < 0 || sendingBatchCount < 0) {
            throw new IllegalArgumentException("batch count snapshots must not be negative");
        }
        boolean manual = eventType == DeliverySafetyEventType.MANUAL_PAUSE
            || eventType == DeliverySafetyEventType.MANUAL_RESUME;
        if (manual && actorUserId == null) {
            throw new IllegalArgumentException("Manual safety event requires actorUserId");
        }
        if (!manual && actorUserId != null) {
            throw new IllegalArgumentException("System safety event must not carry actorUserId");
        }
        if (eventType == DeliverySafetyEventType.MANUAL_RESUME && pauseReason != null) {
            throw new IllegalArgumentException("Manual resume event must not carry pauseReason");
        }
        if (eventType != DeliverySafetyEventType.MANUAL_RESUME && pauseReason == null) {
            throw new IllegalArgumentException("Pause safety event requires pauseReason");
        }
    }
}
