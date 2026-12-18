package com.openkindlerss.catalog.application;

import java.util.UUID;

/**
 * 目录条目：共享源加上当前用户的订阅标记。
 *
 * @param source         共享源应用层快照
 * @param subscribed     当前用户是否已订阅
 * @param subscriptionId 当前用户的订阅 ID，未订阅时为空
 * @author zhangjie
 */
public record CatalogItem(FeedSourceInfo source, boolean subscribed, UUID subscriptionId) {
}
