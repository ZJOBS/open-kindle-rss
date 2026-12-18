package com.openkindlerss.catalog.application;

import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Feed 源目录的持久化端口。
 *
 * <p>目录读取使用面向展示的查询模型；写入只由手动发现流程触发。跨模块调用方只能看到
 * {@link FeedSourceInfo} 应用层快照，不直接依赖 catalog.domain 类型。
 * @author zhangjie
 */
public interface FeedSourceStore {

    /**
     * 按规范化 Feed URL 查找共享源。
     */
    Optional<FeedSourceInfo> findByFeedUrl(String feedUrl);

    /**
     * 按主键查找共享源。
     */
    Optional<FeedSourceInfo> findById(UUID id);

    /**
     * 批量按主键查找共享源，返回以主键为键的映射。
     */
    Map<UUID, FeedSourceInfo> findByIds(Collection<UUID> ids);

    /**
     * 创建或更新手动发现得到的共享源。
     *
     * <p>已存在时刷新标题、站点、描述、语言和状态，但保留轮询进度与创建时间。
     */
    UpsertResult upsertDiscovered(FeedSourceMetadata metadata, Instant now);

    /**
     * 分页检索当前用户可见的源目录，并标记当前用户是否已订阅。
     */
    CatalogPage search(UUID userId, String query, int limit, CatalogCursor cursor);

    /**
     * 源 upsert 结果。
     *
     * @param source  共享源应用层快照
     * @param created 是否为本次新建
     */
    record UpsertResult(FeedSourceInfo source, boolean created) {
    }
}
