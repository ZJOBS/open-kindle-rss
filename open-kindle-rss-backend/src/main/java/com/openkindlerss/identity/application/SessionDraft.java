package com.openkindlerss.identity.application;

import java.time.Instant;
import java.util.UUID;

/**
 * 创建浏览器会话所需的数据；只保存会话令牌哈希，不保存原始令牌。
 *
 * @author zhangjie
 */
public record SessionDraft(
    UUID userId,
    byte[] sessionHash,
    Instant createdAt,
    Instant expiresAt,
    Instant lastSeenAt) {
}
