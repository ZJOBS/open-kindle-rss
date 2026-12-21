package com.openkindlerss.library.application;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.LibraryProperties;
import com.openkindlerss.library.domain.FilterField;
import com.openkindlerss.library.domain.FilterOperator;
import com.openkindlerss.library.domain.FilterRule;
import com.openkindlerss.subscription.application.SubscriptionService;
import com.openkindlerss.subscription.application.SubscriptionView;

import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 当前用户过滤规则 CRUD 与预览应用服务。
 *
 * <p>候选语义：规则归属于会话用户，所有读取、修改、删除都限定用户 ID；未知或他人规则统一返回 404。
 * 规则可按 position、created_at、id 升序排列，任意一条启用的作用域内规则命中即视为排除该条目。
 * 首版仅支持 CONTAINS、NOT_CONTAINS、EQUALS 三种大小写不敏感文本操作符；REGEX 明确拒绝而非降级。
 * 预览只读取当前用户近期订阅可见条目及其 READY 正文纯文本，不持久化任何规则或条目变更。
 *
 * @author zhangjie
 */
@Service
public class FilterRuleService {

    private final FilterRuleStore rules;
    private final SubscriptionService subscriptions;
    private final FilterRuleEvaluator evaluator;
    private final LibraryProperties properties;
    private final Clock clock;

