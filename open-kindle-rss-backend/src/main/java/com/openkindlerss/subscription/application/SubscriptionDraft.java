package com.openkindlerss.subscription.application;

import java.time.Instant;
import java.util.UUID;

/**
 * 创建订阅所需的字段。
 *
 * @param userId       所属用户
 * @param feedSourceId 订阅的共享源
 * @param enabled      是否启用
 * @param displayName  自定义显示名称，可空
 * @param now          创建/更新时间（UTC）
 * @author zhangjie
 */
public record SubscriptionDraft(
    UUID userId, UUID feedSourceId, boolean enabled, String displayName, Instant now) {
}
