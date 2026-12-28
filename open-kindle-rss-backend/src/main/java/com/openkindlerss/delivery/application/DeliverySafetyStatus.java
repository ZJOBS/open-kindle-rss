package com.openkindlerss.delivery.application;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/**
 * 自动投递安全门控状态与当前用户投递批次统计快照。
 *
 * <p>安全门控为实例级开关，默认暂停；批次统计按当前会话用户隔离。响应不包含收件邮箱、
 * 文章内容、artifact 路径或 SMTP 配置。
 *
 * @param autoDeliveryPaused 自动投递是否暂停；为 true 时自动计划扫描、自动构建与自动发送均跳过
 * @param pauseReason        当前暂停原因；恢复后为空
 * @param pausedAt           当前暂停开始时间（UTC），恢复后为空
 * @param updatedAt          最近状态更新时间（UTC）
 * @param lastResumedAt      最近一次人工恢复时间（UTC），可为空
 * @param batchCounts        当前用户各状态投递批次数量
 * @author zhangjie
 */
@Schema(description = "自动投递安全门控状态与当前用户投递批次状态统计")
public record DeliverySafetyStatus(
    @Schema(description = "自动投递是否暂停；为 true 时自动计划扫描、自动构建与自动发送均跳过")
    boolean autoDeliveryPaused,
    @Schema(description = "当前暂停原因：INITIAL_SAFE_DEFAULT、BACKUP_RESTORE_SUSPECTED 或 MANUAL_PAUSE；恢复后为空")
    String pauseReason,
    @Schema(description = "当前暂停开始时间（UTC），恢复后为空")
    Instant pausedAt,
    @Schema(description = "最近状态更新时间（UTC）")
    Instant updatedAt,
    @Schema(description = "最近一次人工恢复时间（UTC），可为空")
    Instant lastResumedAt,
    @Schema(description = "当前用户各状态投递批次数量")
    DeliveryBatchCounts batchCounts) {
}
