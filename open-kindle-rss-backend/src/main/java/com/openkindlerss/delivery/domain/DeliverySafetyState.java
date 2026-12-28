package com.openkindlerss.delivery.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * 自动投递安全门控状态快照，映射单例表 {@code app.delivery_safety_state}。
 *
 * <p>暂停时 {@code pauseReason} 与 {@code pausedAt} 非空；恢复后二者为空并记录最近恢复
 * 时间与操作者。所有时间均为 UTC。
 *
 * @param paused                自动投递是否暂停
 * @param pauseReason           当前暂停原因，恢复后为空
 * @param pausedAt              当前暂停开始时间，恢复后为空
 * @param updatedAt             最近状态更新时间
 * @param lastResumedAt         最近人工恢复时间，可空
 * @param lastResumedByUserId   最近人工恢复操作者用户 ID，可空
 * @author zhangjie
 */
public record DeliverySafetyState(
    boolean paused,
    DeliverySafetyPauseReason pauseReason,
    Instant pausedAt,
    Instant updatedAt,
    Instant lastResumedAt,
    UUID lastResumedByUserId) {

    public DeliverySafetyState {
        if (paused && (pauseReason == null || pausedAt == null)) {
            throw new IllegalArgumentException(
                "Paused delivery safety state requires pauseReason and pausedAt");
        }
        if (!paused && (pauseReason != null || pausedAt != null)) {
            throw new IllegalArgumentException(
                "Resumed delivery safety state must not carry pauseReason or pausedAt");
        }
        if (updatedAt == null) {
            throw new IllegalArgumentException("updatedAt must not be null");
        }
    }
}
