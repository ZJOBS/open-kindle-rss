package com.openkindlerss.catalog.application;

/**
 * 发现成功后用于创建或更新共享 Feed 源的应用层输入。
 *
 * @param feedUrl     规范化后的 Feed 地址
 * @param siteUrl     源站点主页，可空
 * @param title       源标题，可空
 * @param description 源描述，可空
 * @param language    源声明语言，可空
 * @author zhangjie
 */
public record FeedSourceMetadata(
    String feedUrl, String siteUrl, String title, String description, String language) {
}
