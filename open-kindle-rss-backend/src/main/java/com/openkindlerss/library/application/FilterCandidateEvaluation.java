package com.openkindlerss.library.application;

import java.util.List;
import java.util.UUID;

/**
 * 单条候选条目的过滤评估结果。
 *
 * @param excluded       是否被任意启用的作用域内规则排除
 * @param matchedRuleIds 命中的启用规则 ID，按规则顺序排列
 * @author zhangjie
 */
public record FilterCandidateEvaluation(boolean excluded, List<UUID> matchedRuleIds) {
}
