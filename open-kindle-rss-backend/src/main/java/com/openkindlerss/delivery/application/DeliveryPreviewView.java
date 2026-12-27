package com.openkindlerss.delivery.application;

import io.swagger.v3.oas.annotations.media.Schema;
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
@Schema(description = "投递候选只读预览响应；不创建批次、不修改计划、不发送邮件")
public record DeliveryPreviewView(
    @Schema(description = "预览使用的计划版本") int planVersion,
    @Schema(description = "窗口规则版本") int ruleVersion,
    @Schema(description = "窗口规则名称", example = "DAILY_V1") String windowPolicy,
    @Schema(description = "计划使用的 IANA 时区") String timezone,
    @Schema(description = "窗口起点（含，UTC）") Instant windowStart,
    @Schema(description = "窗口终点（不含，UTC）") Instant windowEnd,
    @Schema(description = "当前用户启用的过滤规则数量") int enabledRuleCount,
    @Schema(description = "单批最大条目数配置") int maxItems,
    @Schema(description = "EPUB 最大字节数配置") long maxEpubBytes,
    @Schema(description = "纳入预览的条目清单，按生效时间倒序") List<DeliveryPreviewItem> items,
    @Schema(description = "汇总与体积估算") DeliveryPreviewSummary summary) {
}
