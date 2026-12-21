package com.openkindlerss.library.application;

import com.openkindlerss.library.domain.FilterField;
import com.openkindlerss.library.domain.FilterOperator;

import java.time.Instant;
import java.util.UUID;

/**
 * 新建过滤规则的持久化草稿；排序位置由存储层按当前用户已有规则追加。
 *
 * @param id             规则主键
 * @param userId         所属用户
 * @param subscriptionId 可选作用域订阅，可空
 * @param name           规则名称
 * @param field          匹配字段
 * @param operator       匹配操作符
 * @param value          匹配值
 * @param enabled        是否启用
 * @param now            创建时间（UTC）
 * @author zhangjie
 */
public record FilterRuleDraft(
    UUID id,
    UUID userId,
    UUID subscriptionId,
    String name,
    FilterField field,
    FilterOperator operator,
    String value,
    boolean enabled,
    Instant now) {
}
