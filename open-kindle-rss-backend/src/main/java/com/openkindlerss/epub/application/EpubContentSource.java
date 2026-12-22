package com.openkindlerss.epub.application;

/**
 * EPUB 章节正文来源。
 *
 * <p>{@code FULL_TEXT} 表示已取得的净化正文 HTML，{@code SUMMARY} 表示正文未取得时的安全摘要回退。
 *
 * @author zhangjie
 */
public enum EpubContentSource {

    /** READY 状态的净化正文 HTML。 */
    FULL_TEXT,

    /** 正文不可用时的安全摘要回退。 */
    SUMMARY
}
