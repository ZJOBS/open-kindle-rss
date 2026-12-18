package com.openkindlerss.ingestion.application;

import java.time.Instant;

/**
 * 待写入 {@code app.feed_entry} 的规范化条目。
 *
 * @param dedupeKey       去重键（带版本前缀）
 * @param externalId      GUID/Atom ID，可空
 * @param canonicalUrl    规范化条目 URL，可空
 * @param title           展示标题，非空
 * @param author          作者，可空
 * @param summary         摘要，可空
 * @param publishedAt     发布时间（UTC），可空
 * @param updatedAtSource 源更新时间（UTC），可空
 * @author zhangjie
 */
public record FeedEntryDraft(
    String dedupeKey,
    String externalId,
    String canonicalUrl,
    String title,
    String author,
    String summary,
    Instant publishedAt,
    Instant updatedAtSource) {
}
