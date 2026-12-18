package com.openkindlerss.subscription.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * 用户对共享 Feed 源的订阅关系。
 *
 * @param id           订阅主键
 * @param userId       所属用户
 * @param feedSourceId 订阅的共享源
 * @param enabled      是否启用
 * @param displayName  用户自定义显示名称，可空
 * @param groupId      所属分组，可空（首版分组能力未启用）
 * @param createdAt    创建时间（UTC）
 * @param updatedAt    最近更新时间（UTC）
 * @author zhangjie
 */
public record Subscription(
    UUID id,
    UUID userId,
    UUID feedSourceId,
    boolean enabled,
    String displayName,
    UUID groupId,
    Instant createdAt,
    Instant updatedAt) {
}
