package com.openkindlerss.library.domain;

/**
 * 过滤规则匹配操作符。
 *
 * <p>当前候选实现仅支持 CONTAINS、NOT_CONTAINS 与 EQUALS；REGEX 保留在数据库约束中，
 * 但 API 创建/更新/预览阶段明确拒绝，不静默降级为普通文本匹配。
 *
 * @author zhangjie
 */
public enum FilterOperator {
    /** 字段包含匹配值（大小写不敏感）。 */
    CONTAINS,
    /** 字段不包含匹配值（大小写不敏感）。 */
    NOT_CONTAINS,
    /** 字段与匹配值整体相等（大小写不敏感）。 */
    EQUALS,
    /** 正则表达式，当前未启用。 */
    REGEX
}
