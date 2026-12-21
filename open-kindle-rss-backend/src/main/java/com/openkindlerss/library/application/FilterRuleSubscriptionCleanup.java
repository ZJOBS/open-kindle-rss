package com.openkindlerss.library.application;

import com.openkindlerss.subscription.application.SubscriptionDeletionHandler;

import java.util.UUID;

import org.springframework.stereotype.Service;

/**
 * 订阅删除时的过滤规则清理实现。
 *
 * <p>在订阅删除事务内删除当前用户限定到该订阅的过滤规则；用户级全局规则（subscription_id 为空）
 * 不受影响。这里通过业务层清理而不是数据库外键级联删除。
 *
 * @author zhangjie
 */
@Service
public class FilterRuleSubscriptionCleanup implements SubscriptionDeletionHandler {

    private final FilterRuleStore rules;

    public FilterRuleSubscriptionCleanup(FilterRuleStore rules) {
        this.rules = rules;
    }

    @Override
    public void deleteScopedData(UUID userId, UUID subscriptionId) {
        rules.deleteScopedToSubscription(userId, subscriptionId);
    }
}
