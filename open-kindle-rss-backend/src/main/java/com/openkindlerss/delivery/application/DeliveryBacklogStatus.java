package com.openkindlerss.delivery.application;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/**
 * 当前用户自动投递计划的跨窗口积压与人工释放状态。
 *
 * <p>只返回计数、时间与布尔值，不包含收件邮箱、文章内容、artifact 路径或凭据。
 *
 * @param observedAt             观测时间（UTC）
 * @param planConfigured         当前用户是否已配置投递计划
 * @param planEnabled            计划是否已启用
 * @param nextWindowStart        下一待处理原计划窗口起点（UTC），未配置/禁用/无游标时为空
 * @param nextWindowEnd          下一待处理原计划窗口终点（UTC），未配置/禁用/无游标时为空
 * @param maxBacklogWindows      配置允许自动追赶的最大积压窗口数
 * @param pendingWindows         当前已到期的未处理计划窗口数量
 * @param backlogHeld            是否因积压超过阈值而挂起自动窗口推进
 * @param backlogHoldSince       首次检测到积压并挂起的时间（UTC），可空
 * @param backlogReleasedThrough 最近人工释放允许处理的水位（UTC），可空
 * @param lastReleasedAt         当前用户最近一次人工释放时间（UTC），从未释放时为空
 * @author zhangjie
 */
@Schema(description = "自动投递跨窗口积压与人工释放状态")
public record DeliveryBacklogStatus(
    @Schema(description = "观测时间（UTC）")
    Instant observedAt,
    @Schema(description = "当前用户是否已配置投递计划")
    boolean planConfigured,
    @Schema(description = "投递计划是否已启用")
    boolean planEnabled,
    @Schema(description = "下一待处理原计划窗口起点（UTC），未配置/禁用/无游标时为空")
    Instant nextWindowStart,
    @Schema(description = "下一待处理原计划窗口终点（UTC），未配置/禁用/无游标时为空")
    Instant nextWindowEnd,
    @Schema(description = "允许自动追赶的最大到期积压窗口数")
    int maxBacklogWindows,
    @Schema(description = "当前已到期但尚未处理的计划窗口数量")
    int pendingWindows,
    @Schema(description = "是否因积压超过阈值而挂起自动窗口推进，等待人工确认释放")
    boolean backlogHeld,
    @Schema(description = "首次检测到积压并挂起的时间（UTC），可空")
    Instant backlogHoldSince,
    @Schema(description = "人工释放后允许处理的窗口终点水位（UTC），可空")
    Instant backlogReleasedThrough,
    @Schema(description = "最近一次人工释放时间（UTC），从未释放时为空")
    Instant lastReleasedAt) {
}
