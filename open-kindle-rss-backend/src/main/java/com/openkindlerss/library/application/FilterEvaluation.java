package com.openkindlerss.library.application;

import java.util.List;

/**
 * 当前用户启用过滤规则对一组候选条目的批量评估结果，供过滤规则预览与投递候选预览共用。
 *
 * @param enabledRuleCount    当前用户启用的过滤规则数量
 * @param candidateEvaluations 与输入候选顺序一一对应的评估结果
 * @author zhangjie
 */
public record FilterEvaluation(
    int enabledRuleCount,
    List<FilterCandidateEvaluation> candidateEvaluations) {
}
