package com.openkindlerss.catalog.application;

import java.time.Instant;

/**
 * 从 Feed 中提取的单个条目原始字段。
 *
 * <p>字段保持源数据原意，去重键与规范化由 ingestion 模块负责。
 *
 * @param externalId    源 GUID/Atom ID，可空
 * @param canonicalUrl  条目链接，可空
 * @param title         条目标题，可空
 * @param author        作者，可空
 * @param summary       摘要，可空
 * @param publishedAt   发布时间（UTC），无法解析时为 null
 * @param updatedAt     源更新时间（UTC），可空
 * @author zhangjie
 */
public record ParsedFeedEntry(
    String externalId,
    String canonicalUrl,
    String title,
    String author,
    String summary,
    Instant publishedAt,
    Instant updatedAt) {
}
