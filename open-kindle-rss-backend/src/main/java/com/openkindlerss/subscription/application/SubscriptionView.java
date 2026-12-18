package com.openkindlerss.subscription.application;

import java.time.Instant;
import java.util.UUID;

/**
 * 订阅列表/详情展示模型，组合订阅设置与共享源的展示和轮询信息。
 */
public record SubscriptionView(
        UUID id,
        UUID feedSourceId,
        String feedUrl,
        String siteUrl,
        String title,
        String description,
        boolean enabled,
        String displayName,
        UUID groupId,
        String feedStatus,
        String pollStatus,
        Instant lastPolledAt,
        Instant nextPollAt,
        int failureCount,
        String lastErrorCode,
        Instant createdAt,
        Instant updatedAt) {
}
