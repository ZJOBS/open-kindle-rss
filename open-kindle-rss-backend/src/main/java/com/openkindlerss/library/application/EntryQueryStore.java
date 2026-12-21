package com.openkindlerss.library.application;

import java.util.Optional;
import java.util.UUID;

/**
 * 条目查询持久化端口；所有查询必须以当前用户可见性为边界。
 *
 * @author zhangjie
 */
public interface EntryQueryStore {

    /**
     * 查找当前用户通过订阅或收藏可见的条目；不存在或不可见时返回空。
     */
    Optional<EntrySummary> findVisible(UUID userId, UUID entryId);

    /**
     * 分页列出当前用户订阅关系覆盖的条目，应用已校验的过滤条件与稳定排序游标。
     */
    EntryPage listVisible(UUID userId, EntryListFilter filter, int limit, LibraryCursor cursor);
}
