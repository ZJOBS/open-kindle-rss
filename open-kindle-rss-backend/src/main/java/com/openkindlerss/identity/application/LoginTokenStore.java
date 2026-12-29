package com.openkindlerss.identity.application;

import com.openkindlerss.identity.domain.LoginTokenDeliveryStatus;

import java.time.Instant;
import java.util.List;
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

    /**
     * 统计在指定截止时间前已过期的登录令牌数量，供清理 dry-run 与执行使用。
     */
    int countExpiredBefore(Instant cutoff);

    /**
     * 按最早过期优先列出最多 {@code limit} 个已过期登录令牌主键。
     */
    List<UUID> findExpiredIdsBefore(Instant cutoff, int limit);

    /**
     * 仅删除指定主键中仍在截止时间前已过期的登录令牌，返回实际删除数量。
     */
    int deleteExpiredByIds(List<UUID> tokenIds, Instant cutoff);

    /**
     * 统计指定用户的全部登录令牌数量，供隐私删除预检使用。
     */
    int countByUserId(UUID userId);

    /**
     * 删除指定用户的全部登录令牌，返回实际删除数量。
     */
    int deleteByUserId(UUID userId);
}
