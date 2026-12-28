package com.openkindlerss.catalog.application;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Feed 源实例级状态与轮询积压摘要。
 *
 * <p>只包含来源状态、轮询状态、失败来源与过期租约计数，不包含 Feed URL、标题、
 * 文章内容或用户订阅信息。
 *
 * @param totalSources        共享 Feed 源总数
 * @param activeSources       状态为 ACTIVE 的共享源数量
 * @param disabledSources     状态为 DISABLED 的共享源数量
 * @param invalidSources      状态为 INVALID 的共享源数量
 * @param idleSources         轮询状态为 IDLE 的共享源数量
 * @param pollingSources      轮询状态为 POLLING 的共享源数量
 * @param retryWaitSources    轮询状态为 RETRY_WAIT 的共享源数量
 * @param sourcesWithFailures failure_count 大于 0 的共享源数量
 * @param stalePollingLeases  处于 POLLING 但轮询租约已过期或缺失的共享源数量
 * @author zhangjie
 */
@Schema(description = "Feed 源状态与轮询失败/过期租约摘要；仅含计数")
public record FeedSourceStatusSummary(
    @Schema(description = "共享 Feed 源总数") int totalSources,
    @Schema(description = "状态为 ACTIVE 的共享源数量") int activeSources,
    @Schema(description = "状态为 DISABLED 的共享源数量") int disabledSources,
    @Schema(description = "状态为 INVALID 的共享源数量") int invalidSources,
    @Schema(description = "轮询状态为 IDLE 的共享源数量") int idleSources,
    @Schema(description = "轮询状态为 POLLING 的共享源数量") int pollingSources,
    @Schema(description = "轮询状态为 RETRY_WAIT 的共享源数量") int retryWaitSources,
    @Schema(description = "failure_count 大于 0 的共享源数量") int sourcesWithFailures,
    @Schema(description = "处于 POLLING 但轮询租约已过期或缺失的共享源数量") int stalePollingLeases) {
}
