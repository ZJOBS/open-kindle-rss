package com.openkindlerss.subscription.application;

import java.util.UUID;

/**
 * 订阅删除前的业务层数据清理端口。
 *
 * <p>实现类在订阅删除事务内、删除订阅记录之前被调用，用于按业务规则清理限定到该订阅的数据，
 * 代替数据库外键级联删除。实现必须只删除属于指定用户且限定到指定订阅的数据。
 *
 * @author zhangjie
 */
public interface SubscriptionDeletionHandler {

    /**
     * 删除限定到指定订阅的数据；在订阅删除事务内执行，抛出异常时整个删除事务回滚。
     *
     * @param userId         订阅所属用户 ID
     * @param subscriptionId 即将删除的订阅 ID
     */
    void deleteScopedData(UUID userId, UUID subscriptionId);
}
