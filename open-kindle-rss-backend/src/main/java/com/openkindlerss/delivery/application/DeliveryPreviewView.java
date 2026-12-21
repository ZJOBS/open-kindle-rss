package com.openkindlerss.delivery.application;

import java.time.Instant;
import java.util.List;

/**
 * 投递候选只读预览响应；不创建批次、不修改计划，也不发送邮件。
 *
 * @param planVersion      预览使用的计划版本
 * @param ruleVersion      窗口规则版本
 * @param windowPolicy     窗口规则名称
 * @param timezone         计划时区
 * @param windowStart      窗口起点（含，UTC）
 * @param windowEnd        窗口终点（不含，UTC）
 * @param enabledRuleCount 当前用户启用的过滤规则数量
 * @param maxItems         单批最大条目数配置
 * @param maxEpubBytes     EPUB 最大字节数配置
 * @param items            纳入预览的条目清单（按生效时间倒序）
 * @param summary          汇总与体积估算
 * @author zhangjie
 */
public record DeliveryPreviewView(
    int planVersion,
    int ruleVersion,
    String windowPolicy,
    String timezone,
    Instant windowStart,
    Instant windowEnd,
    int enabledRuleCount,
    int maxItems,
    long maxEpubBytes,
    List<DeliveryPreviewItem> items,
    DeliveryPreviewSummary summary) {
}