    public FilterRuleService(
        FilterRuleStore rules,
        SubscriptionService subscriptions,
        FilterRuleEvaluator evaluator,
        LibraryProperties properties,
        Clock clock) {
        this.rules = rules;
        this.subscriptions = subscriptions;
        this.evaluator = evaluator;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 按 position、created_at、id 升序列出当前用户全部规则（含禁用规则）。
     */
    public List<FilterRuleView> list(UUID userId) {
        return rules.listForUser(userId).stream().map(FilterRuleService::toView).toList();
    }

    /**
     * 创建当前用户规则；position 由存储层追加到当前用户末尾，enabled 缺省为 true。
     */
    public FilterRuleView create(
        UUID userId,
        UUID subscriptionId,
        String name,
        String field,
        String operator,
        String value,
        Boolean enabled) {
        String normalizedName = normalizeName(name);
        FilterField parsedField = parseField(field);
        FilterOperator parsedOperator = parseOperator(operator);
        String normalizedValue = normalizeValue(value);
        requireOwnedSubscriptionIfPresent(userId, subscriptionId);
        boolean ruleEnabled = enabled == null || enabled;
        FilterRuleDraft draft = new FilterRuleDraft(
            UUID.randomUUID(),
            userId,
            subscriptionId,
            normalizedName,
            parsedField,
            parsedOperator,
            normalizedValue,
            ruleEnabled,
            clock.instant());
        return toView(rules.create(draft));
    }

    /**
     * 修改当前用户规则；未提供的字段保持原值，显式空 subscriptionId 清除订阅作用域。
     */
    public FilterRuleView update(UUID userId, UUID ruleId, FilterRuleUpdate update) {
        FilterRule existing = rules.findOwned(ruleId, userId)
            .orElseThrow(FilterRuleService::ruleNotFound);
        if (!update.subscriptionIdSpecified()
            && update.name() == null
            && update.field() == null
            && update.operator() == null
            && update.value() == null
            && update.enabled() == null
            && update.position() == null) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "NO_CHANGES",
                "At least one filter rule field must be provided.",
                false);
        }
        UUID newSubscriptionId = update.subscriptionIdSpecified()
            ? update.subscriptionId()
            : existing.subscriptionId();
        if (update.subscriptionIdSpecified()) {
            requireOwnedSubscriptionIfPresent(userId, newSubscriptionId);
        }
        String newName = update.name() == null
            ? existing.name()
            : normalizeName(update.name());
        FilterField newField = update.field() == null
            ? existing.field()
            : parseField(update.field());
        FilterOperator newOperator = update.operator() == null
            ? existing.operator()
            : parseOperator(update.operator());
        String newValue = update.value() == null
            ? existing.value()
            : normalizeValue(update.value());
        boolean newEnabled = update.enabled() == null ? existing.enabled() : update.enabled();
        int newPosition = update.position() == null
            ? existing.position()
            : validatePosition(update.position());
        FilterRule updated = rules.update(
            ruleId,
            userId,
            newSubscriptionId,
            newName,
            newField,
            newOperator,
            newValue,
            newEnabled,
            newPosition,
            clock.instant()).orElseThrow(FilterRuleService::ruleNotFound);
        return toView(updated);
    }

    /**
     * 删除当前用户规则；不存在或不属于当前用户时返回 404。
     */
    public void delete(UUID userId, UUID ruleId) {
        if (!rules.delete(ruleId, userId)) {
            throw ruleNotFound();
        }
    }

    /**
     * 批量评估当前用户启用规则对给定候选条目的排除结果，不读写规则或条目状态。
     *
     * <p>供过滤规则预览与投递候选预览共同调用，确保两者复用同一 {@link FilterRuleEvaluator}
     * 与同一规则顺序/作用域语义。
     */
    public FilterEvaluation evaluate(UUID userId, List<FilterCandidate> candidates) {
        List<FilterRule> userRules = rules.listForUser(userId);
        int enabledRuleCount = (int) userRules.stream().filter(FilterRule::enabled).count();
        Map<UUID, UUID> sourceBySubscription = subscriptions.list(userId).stream()
            .collect(Collectors.toMap(
                SubscriptionView::id,
                SubscriptionView::feedSourceId,
                (first, second) -> first));
        List<FilterCandidateEvaluation> evaluations = candidates.stream()
            .map(candidate -> {
                List<FilterRule> matched = evaluator.matchingRules(
                    userRules, candidate, sourceBySubscription);
                return new FilterCandidateEvaluation(
                    !matched.isEmpty(),
                    matched.stream().map(FilterRule::id).toList());
            })
            .toList();
        return new FilterEvaluation(enabledRuleCount, evaluations);
    }

    /**
     * 对近期订阅可见条目预览当前启用规则的命中结果，不持久化任何变更。
     */
    public FilterPreviewView preview(UUID userId, Integer limit) {
        int entryLimit = previewLimit(limit);
        List<FilterCandidate> candidates = rules.listRecentVisible(userId, entryLimit);
        FilterEvaluation evaluation = evaluate(userId, candidates);
        List<FilterPreviewItem> items = IntStream.range(0, candidates.size())
            .mapToObj(index -> {
                FilterCandidateEvaluation candidateEvaluation =
                    evaluation.candidateEvaluations().get(index);
                return new FilterPreviewItem(
                    candidates.get(index).entry(),
                    candidateEvaluation.excluded(),
                    candidateEvaluation.matchedRuleIds());
            })
            .toList();
        int excluded = (int) items.stream().filter(FilterPreviewItem::excluded).count();
        FilterPreviewSummary summary = new FilterPreviewSummary(
            items.size(), excluded, items.size() - excluded);
        return new FilterPreviewView(evaluation.enabledRuleCount(), items, summary);
    }

    private void requireOwnedSubscriptionIfPresent(UUID userId, UUID subscriptionId) {
        if (subscriptionId != null) {
            subscriptions.sourceIdForOwned(userId, subscriptionId);
        }
    }

    private int previewLimit(Integer limit) {
        int pageSize = limit == null ? properties.getPageSizeDefault() : limit;
        if (pageSize < 1 || pageSize > properties.getPageSizeMax()) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "INVALID_PAGE_SIZE",
                "Page size must be between 1 and " + properties.getPageSizeMax() + ".",
                false);
        }
        return pageSize;
    }

    private String normalizeName(String raw) {
        if (raw == null) {
            throw invalidName();
        }
        String trimmed = raw.strip();
        if (trimmed.isEmpty() || trimmed.length() > 200) {
            throw invalidName();
        }
        return trimmed;
    }

    private String normalizeValue(String raw) {
        if (raw == null) {
            throw invalidValue();
        }
        String trimmed = raw.strip();
        if (trimmed.isEmpty() || trimmed.length() > properties.getFilterValueMax()) {
            throw invalidValue();
        }
        return trimmed;
    }

    private static FilterField parseField(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "INVALID_FILTER_FIELD",
                "Filter field must be one of TITLE, AUTHOR, SUMMARY, BODY.",
                false);
        }
        try {
            return FilterField.valueOf(raw.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "INVALID_FILTER_FIELD",
                "Filter field must be one of TITLE, AUTHOR, SUMMARY, BODY.",
                false);
        }
    }

    private static FilterOperator parseOperator(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "INVALID_FILTER_OPERATOR",
                "Filter operator must be one of CONTAINS, NOT_CONTAINS, EQUALS.",
                false);
        }
        FilterOperator operator;
        try {
            operator = FilterOperator.valueOf(raw.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "INVALID_FILTER_OPERATOR",
                "Filter operator must be one of CONTAINS, NOT_CONTAINS, EQUALS.",
                false);
        }
        if (operator == FilterOperator.REGEX) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "UNSUPPORTED_FILTER_OPERATOR",
                "REGEX filter rules are not supported.",
                false);
        }
        return operator;
    }

    private static int validatePosition(int position) {
        if (position < 0) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "INVALID_FILTER_POSITION",
                "Filter rule position must be zero or greater.",
                false);
        }
        return position;
    }

    private ApiException invalidName() {
        return new ApiException(
            HttpStatus.BAD_REQUEST,
            "INVALID_FILTER_RULE_NAME",
            "Filter rule name must be non-blank and at most 200 characters.",
            false);
    }

    private ApiException invalidValue() {
        return new ApiException(
            HttpStatus.BAD_REQUEST,
            "INVALID_FILTER_VALUE",
            "Filter rule value must be non-blank and at most "
                + properties.getFilterValueMax() + " characters.",
            false);
    }

    private static ApiException ruleNotFound() {
        return new ApiException(
            HttpStatus.NOT_FOUND,
            "FILTER_RULE_NOT_FOUND",
            "Filter rule was not found.",
            false);
    }

    private static FilterRuleView toView(FilterRule rule) {
        return new FilterRuleView(
            rule.id(),
            rule.subscriptionId(),
            rule.name(),
            rule.field(),
            rule.operator(),
            rule.value(),
            rule.enabled(),
            rule.position(),
            rule.createdAt(),
            rule.updatedAt());
    }
}
