package com.openkindlerss.library.application;

import com.openkindlerss.content.application.ArticleContentView;
import io.swagger.v3.oas.annotations.media.Schema;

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
@Schema(description = "条目详情：元数据、正文状态与净化正文（仅 READY 时返回内容）")
public record EntryDetailView(
    @Schema(description = "条目主键", format = "uuid") UUID id,
    @Schema(description = "所属共享来源主键", format = "uuid") UUID feedSourceId,
    @Schema(description = "来源标题，可为空") String sourceTitle,
    @Schema(description = "来源站点地址，可为空") String sourceSiteUrl,
    @Schema(description = "条目标题") String title,
    @Schema(description = "作者，可为空") String author,
    @Schema(description = "条目摘要，可为空") String summary,
    @Schema(description = "原文地址，可为空") String canonicalUrl,
    @Schema(description = "发布时间，可为空") Instant publishedAt,
    @Schema(description = "首次抓取时间（UTC）") Instant firstSeenAt,
    @Schema(description = "最近可见时间（UTC）") Instant lastSeenAt,
    @Schema(description = "当前用户是否已收藏") boolean favorite,
    @Schema(description = "正文状态与净化内容") ArticleContentView content) {
}
