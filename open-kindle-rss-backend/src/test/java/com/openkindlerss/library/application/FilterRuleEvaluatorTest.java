package com.openkindlerss.library.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.library.domain.FilterField;
import com.openkindlerss.library.domain.FilterOperator;
import com.openkindlerss.library.domain.FilterRule;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

/**
 * 过滤规则匹配器单元测试：操作符、大小写、空字段、作用域、顺序与不支持操作符。
 */
class FilterRuleEvaluatorTest {

    private final FilterRuleEvaluator evaluator = new FilterRuleEvaluator();

    @Test
    void matchesTextOperatorsCaseInsensitivelyAndTreatsNullAsEmptyString() {
        UUID entryId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        EntrySummary entry = new EntrySummary(
            entryId,
            sourceId,
            "来源",
            "https://example.test",
            "Java 周报",
            null,
            "Weekly News",
            null,
            Instant.parse("2026-01-01T00:00:00Z"),
            Instant.parse("2026-01-01T00:00:00Z"),
            Instant.parse("2026-01-01T00:00:00Z"),
            false);
        FilterCandidate candidate = new FilterCandidate(entry, null);

        assertThat(evaluator.matches(rule(FilterField.TITLE, FilterOperator.CONTAINS, "java"), candidate))
            .isTrue();
        assertThat(evaluator.matches(rule(FilterField.TITLE, FilterOperator.CONTAINS, "python"), candidate))
            .isFalse();
        assertThat(evaluator.matches(rule(FilterField.SUMMARY, FilterOperator.EQUALS, "weekly news"), candidate))
            .isTrue();
        assertThat(evaluator.matches(rule(FilterField.SUMMARY, FilterOperator.EQUALS, "weekly"), candidate))
            .isFalse();
        // 空字段按空字符串处理：不含非空关键词，NOT_CONTAINS 命中。
        assertThat(evaluator.matches(rule(FilterField.AUTHOR, FilterOperator.CONTAINS, "广告"), candidate))
            .isFalse();
        assertThat(evaluator.matches(rule(FilterField.AUTHOR, FilterOperator.NOT_CONTAINS, "广告"), candidate))
            .isTrue();
        assertThat(evaluator.matches(rule(FilterField.AUTHOR, FilterOperator.EQUALS, "广告"), candidate))
            .isFalse();
        // 非 READY 正文 bodyText 为 null，不读取摘要回退。
        assertThat(evaluator.matches(rule(FilterField.BODY, FilterOperator.CONTAINS, "news"), candidate))
            .isFalse();
    }

    @Test
    void matchingRulesOnlyReturnsEnabledApplicableRulesInInputOrder() {
        UUID userId = UUID.randomUUID();
        UUID sourceA = UUID.randomUUID();
        UUID sourceB = UUID.randomUUID();
        UUID subscriptionA = UUID.randomUUID();
        UUID subscriptionB = UUID.randomUUID();
        EntrySummary entry = new EntrySummary(
            UUID.randomUUID(),
            sourceA,
            "来源 A",
            null,
            "AI 新闻",
            "Author",
            "摘要",
            null,
            null,
            Instant.parse("2026-01-01T00:00:00Z"),
            Instant.parse("2026-01-01T00:00:00Z"),
            false);
        FilterCandidate candidate = new FilterCandidate(entry, "正文 alpha");

        FilterRule disabled = rule(
            userId, null, "禁用", FilterField.TITLE, FilterOperator.CONTAINS, "AI", false, 0);
        FilterRule global = rule(
            userId, null, "全局", FilterField.TITLE, FilterOperator.CONTAINS, "ai", true, 1);
        FilterRule scopedA = rule(
            userId, subscriptionA, "A 源", FilterField.BODY, FilterOperator.CONTAINS, "alpha", true, 2);
        FilterRule scopedB = rule(
            userId, subscriptionB, "B 源", FilterField.TITLE, FilterOperator.CONTAINS, "AI", true, 3);

        List<FilterRule> matched = evaluator.matchingRules(
            List.of(disabled, scopedB, global, scopedA),
            candidate,
            Map.of(subscriptionA, sourceA, subscriptionB, sourceB));

        assertThat(matched).containsExactly(global, scopedA);
    }

    @Test
    void regexOperatorIsRejectedInsteadOfSilentlyTreatedAsText() {
        EntrySummary entry = new EntrySummary(
            UUID.randomUUID(),
            UUID.randomUUID(),
            "来源",
            null,
            "abc",
            null,
            null,
            null,
            null,
            Instant.parse("2026-01-01T00:00:00Z"),
            Instant.parse("2026-01-01T00:00:00Z"),
            false);
        FilterRule regex = rule(FilterField.TITLE, FilterOperator.REGEX, "a.*");

        assertThatThrownBy(() -> evaluator.matches(regex, new FilterCandidate(entry, null)))
            .isInstanceOfSatisfying(ApiException.class, exception -> {
                assertThat(exception.getStatus().value()).isEqualTo(400);
                assertThat(exception.getCode()).isEqualTo("UNSUPPORTED_FILTER_OPERATOR");
            });
    }

    private static FilterRule rule(FilterField field, FilterOperator operator, String value) {
        return rule(UUID.randomUUID(), null, "规则", field, operator, value, true, 0);
    }

    private static FilterRule rule(
        UUID userId,
        UUID subscriptionId,
        String name,
        FilterField field,
        FilterOperator operator,
        String value,
        boolean enabled,
        int position) {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        return new FilterRule(
            UUID.randomUUID(),
            userId,
            subscriptionId,
            name,
            field,
            operator,
            value,
            enabled,
            position,
            now,
            now);
    }
}
