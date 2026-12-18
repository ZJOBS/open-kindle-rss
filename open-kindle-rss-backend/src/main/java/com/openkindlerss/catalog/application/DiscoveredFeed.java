package com.openkindlerss.catalog.application;

/**
 * 手动 URL 发现结果。
 *
 * @author zhangjie
 * @param source  已写入目录的共享源应用层快照
 * @param created 是否为本次新建
 */
public record DiscoveredFeed(FeedSourceInfo source, boolean created) {
}
