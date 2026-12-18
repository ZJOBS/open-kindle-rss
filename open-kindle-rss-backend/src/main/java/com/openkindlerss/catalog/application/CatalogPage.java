package com.openkindlerss.catalog.application;

import java.util.List;

/**
 * 目录分页结果。
 *
 * @param items      当前页条目
 * @param nextCursor 下一页游标；没有更多数据时为空
 * @author zhangjie
 */
public record CatalogPage(List<CatalogItem> items, String nextCursor) {
}
