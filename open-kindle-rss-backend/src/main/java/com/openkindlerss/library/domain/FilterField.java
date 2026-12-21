package com.openkindlerss.library.domain;

/**
 * 过滤规则匹配的条目字段。
 *
 * @author zhangjie
 */
public enum FilterField {
    /** 条目标题。 */
    TITLE,
    /** 条目作者。 */
    AUTHOR,
    /** 条目摘要。 */
    SUMMARY,
    /** 条目正文，仅使用 READY 状态的纯文本。 */
    BODY
}
