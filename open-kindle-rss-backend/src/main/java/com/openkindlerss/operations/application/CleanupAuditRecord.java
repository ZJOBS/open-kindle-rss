package com.openkindlerss.operations.application;

import java.time.Instant;
import java.util.UUID;

/**
 * 写入清理运行审计表的一次运行记录。
 *
 * @param runId           清理运行 ID
 * @param mode            清理模式
 * @param triggerType     触发方式
 * @param actorUserId     手动触发的操作者用户 ID；周期作业为空
 * @param batchSize       每类候选批量上限
 * @param startedAt       开始时间（UTC）
 * @param finishedAt      结束时间（UTC）
 * @param report          清理结果摘要（提供各类别候选与实际处理计数）
 * @author zhangjie
 */
public record CleanupAuditRecord(
    UUID runId,
    CleanupMode mode,
    CleanupTrigger triggerType,
    UUID actorUserId,
    int batchSize,
    Instant startedAt,
    Instant finishedAt,
    CleanupRunReport report) {

    public CleanupAuditRecord {
        if (runId == null || mode == null || triggerType == null
            || startedAt == null || finishedAt == null || report == null) {
            throw new IllegalArgumentException("cleanup audit fields must not be null");
        }
        if (triggerType == CleanupTrigger.MANUAL && actorUserId == null) {
            throw new IllegalArgumentException("manual cleanup audit requires actorUserId");
        }
        if (triggerType == CleanupTrigger.SCHEDULED && actorUserId != null) {
            throw new IllegalArgumentException("scheduled cleanup audit must not set actorUserId");
        }
    }
}
