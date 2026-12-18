package com.openkindlerss.catalog.domain;

/**
 * 已解析 Feed 的格式分类。
 *
 * @author zhangjie
 */
public enum FeedFormat {
    /**
     * RSS 2.x。
     */
    RSS,
    /**
     * Atom 1.0 或 0.3。
     */
    ATOM,
    /**
     * RDF/RSS 1.0。
     */
    RDF,
    /**
     * 无法从 Rome 结果中识别的格式。
     */
    UNKNOWN
}
