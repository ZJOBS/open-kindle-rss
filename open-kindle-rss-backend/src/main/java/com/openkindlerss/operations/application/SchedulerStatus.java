package com.openkindlerss.operations.application;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/**
 * Quartz 调度器运行状态摘要。
 *
 * <p>{@code running} 仅在调度器已启动、未关闭且不处于待机模式时为 true；当调度器不可用或查询
 * 失败时返回 false 与零计数，避免状态端点失败并让“Quartz 不运行”可见。
 *
 * @param running                调度器是否正在运行
 * @param registeredJobCount     已注册持久化作业数量
 * @param registeredTriggerCount 已注册触发器数量
 * @param earliestNextFireAt     所有触发器中最早的下一触发时间（UTC）；无触发器或不可读时为空
 * @author zhangjie
 */
@Schema(description = "Quartz 调度器运行状态、作业/触发器计数与最早下一触发时间摘要")
public record SchedulerStatus(
    @Schema(description = "Quartz 调度器是否已启动、未关闭且不处于待机模式") boolean running,
    @Schema(description = "已注册持久化作业数量") int registeredJobCount,
    @Schema(description = "已注册触发器数量") int registeredTriggerCount,
    @Schema(description = "所有触发器中最早的下一触发时间（UTC）；无触发器或不可读时为空")
    Instant earliestNextFireAt) {
}
