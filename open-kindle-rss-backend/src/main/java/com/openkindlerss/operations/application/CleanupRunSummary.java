package com.openkindlerss.operations.application;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/**
 * 最近一次清理运行审计摘要。
 *
 * <p>只读取审计表中的运行元数据与汇总计数，不包含候选 UUID、操作者邮箱、正文、令牌或
 * artifact 存储路径。
 *
 * @param runId           清理运行 ID
 * @param mode            清理模式
 * @param triggerType     触发方式
 * @param startedAt       开始时间（UTC）
 * @param finishedAt      结束时间（UTC）
 * @param totalCandidates 各类别候选总数之和
 * @param totalAffected   各类别实际处理数量之和
 * @param failures        本次被隔离的异常数量
 * @author zhangjie
 */
@Schema(description = "最近一次清理运行审计摘要；仅元数据与汇总计数")
public record CleanupRunSummary(
    @Schema(description = "清理运行 ID") UUID runId,
    @Schema(description = "清理模式：DRY_RUN 只统计列出候选；APPLY 显式确认后执行清理") CleanupMode mode,
    @Schema(description = "触发方式：MANUAL 操作者调用 API；SCHEDULED 周期 dry-run 作业") CleanupTrigger triggerType,
    @Schema(description = "清理运行开始时间（UTC）") Instant startedAt,
    @Schema(description = "清理运行结束时间（UTC）") Instant finishedAt,
    @Schema(description = "各类别候选总数之和") long totalCandidates,
    @Schema(description = "各类别实际处理数量之和") long totalAffected,
    @Schema(description = "本次被隔离的单项异常总数") int failures) {
}
