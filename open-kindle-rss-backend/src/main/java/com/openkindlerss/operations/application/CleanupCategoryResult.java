package com.openkindlerss.operations.application;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.UUID;

/**
 * 单个清理类别的候选与处理结果。
 *
 * <p>候选对象仅以内部 UUID 标识，不包含正文、邮箱、令牌或 artifact 存储路径。
 *
 * @param candidateCount 符合条件的候选总数
 * @param candidateIds   本次按清理顺序列出/处理的最多批量上限个候选 UUID
 * @param truncated      候选总数是否超过本次批量上限
 * @param affectedCount  本次实际删除/清理/标记的数量；dry-run 恒为 0
 * @param failedCount    本次被隔离的单项异常数量
 * @author zhangjie
 */
@Schema(description = "单个清理类别的候选与处理结果；仅含内部 UUID 与计数")
public record CleanupCategoryResult(
    @Schema(description = "符合条件的候选总数") int candidateCount,
    @Schema(description = "本次最多列出/处理的候选对象 UUID 列表（按最早到期/完成/更新时间排序）")
    List<UUID> candidateIds,
    @Schema(description = "候选总数是否超过本次批量上限") boolean truncated,
    @Schema(description = "本次实际删除/清理/标记的数量；dry-run 恒为 0") int affectedCount,
    @Schema(description = "本次被隔离的单项异常数量") int failedCount) {

    public CleanupCategoryResult {
        candidateIds = candidateIds == null ? List.of() : List.copyOf(candidateIds);
    }
}
