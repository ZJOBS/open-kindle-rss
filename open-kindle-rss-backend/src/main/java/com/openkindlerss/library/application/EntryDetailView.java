package com.openkindlerss.library.application;

import com.openkindlerss.content.application.ArticleContentView;

import java.time.Instant;
import java.util.UUID;

/**
 * 条目详情响应：元数据、正文状态与净化正文（仅 READY 时返回内容）。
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
 * @param content       正文状态与净化内容
 * @author zhangjie
 */
public record EntryDetailView(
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
    boolean favorite,
    ArticleContentView content) {
}
