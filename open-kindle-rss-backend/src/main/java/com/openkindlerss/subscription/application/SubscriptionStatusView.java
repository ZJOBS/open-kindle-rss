package com.openkindlerss.subscription.application;

/**
 * 订阅最近状态：订阅展示模型加上当前共享源的条目总数。
 *
 * @param subscription 订阅与源信息
 * @param entryCount   共享源已入库条目数
 * @author zhangjie
 */
public record SubscriptionStatusView(SubscriptionView subscription, long entryCount) {
}
