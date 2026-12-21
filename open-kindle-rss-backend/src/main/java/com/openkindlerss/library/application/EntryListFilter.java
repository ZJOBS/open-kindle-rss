package com.openkindlerss.library.application;

import java.time.Instant;
import java.util.UUID;

/**
 * 条目列表的已校验过滤条件；所有字段均可空。
 *
 * @param feedSourceId 来源 ID 过滤
 * @param from         生效时间下界（含）
 * @param to           生效时间上界（不含）
 * @param favorite     收藏状态过滤
 * @param query        标题/作者/摘要/正文纯文本搜索关键词
 * @author zhangjie
 */
public record EntryListFilter(
    UUID feedSourceId,
    Instant from,
    Instant to,
    Boolean favorite,
    String query) {
}
