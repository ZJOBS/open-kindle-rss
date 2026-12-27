package com.openkindlerss.delivery.application;

import com.openkindlerss.config.DeliveryProperties;
import com.openkindlerss.delivery.domain.DeliveryPlan;
import com.openkindlerss.delivery.domain.DeliveryWindow;
import com.openkindlerss.library.application.EntryWindowQueryStore;
import com.openkindlerss.library.application.FilterCandidate;
import com.openkindlerss.library.application.FilterEvaluation;
import com.openkindlerss.library.application.FilterRuleService;
import com.openkindlerss.library.application.WindowEntryCandidate;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Component;

/**
 * 投递窗口候选选择器：只读复用启用订阅过滤、窗口规则与过滤规则评估。
 *
 * <p>预览与批次快照共用本选择器，确保候选范围、排序、规则排除与截断语义一致。
 * 候选只包含当前用户启用订阅关系覆盖的来源条目；窗口为
 * {@code COALESCE(published_at, first_seen_at) ∈ [windowStart, windowEnd)}。本类不写入任何状态，
 * 也不调用邮件发送端口。
 *
 * @author zhangjie
 */
@Component
public class DeliveryCandidateSelector {

    private final EntryWindowQueryStore windowEntries;
    private final FilterRuleService filterRules;
    private final DeliveryProperties properties;

    public DeliveryCandidateSelector(
        EntryWindowQueryStore windowEntries,
        FilterRuleService filterRules,
        DeliveryProperties properties) {
        this.windowEntries = windowEntries;
        this.filterRules = filterRules;
        this.properties = properties;
    }

    /**
     * 计算计划在给定时刻对应的窗口并选出最终候选条目。
     *
     * @param userId 当前用户 ID
     * @param plan   当前用户投递计划
     * @param at     计算窗口使用的时刻（UTC）
     */
    public DeliveryCandidateSelection select(UUID userId, DeliveryPlan plan, Instant at) {
        ZoneId zone = ZoneId.of(plan.timezone());
        DeliveryWindow window = plan.windowPolicy()
            .nextWindowAt(at, plan.localTime(), zone);
        return selectForWindow(userId, plan, window);
    }

    /**
     * 使用已确定的计划窗口选出候选条目，不按当前时刻重算窗口。
     *
     * <p>自动调度在关机补跑或 misfire 后沿用持久游标中的原窗口，避免把历史窗口静默改成
     * 当前日窗口；手动手动创建/预览仍通过 {@link #select(UUID, DeliveryPlan, Instant)} 计算窗口。
     *
     * @param userId 当前用户 ID
     * @param plan   当前用户投递计划
     * @param window 已计算或持久化的计划窗口
     */
    public DeliveryCandidateSelection selectForWindow(
        UUID userId, DeliveryPlan plan, DeliveryWindow window) {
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
        return new DeliveryCandidateSelection(
            plan,
            window,
            evaluation.enabledRuleCount(),
            scanned.size(),
            excludedByRules,
            truncated,
            scanTruncated,
            selected);
    }
}
