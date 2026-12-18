package com.openkindlerss.subscription.application;

import com.openkindlerss.subscription.domain.Subscription;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 订阅持久化端口；所有读取和修改都必须带当前用户 ID，防止越权访问。
 *
 * @author zhangjie
 */
public interface SubscriptionStore {

    /**
     * 列出当前用户的全部订阅（包含禁用项）。
     */
    List<Subscription> listForUser(UUID userId);

    /**
     * 按订阅 ID 和用户 ID 查找；不存在或不属于该用户时返回空。
     */
    Optional<Subscription> findOwned(UUID id, UUID userId);

    /**
     * 按用户和共享源查找唯一订阅。
     */
    Optional<Subscription> findByUserAndSource(UUID userId, UUID feedSourceId);

    /**
     * 创建订阅；唯一约束冲突时抛出 409 ALREADY_SUBSCRIBED。
     */
    Subscription create(SubscriptionDraft draft);

    /**
     * 更新属于指定用户的订阅字段。
     */
    Subscription update(UUID id, UUID userId, boolean enabled, String displayName, Instant now);

    /**
     * 删除属于指定用户的订阅；返回是否实际删除。
     */
    boolean delete(UUID id, UUID userId);

    /**
     * 统计共享源下的条目数，用于订阅状态页。
     */
    long countEntries(UUID feedSourceId);
}
