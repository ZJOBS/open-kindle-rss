package com.openkindlerss.library.application;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 过滤规则预览响应：不持久化任何规则变更或条目状态。
 *
 * @param enabledRuleCount 当前用户启用的规则总数
 * @param items            逐条评估结果
 * @param summary          汇总统计
 * @author zhangjie
 */
@Schema(description = "过滤规则只读预览响应；不持久化任何规则或条目状态")
public record FilterPreviewView(
    @Schema(description = "当前用户启用的规则总数") int enabledRuleCount,
    @Schema(description = "逐条评估结果") List<FilterPreviewItem> items,
    @Schema(description = "汇总统计") FilterPreviewSummary summary) {
}
