package com.openkindlerss.library.application;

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
public record FilterPreviewItem(
    EntrySummary entry,
    boolean excluded,
    List<UUID> matchedRuleIds) {
}
