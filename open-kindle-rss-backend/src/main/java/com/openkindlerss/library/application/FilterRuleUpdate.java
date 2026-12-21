package com.openkindlerss.library.application;

import java.util.UUID;

/**
 * 过滤规则 PATCH 命令；除 {@code subscriptionId} 外，null 字段表示保持原值。
 *
 * <p>{@code subscriptionIdSpecified} 用于区分“未提交作用域字段”与“显式提交 null 清除订阅范围”，
 * 避免 JSON PATCH 无法清除规则作用域的问题。
 *
 * @param subscriptionIdSpecified 请求是否显式包含 subscriptionId 字段
 * @param subscriptionId          显式提交的作用域订阅 ID；null 表示清除为全局规则
 * @param name                    新名称，null 表示不变
 * @param field                   新字段，null 表示不变
 * @param operator                新操作符，null 表示不变
 * @param value                   新匹配值，null 表示不变
 * @param enabled                 新启用状态，null 表示不变
 * @param position                新排序位置，null 表示不变
 * @author zhangjie
 */
public record FilterRuleUpdate(
    boolean subscriptionIdSpecified,
    UUID subscriptionId,
    String name,
    String field,
    String operator,
    String value,
    Boolean enabled,
    Integer position) {
}
