package com.openkindlerss.library.application;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.library.domain.FilterField;
import com.openkindlerss.library.domain.FilterOperator;
import com.openkindlerss.library.domain.FilterRule;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * 过滤规则匹配器：判断启用规则是否命中候选条目。
 *
 * <p>候选语义：启用规则按 position 顺序独立匹配，任意一条命中即视为该条目被排除。
 * 文本比较使用 {@link Locale#ROOT} 小写后的大小写不敏感子串或整体匹配；空字段按空字符串处理。
 * BODY 只读取 READY 正文纯文本，不回退到摘要；REGEX 当前不支持，出现时直接拒绝而非静默降级。
 *
 * @author zhangjie
 */
@Component
public class FilterRuleEvaluator {

    /**
     * 返回命中的启用规则列表，顺序与传入规则顺序一致。
     *
     * @param rules                 当前用户的全部规则（按 position 等排序）
     * @param candidate             候选条目
     * @param sourceBySubscription  订阅 ID 到其所属源 ID 的映射，仅包含当前用户自己的订阅
     */
    public List<FilterRule> matchingRules(
        List<FilterRule> rules,
        FilterCandidate candidate,
        Map<UUID, UUID> sourceBySubscription) {
        return rules.stream()
            .filter(FilterRule::enabled)
            .filter(rule -> appliesTo(rule, candidate, sourceBySubscription))
            .filter(rule -> matches(rule, candidate))
            .toList();
    }

    /**
     * 判断单条规则是否作用于该候选条目：全局规则始终适用，订阅范围规则要求来源一致。
     */
    public boolean appliesTo(
        FilterRule rule, FilterCandidate candidate, Map<UUID, UUID> sourceBySubscription) {
        if (rule.subscriptionId() == null) {
            return true;
        }
        UUID scopedSourceId = sourceBySubscription.get(rule.subscriptionId());
        return scopedSourceId != null
            && scopedSourceId.equals(candidate.entry().feedSourceId());
    }

    /**
     * 判断规则字段值是否满足操作符；调用方需保证规则已经过创建/更新校验。
     */
    public boolean matches(FilterRule rule, FilterCandidate candidate) {
        String fieldValue = fieldValue(rule.field(), candidate);
        String normalizedField = normalize(fieldValue);
        String normalizedRuleValue = normalize(rule.value());
        return switch (rule.operator()) {
            case CONTAINS -> normalizedField.contains(normalizedRuleValue);
            case NOT_CONTAINS -> !normalizedField.contains(normalizedRuleValue);
            case EQUALS -> normalizedField.equals(normalizedRuleValue);
            case REGEX -> throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "UNSUPPORTED_FILTER_OPERATOR",
                "REGEX filter rules are not supported.",
                false);
        };
    }

    private static String fieldValue(FilterField field, FilterCandidate candidate) {
        return switch (field) {
            case TITLE -> candidate.entry().title();
            case AUTHOR -> candidate.entry().author();
            case SUMMARY -> candidate.entry().summary();
            case BODY -> candidate.bodyText();
        };
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }
}
