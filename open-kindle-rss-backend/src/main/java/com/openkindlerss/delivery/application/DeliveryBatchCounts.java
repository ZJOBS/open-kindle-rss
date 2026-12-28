package com.openkindlerss.delivery.application;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 当前用户各状态投递批次数量统计。
 *
 * <p>仅返回计数，不包含批次内容、收件邮箱、artifact 路径或 SMTP 信息；用于运维安全门控
 * 页面核查积压批次，不改变任何批次状态。
 *
 * @author zhangjie
 */
@Schema(description = "各状态投递批次数量统计")
public record DeliveryBatchCounts(
    @Schema(description = "PLANNED 状态批次数量") int planned,
    @Schema(description = "BUILDING 状态批次数量") int building,
    @Schema(description = "READY 状态批次数量") int ready,
    @Schema(description = "SENDING 状态批次数量") int sending,
    @Schema(description = "SENT 状态批次数量") int sent,
    @Schema(description = "PARTIAL 状态批次数量") int partial,
    @Schema(description = "FAILED 状态批次数量") int failed,
    @Schema(description = "UNCERTAIN 状态批次数量；需人工核查且不会自动重发") int uncertain,
    @Schema(description = "CANCELLED 状态批次数量") int cancelled) {
}
