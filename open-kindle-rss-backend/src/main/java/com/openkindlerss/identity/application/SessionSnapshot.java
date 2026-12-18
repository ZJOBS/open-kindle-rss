package com.openkindlerss.identity.application;

import java.time.Instant;
import java.util.UUID;

/**
 * 校验浏览器会话时读取的会话快照。
 *
 * @param id         会话主键
 * @param userId     所属用户 ID
 * @param expiresAt  过期时间（UTC）
 * @param lastSeenAt 最近活跃时间（UTC）
 * @param revokedAt  撤销时间（UTC），为空表示尚未撤销
 * @author zhangjie
 */
public record SessionSnapshot(
    UUID id, UUID userId, Instant expiresAt, Instant lastSeenAt, Instant revokedAt) {
}
