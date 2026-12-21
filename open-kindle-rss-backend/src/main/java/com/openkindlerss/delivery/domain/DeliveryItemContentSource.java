package com.openkindlerss.delivery.domain;

/**
 * 批次条目快照的内容来源。
 *
 * @author zhangjie
 */
public enum DeliveryItemContentSource {

    /** 使用 {@code article_content.status='READY'} 的净化 HTML 正文。 */
    FULL_TEXT,
    /** 正文不可用，使用安全摘要回退并在 EPUB 中标注缺失正文。 */
    SUMMARY
}
