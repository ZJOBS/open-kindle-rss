package com.openkindlerss.library.application;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

/**
 * 过滤规则预览结果：某条目是否会被排除以及命中的规则。
 *
 * @param entry          条目元数据
 * @param excluded       是否存在至少一条命中的启用规则（命中即排除）
 * @param matchedRuleIds 命中的启用规则 ID，按规则顺序排列
 * @author zhangjie
 */
@Schema(description = "单条过滤规则预览结果：是否被排除及命中的规则")
public record FilterPreviewItem(
    @Schema(description = "条目元数据") EntrySummary entry,
    @Schema(description = "是否存在至少一条命中的启用规则（命中即排除）") boolean excluded,
    @Schema(description = "命中的启用规则 ID，按规则顺序排列") List<UUID> matchedRuleIds) {
}
