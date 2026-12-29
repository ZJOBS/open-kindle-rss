package com.openkindlerss.operations.application;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/**
 * 一次清理 dry-run 或显式清理的结果摘要。
 *
 * <p>各类别保留期独立计算；dry-run 只返回候选数量与内部 UUID 列表，不删除或修改任何数据。
 * 响应不包含邮箱、令牌、文章内容或 artifact/临时文件存储路径。
 *
 * @param runId          本次清理运行 ID（写入审计表）
 * @param mode           模式：DRY_RUN 或 APPLY
 * @param triggerType    触发方式：MANUAL 或 SCHEDULED
 * @param runAt          本次运行开始时间（UTC）
 * @param batchSize      每个类别最多列出/处理的候选数量上限
 * @param loginTokens    过期登录令牌清理结果
 * @param sessions       过期或已撤销会话清理结果
 * @param pollRuns       已完成轮询记录清理结果
 * @param articleContents 符合条件的正文载荷清理结果
 * @param feedEntries    符合条件的 Feed 条目清理结果
 * @param artifacts      终态投递批次 EPUB artifact 清理结果
 * @param tempFiles      受控目录下遗留写入临时文件清理结果
 * @param totalCandidates 各类别候选总数之和
 * @param totalAffected  各类别实际处理数量之和；dry-run 恒为 0
 * @param failures       本次被隔离的单项异常总数
 * @author zhangjie
 */
@Schema(description = "数据、EPUB artifact 与受控临时文件清理运行结果摘要；dry-run 不删除任何数据")
public record CleanupRunReport(
    @Schema(description = "本次清理运行 ID（对应审计记录）") UUID runId,
    @Schema(description = "清理模式：DRY_RUN 只统计列出候选；APPLY 在显式确认后执行清理")
    CleanupMode mode,
    @Schema(description = "触发方式：MANUAL 由已认证操作者调用；SCHEDULED 由周期 dry-run 作业调用")
    CleanupTrigger triggerType,
    @Schema(description = "本次清理运行开始时间（UTC）") Instant runAt,
    @Schema(description = "每个类别最多列出/处理的候选数量上限") int batchSize,
    @Schema(description = "过期登录令牌清理结果") CleanupCategoryResult loginTokens,
    @Schema(description = "过期或已撤销会话清理结果") CleanupCategoryResult sessions,
    @Schema(description = "已完成轮询记录清理结果") CleanupCategoryResult pollRuns,
    @Schema(description = "超过保留期且未被收藏或未完成/UNCERTAIN 批次引用的正文载荷清理结果")
    CleanupCategoryResult articleContents,
    @Schema(description = "超过保留期且未被收藏、任何批次快照或进行中正文引用的 Feed 条目清理结果")
    CleanupCategoryResult feedEntries,
    @Schema(description = "超过保留期的终态投递批次 EPUB artifact 清理结果") CleanupCategoryResult artifacts,
    @Schema(description = "超过保留期的受控目录遗留写入临时文件清理结果（仅匹配本应用临时文件命名，不含路径）")
    CleanupCategoryResult tempFiles,
    @Schema(description = "各类别候选总数之和") int totalCandidates,
    @Schema(description = "各类别实际处理数量之和；dry-run 恒为 0") int totalAffected,
    @Schema(description = "本次被隔离的单项异常总数") int failures) {
}
