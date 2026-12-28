package com.openkindlerss.operations.application;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 各自动作业与配置开关的当前启用状态。
 *
 * <p>仅反映配置开关值，不代表任务刚刚执行成功；用于区分“作业被配置关闭”与“Quartz 不运行”。
 *
 * @param pollingEnabled             是否启用自动 Feed 轮询
 * @param contentFetchEnabled        是否启用自动正文抓取
 * @param deliveryAutomationEnabled  是否启用自动投递计划调度
 * @param deliveryAutoSendEnabled    是否启用自动投递发送
 * @param recoveryEnabled            是否注册周期恢复作业
 * @param cleanupEnabled             是否注册周期清理 dry-run 作业
 * @author zhangjie
 */
@Schema(description = "自动轮询、正文抓取、自动投递、自动发送、周期恢复与周期清理配置开关状态")
public record AutomationFlags(
    @Schema(description = "是否启用自动 Feed 轮询调度") boolean pollingEnabled,
    @Schema(description = "是否启用自动正文抓取调度") boolean contentFetchEnabled,
    @Schema(description = "是否启用自动投递计划调度") boolean deliveryAutomationEnabled,
    @Schema(description = "是否启用自动投递发送；仅在投递调度启用时可为 true") boolean deliveryAutoSendEnabled,
    @Schema(description = "是否注册周期恢复作业") boolean recoveryEnabled,
    @Schema(description = "是否注册周期清理 dry-run 作业") boolean cleanupEnabled) {
}
