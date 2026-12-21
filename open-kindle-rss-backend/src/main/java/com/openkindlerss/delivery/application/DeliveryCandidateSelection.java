package com.openkindlerss.delivery.application;

import com.openkindlerss.delivery.domain.DeliveryPlan;
import com.openkindlerss.delivery.domain.DeliveryWindow;
import com.openkindlerss.library.application.WindowEntryCandidate;

import java.util.List;

/**
 * 按投递计划窗口选出的候选条目结果，供只读预览与批次快照共同使用。
 *
 * @param plan                  使用的投递计划快照
 * @param window                计算出的 UTC 半开窗口
 * @param enabledRuleCount      当前用户启用的过滤规则数量
 * @param windowEntries         实际扫描的窗口条目数（受 maxCandidates 限制）
 * @param excludedByRules       被启用规则排除的条目数
 * @param truncated             是否存在通过规则但因 maxItems 上限未纳入的条目
 * @param scanTruncated         是否因 maxCandidates 截断扫描
 * @param selectedCandidates    最终纳入且按生效时间倒序的候选条目（不超过 maxItems）
 * @author zhangjie
 */
public record DeliveryCandidateSelection(
    DeliveryPlan plan,
    DeliveryWindow window,
    int enabledRuleCount,
    int windowEntries,
    int excludedByRules,
    boolean truncated,
    boolean scanTruncated,
    List<WindowEntryCandidate> selectedCandidates) {

    public DeliveryCandidateSelection {
        selectedCandidates = List.copyOf(selectedCandidates);
    }
}
