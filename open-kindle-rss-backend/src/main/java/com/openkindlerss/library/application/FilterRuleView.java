package com.openkindlerss.library.application;

import com.openkindlerss.library.domain.FilterField;
import com.openkindlerss.library.domain.FilterOperator;

import java.time.Instant;
import java.util.UUID;

/**
 * 过滤规则 API 展示模型。
 *
 * @param id             规则主键
 * @param subscriptionId 可选作用域订阅，空表示用户级规则
 * @param name           规则名称
 * @param field          匹配字段
 * @param operator       匹配操作符
 * @param value          匹配值
 * @param enabled        是否启用
 * @param position       展示与应用顺序
 * @param createdAt      创建时间（UTC）
 * @param updatedAt      最近更新时间（UTC）
 * @author zhangjie
 */
public record FilterRuleView(
    UUID id,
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
