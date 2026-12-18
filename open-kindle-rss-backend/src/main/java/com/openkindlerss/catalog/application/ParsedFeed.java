package com.openkindlerss.catalog.application;

import com.openkindlerss.catalog.domain.FeedFormat;

/**
 * 从 Feed 中提取的目录元数据。
 *
 * @param title       源标题，可空
 * @param siteUrl     源站点主页，可空
 * @param description 源描述，可空
 * @param language    源声明语言，可空
 * @param format      识别出的 Feed 格式
 * @param entryCount  本次响应中的条目数
 * @author zhangjie
 */
public record ParsedFeed(
    String title,
    String siteUrl,
    String description,
    String language,
    FeedFormat format,
    int entryCount) {
}
