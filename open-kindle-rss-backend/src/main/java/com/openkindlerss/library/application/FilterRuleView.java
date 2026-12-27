package com.openkindlerss.library.application;

import com.openkindlerss.library.domain.FilterField;
import com.openkindlerss.library.domain.FilterOperator;
import io.swagger.v3.oas.annotations.media.Schema;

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
@Schema(description = "过滤规则展示模型")
public record FilterRuleView(
    @Schema(description = "规则主键", format = "uuid") UUID id,
    @Schema(description = "可选作用域订阅；为空表示用户级规则", format = "uuid") UUID subscriptionId,
    @Schema(description = "规则名称") String name,
    @Schema(description = "匹配字段") FilterField field,
    @Schema(description = "匹配操作符") FilterOperator operator,
    @Schema(description = "匹配值") String value,
    @Schema(description = "是否启用") boolean enabled,
    @Schema(description = "展示与应用顺序") int position,
    @Schema(description = "创建时间（UTC）") Instant createdAt,
    @Schema(description = "最近更新时间（UTC）") Instant updatedAt) {
}
