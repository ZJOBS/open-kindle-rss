package com.openkindlerss.catalog.domain;

/**
 * Feed 源状态，对应数据库 {@code app.feed_source.status}。
 *
 * @author zhangjie
 */
public enum FeedSourceStatus {
    /**
     * 源可用，可被订阅和轮询。
     */
    ACTIVE,
    /**
     * 源被部署方或后续管理功能禁用。
     */
    DISABLED,
    /**
     * 源被判定为无效，不再参与轮询。
     */
    INVALID
}
