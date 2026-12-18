package com.openkindlerss.identity.application;

import com.openkindlerss.identity.domain.LoginTokenDeliveryStatus;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * @author zhangjie
 */
public interface LoginTokenStore {

    UUID create(LoginTokenDraft draft);

    void updateDeliveryStatus(UUID tokenId, LoginTokenDeliveryStatus status);

    Optional<LoginTokenSnapshot> findByTokenHash(byte[] tokenHash);

    /**
     * 原子消费未过期且未使用的令牌；返回 {@code false} 表示已被其他请求消费、已过期或不存在。
     */
    boolean consume(UUID tokenId, Instant now);
}
