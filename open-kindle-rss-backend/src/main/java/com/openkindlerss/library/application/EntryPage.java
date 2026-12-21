package com.openkindlerss.library.application;

import java.util.List;

/**
 * 条目或收藏列表的一页结果。
 *
 * @param items      当前页条目摘要
 * @param nextCursor 下一页 opaque 游标；没有更多数据时为 null
 * @author zhangjie
 */
public record EntryPage(List<EntrySummary> items, String nextCursor) {
}
