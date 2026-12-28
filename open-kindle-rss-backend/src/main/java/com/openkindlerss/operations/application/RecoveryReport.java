package com.openkindlerss.operations.application;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * 一次恢复扫描的结果摘要。
 *
 * <p>只包含租约与批次计数及失败数，不包含用户邮箱、文章内容、artifact 路径或 SMTP 凭据。
 * 过期轮询/正文/构建租约只统计报告，由既有领取查询回收；过期发送批次由恢复作业保守核对为
 * {@code UNCERTAIN}，不自动重发。
 *
 * @param runAt                       本次恢复扫描时间（UTC）
 * @param stalePollLeases             过期或缺失租约的 POLLING Feed 源数量
 * @param staleContentLeases          过期或缺失租约的 FETCHING 正文任务数量
 * @param staleBuildLeases            过期或缺失租约的 BUILDING 投递批次数量
 * @param staleSendingLeases          本次扫描到的过期或缺失租约 SENDING 批次数量（受批量上限约束）
 * @param reconciledSendingBatches    本次保守核对转为 UNCERTAIN 的批次数
 * @param failures                    恢复扫描中被隔离的异常数量
 * @author zhangjie
 */
@Schema(description = "恢复作业单次扫描结果摘要；不包含邮箱、正文、存储路径或凭据")
public record RecoveryReport(
    @Schema(description = "本次恢复扫描时间（UTC）") Instant runAt,
    @Schema(description = "过期或缺失租约的 POLLING Feed 源数量") int stalePollLeases,
    @Schema(description = "过期或缺失租约的 FETCHING 正文任务数量") int staleContentLeases,
    @Schema(description = "过期或缺失租约的 BUILDING 投递批次数量") int staleBuildLeases,
    @Schema(description = "本次扫描到的过期或缺失租约 SENDING 批次数量") int staleSendingLeases,
    @Schema(description = "本次保守核对转为 UNCERTAIN 的发送批次数") int reconciledSendingBatches,
    @Schema(description = "本次恢复扫描中被隔离的异常数量") int failures) {
}
