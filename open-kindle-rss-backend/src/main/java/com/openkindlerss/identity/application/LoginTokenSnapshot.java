package com.openkindlerss.identity.application;

import java.time.Instant;
import java.util.UUID;

/**
 * 校验 magic link 时读取的登录令牌快照。
 *
 * @param id         令牌主键
 * @param userId     所属用户 ID
 * @param expiresAt  过期时间（UTC）
 * @param consumedAt 消费时间（UTC），为空表示尚未使用
 * @author zhangjie
 */
public record LoginTokenSnapshot(UUID id, UUID userId, Instant expiresAt, Instant consumedAt) {
}
