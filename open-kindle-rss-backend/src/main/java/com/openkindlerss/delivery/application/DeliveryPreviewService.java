package com.openkindlerss.delivery.application;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.DeliveryProperties;
import com.openkindlerss.delivery.domain.DeliveryPlan;
import com.openkindlerss.library.application.EntrySummary;
import com.openkindlerss.library.application.WindowEntryCandidate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 投递窗口候选只读预览应用服务。
 *
 * <p>预览复用当前用户的投递计划、启用订阅与 {@link DeliveryCandidateSelector}（内部调用
 * {@link com.openkindlerss.library.application.FilterRuleService#evaluate} 并共用
 * {@code FilterRuleEvaluator}），保证过滤语义与阶段 4.3 规则预览及阶段 5.2 批次快照一致。
 * 条目归属时间候选使用 {@code COALESCE(published_at, first_seen_at)}，窗口为
 * {@code [windowStart, windowEnd)}；候选只包含当前用户启用订阅关系覆盖的来源条目。内容估算优先
 * {@code READY} 净化 HTML，否则按安全摘要回退；不读取原始抓取 HTML。预览不写入计划、批次、条目或规则，
 * 不调用邮件发送端口。
 *
 * @author zhangjie
 */
@Service
public class DeliveryPreviewService {

    private static final long PER_ITEM_OVERHEAD_BYTES = 512L;
    private static final long CONTAINER_OVERHEAD_BYTES = 2048L;

    private final DeliveryPlanStore plans;
    private final DeliveryCandidateSelector candidateSelector;
    private final DeliveryProperties properties;
    private final Clock clock;

    public DeliveryPreviewService(
        DeliveryPlanStore plans,
        DeliveryCandidateSelector candidateSelector,
        DeliveryProperties properties,
        Clock clock) {
        this.plans = plans;
        this.candidateSelector = candidateSelector;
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
        DeliveryCandidateSelection selection = candidateSelector.select(userId, plan, at);

        List<DeliveryPreviewItem> items = selection.selectedCandidates().stream()
            .map(DeliveryPreviewService::toItem)
            .toList();
        long estimatedBytes = estimateEpubBytes(items);
        boolean exceedsMaxEpubBytes = estimatedBytes > properties.getMaxEpubBytes();
        DeliveryPreviewSummary summary = new DeliveryPreviewSummary(
            selection.windowEntries(),
            selection.excludedByRules(),
            items.size(),
            selection.truncated(),
            selection.scanTruncated(),
            estimatedBytes,
            exceedsMaxEpubBytes);
        return new DeliveryPreviewView(
            plan.planVersion(),
            plan.ruleVersion(),
            plan.windowPolicy().name(),
            plan.timezone(),
            selection.window().start(),
            selection.window().end(),
            selection.enabledRuleCount(),
            properties.getMaxItems(),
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
        DeliverySelectedContent selectedContent = DeliverySelectedContent.from(candidate);
        String content = selectedContent.content();
        long estimatedBytes = PER_ITEM_OVERHEAD_BYTES
            + utf8Length(entry.title())
            + utf8Length(entry.author())
            + utf8Length(entry.sourceTitle())
            + utf8Length(entry.canonicalUrl())
            + utf8Length(content);
        int contentChars = content.codePointCount(0, content.length());
        return new DeliveryPreviewItem(
            entry, selectedContent.source().name(), contentChars, estimatedBytes);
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
