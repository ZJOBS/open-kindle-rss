package com.openkindlerss.delivery.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * 自动投递跨窗口积压人工释放审计记录，映射 {@code app.delivery_backlog_release}。
 *
 * <p>只记录释放动作的元数据，不包含收件邮箱、文章内容或 artifact 路径。
 *
 * @param id              审计记录主键
 * @param userId          所属用户
 * @param planVersion     执行释放时的计划版本号
 * @param releasedThrough 释放水位（UTC），仅允许处理窗口终点不晚于该水位的积压窗口
 * @param pendingWindows  释放时尚未处理的到期窗口数量
 * @param actorUserId     执行释放操作的用户
 * @param releasedAt      释放时间（UTC）
 * @author zhangjie
 */
public record DeliveryBacklogRelease(
    UUID id,
    UUID userId,
    int planVersion,
    Instant releasedThrough,
    int pendingWindows,
    UUID actorUserId,
    Instant releasedAt) {

    public DeliveryBacklogRelease {
        if (id == null || userId == null || actorUserId == null) {
            throw new IllegalArgumentException("delivery backlog release identifiers must not be null");
        }
        if (planVersion < 1) {
            throw new IllegalArgumentException("planVersion must be positive");
        }
        if (releasedThrough == null || releasedAt == null) {
            throw new IllegalArgumentException("delivery backlog release times must not be null");
        }
        if (pendingWindows < 1) {
            throw new IllegalArgumentException("pendingWindows must be positive");
        }
    }
}
