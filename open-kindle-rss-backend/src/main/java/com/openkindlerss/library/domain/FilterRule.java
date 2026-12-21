package com.openkindlerss.library.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * 用户配置的条目过滤规则，映射 {@code app.filter_rule}。
 *
 * <p>规则字段与操作符枚举由应用服务校验；{@code subscriptionId} 为空表示用户级全局规则，
 * 非空表示仅作用于该订阅对应来源的条目。
 *
 * @param id             规则主键
 * @param userId         所属用户
 * @param subscriptionId 可选作用域订阅，可空
 * @param name           规则名称
 * @param field          匹配字段
 * @param operator       匹配操作符
 * @param value          匹配值
 * @param enabled        是否启用
 * @param position       展示与应用顺序，越小越靠前
 * @param createdAt      创建时间（UTC）
 * @param updatedAt      最近更新时间（UTC）
 * @author zhangjie
 */
public record FilterRule(
    UUID id,
    UUID userId,
    UUID subscriptionId,
    String name,
    FilterField field,
    FilterOperator operator,
    String value,
    boolean enabled,
    int position,
    Instant createdAt,
    Instant updatedAt) {
}
