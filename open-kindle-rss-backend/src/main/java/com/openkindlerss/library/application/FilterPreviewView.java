package com.openkindlerss.library.application;

import java.util.List;

/**
 * 过滤规则预览响应：不持久化任何规则变更或条目状态。
 *
 * @param enabledRuleCount 当前用户启用的规则总数
 * @param items            逐条评估结果
 * @param summary          汇总统计
 * @author zhangjie
 */
public record FilterPreviewView(
    int enabledRuleCount,
    List<FilterPreviewItem> items,
    FilterPreviewSummary summary) {
}
