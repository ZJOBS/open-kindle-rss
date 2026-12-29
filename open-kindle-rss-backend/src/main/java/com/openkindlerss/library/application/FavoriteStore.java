package com.openkindlerss.library.application;

import java.time.Instant;
import java.util.UUID;

/**
 * 用户收藏关系持久化端口，映射 {@code app.favorite}。
 *
 * @author zhangjie
 */
public interface FavoriteStore {

    /**
     * 幂等新增当前用户对条目的收藏关系。
     */
    void add(UUID userId, UUID entryId, Instant now);

    /**
     * 幂等删除当前用户对条目的收藏关系。
     */
    void remove(UUID userId, UUID entryId);

    /**
     * 按收藏时间倒序分页列出当前用户收藏的条目。
     */
    EntryPage listFavorites(UUID userId, int limit, LibraryCursor cursor);

    /**
     * 统计指定用户的收藏关系数量，供隐私删除预检使用。
     */
    int countByUserId(UUID userId);

    /**
     * 删除指定用户的全部收藏关系，返回实际删除数量；不删除共享 FeedEntry 或正文。
     */
    int deleteByUserId(UUID userId);
}
