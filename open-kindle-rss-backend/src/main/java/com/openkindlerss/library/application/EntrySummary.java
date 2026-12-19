package com.openkindlerss.library.application;

import java.time.Instant;
import java.util.UUID;

/**
 * 当前用户可见条目的元数据。
 *
 * @param id            条目主键
 * @param feedSourceId  所属源 ID
 * @param sourceTitle   源标题，可空
 * @param sourceSiteUrl 源站点地址，可空
 * @param title         条目标题
 * @param author        作者，可空
 * @param summary       摘要，可空
 * @param canonicalUrl  原文地址，可空
 * @param publishedAt   发布时间，可空
 * @param firstSeenAt   首次抓取时间
 * @param lastSeenAt    最近可见时间
 * @param favorite      当前用户是否已收藏
 * @author zhangjie
 */
public record EntrySummary(
    UUID id,
    UUID feedSourceId,
    String sourceTitle,
    String sourceSiteUrl,
    String title,
    String author,
    String summary,
    String canonicalUrl,
    Instant publishedAt,
    Instant firstSeenAt,
    Instant lastSeenAt,
    boolean favorite) {
}
