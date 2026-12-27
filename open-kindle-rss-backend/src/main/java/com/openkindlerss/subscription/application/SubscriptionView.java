package com.openkindlerss.subscription.application;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * 订阅列表/详情展示模型，组合订阅设置与共享源的展示和轮询信息。
 *
 * @author zhangjie
 */
@Schema(description = "订阅展示模型，组合订阅设置与共享来源信息")
public record SubscriptionView(
    @Schema(description = "订阅主键", format = "uuid") UUID id,
    @Schema(description = "共享来源主键", format = "uuid") UUID feedSourceId,
    @Schema(description = "规范化后的 Feed 地址") String feedUrl,
    @Schema(description = "来源站点主页，可为空") String siteUrl,
    @Schema(description = "来源标题，可为空") String title,
    @Schema(description = "来源描述，可为空") String description,
    @Schema(description = "订阅是否启用") boolean enabled,
    @Schema(description = "用户设置的显示名称，可为空") String displayName,
    @Schema(description = "分组 ID，可为空", format = "uuid") UUID groupId,
    @Schema(description = "来源状态，例如 ACTIVE、DISABLED、INVALID") String feedStatus,
    @Schema(description = "轮询状态，例如 IDLE、POLLING、RETRY_WAIT") String pollStatus,
    @Schema(description = "最近轮询时间，可为空") Instant lastPolledAt,
    @Schema(description = "下次计划轮询时间，可为空") Instant nextPollAt,
    @Schema(description = "连续失败次数") int failureCount,
    @Schema(description = "最近失败错误码，可为空") String lastErrorCode,
    @Schema(description = "创建时间（UTC）") Instant createdAt,
    @Schema(description = "最近更新时间（UTC）") Instant updatedAt) {
}
