package com.openkindlerss.delivery.application;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.DeliveryProperties;
import com.openkindlerss.delivery.domain.DeliveryPlan;
import com.openkindlerss.delivery.domain.DeliveryWindow;
import com.openkindlerss.library.application.EntrySummary;
import com.openkindlerss.library.application.EntryWindowQueryStore;
import com.openkindlerss.library.application.FilterCandidate;
import com.openkindlerss.library.application.FilterEvaluation;
import com.openkindlerss.library.application.FilterRuleService;
import com.openkindlerss.library.application.WindowEntryCandidate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 投递窗口候选只读预览应用服务。
 *
 * <p>预览复用当前用户的投递计划、启用订阅与 {@link FilterRuleService#evaluate}（内部共用
 * {@code FilterRuleEvaluator}），保证过滤语义与阶段 4.3 规则预览一致。条目归属时间候选使用
 * {@code COALESCE(published_at, first_seen_at)}，窗口为 {@code [windowStart, windowEnd)}；
 * 候选只包含当前用户启用订阅关系覆盖的来源条目。内容估算优先 {@code READY} 净化 HTML，
 * 否则按安全摘要回退；不读取原始抓取 HTML。预览不写入计划、批次、条目或规则，不调用邮件发送端口。
 *
 * @author zhangjie
 */
@Service
public class DeliveryPreviewService {

    private static final long PER_ITEM_OVERHEAD_BYTES = 512L;
    private static final long CONTAINER_OVERHEAD_BYTES = 2048L;

    private final DeliveryPlanStore plans;
    private final EntryWindowQueryStore windowEntries;
    private final FilterRuleService filterRules;
    private final DeliveryProperties properties;
    private final Clock clock;

    public DeliveryPreviewService(
        DeliveryPlanStore plans,
        EntryWindowQueryStore windowEntries,
        FilterRuleService filterRules,
        DeliveryProperties properties,
        Clock clock) {
        this.plans = plans;
        this.windowEntries = windowEntries;
        this.filterRules = filterRules;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 计算当前用户下一个/指定时刻对应的计划窗口并返回候选清单与估算。
     *
     * @param userId 当前会话用户
     * @param atRaw  可选 ISO-8601 带偏移时间戳；为空时使用当前时钟
     */
    public DeliveryPreviewView preview(UUID userId, String atRaw) {
        DeliveryPlan plan = plans.findByUserId(userId)
            .orElseThrow(DeliveryPreviewService::planNotFound);
        Instant at = parseAt(atRaw);
        ZoneId zone = ZoneId.of(plan.timezone());
        DeliveryWindow window = plan.windowPolicy()
            .nextWindowAt(at, plan.localTime(), zone);

        int maxCandidates = properties.getMaxCandidates();
        List<WindowEntryCandidate> rows = windowEntries.listWindowCandidates(
            userId, window.start(), window.end(), maxCandidates + 1);
        boolean scanTruncated = rows.size() > maxCandidates;
        List<WindowEntryCandidate> scanned = scanTruncated ? rows.subList(0, maxCandidates) : rows;

        List<FilterCandidate> filterCandidates = scanned.stream()
            .map(candidate -> new FilterCandidate(candidate.entry(), candidate.bodyText()))
            .toList();
        FilterEvaluation evaluation = filterRules.evaluate(userId, filterCandidates);

        int excludedByRules = 0;
        List<WindowEntryCandidate> includedCandidates = new ArrayList<>();
        for (int index = 0; index < scanned.size(); index++) {
            if (evaluation.candidateEvaluations().get(index).excluded()) {
                excludedByRules++;
            } else {
                includedCandidates.add(scanned.get(index));
            }
        }

        int maxItems = properties.getMaxItems();
        boolean truncated = includedCandidates.size() > maxItems;
        List<WindowEntryCandidate> selected = truncated
            ? includedCandidates.subList(0, maxItems)
            : includedCandidates;
        List<DeliveryPreviewItem> items = selected.stream()
            .map(DeliveryPreviewService::toItem)
            .toList();
        long estimatedBytes = estimateEpubBytes(items);
        boolean exceedsMaxEpubBytes = estimatedBytes > properties.getMaxEpubBytes();
        DeliveryPreviewSummary summary = new DeliveryPreviewSummary(
            scanned.size(),
            excludedByRules,
            items.size(),
            truncated,
            scanTruncated,
            estimatedBytes,
            exceedsMaxEpubBytes);
        return new DeliveryPreviewView(
            plan.planVersion(),
            plan.ruleVersion(),
            plan.windowPolicy().name(),
            plan.timezone(),
            window.start(),
            window.end(),
            evaluation.enabledRuleCount(),
            maxItems,
            properties.getMaxEpubBytes(),
            items,
            summary);
    }

    private Instant parseAt(String atRaw) {
        if (atRaw == null) {
            return clock.instant();
        }
        String trimmed = atRaw.strip();
        if (trimmed.isEmpty()) {
            throw invalidPreviewTime();
        }
        try {
            return OffsetDateTime.parse(trimmed).toInstant();
        } catch (DateTimeParseException exception) {
            throw invalidPreviewTime();
        }
    }

    private static DeliveryPreviewItem toItem(WindowEntryCandidate candidate) {
        EntrySummary entry = candidate.entry();
        String sanitizedHtml = candidate.sanitizedHtml();
        boolean hasFullText = sanitizedHtml != null && !sanitizedHtml.isBlank();
        String contentSource = hasFullText ? "FULL_TEXT" : "SUMMARY";
        String content = hasFullText
            ? sanitizedHtml
            : (entry.summary() == null ? "" : entry.summary());
        long estimatedBytes = PER_ITEM_OVERHEAD_BYTES
            + utf8Length(entry.title())
            + utf8Length(entry.author())
            + utf8Length(entry.sourceTitle())
            + utf8Length(entry.canonicalUrl())
            + utf8Length(content);
        int contentChars = content.codePointCount(0, content.length());
        return new DeliveryPreviewItem(entry, contentSource, contentChars, estimatedBytes);
    }

    private static long estimateEpubBytes(List<DeliveryPreviewItem> items) {
        if (items.isEmpty()) {
            return 0L;
        }
        long total = CONTAINER_OVERHEAD_BYTES;
        for (DeliveryPreviewItem item : items) {
            total += item.estimatedBytes();
        }
        return total;
    }

    private static long utf8Length(String value) {
        return value == null ? 0L : value.getBytes(StandardCharsets.UTF_8).length;
    }

    private static ApiException planNotFound() {
        return new ApiException(
            HttpStatus.NOT_FOUND,
            "DELIVERY_PLAN_NOT_FOUND",
            "Delivery plan was not configured.",
            false);
    }

    private static ApiException invalidPreviewTime() {
        return new ApiException(
            HttpStatus.BAD_REQUEST,
            "INVALID_PREVIEW_TIME",
            "Preview time must be an ISO-8601 timestamp with offset.",
            false);
    }
}
