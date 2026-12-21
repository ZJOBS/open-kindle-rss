package com.openkindlerss.delivery.application;

/**
 * 投递预览汇总；只描述候选与估算，不表示已创建批次或发送邮件。
 *
 * @param windowEntries        本次实际扫描的窗口内条目数（受 maxCandidates 限制）
 * @param excludedByRules      被启用过滤规则排除的条目数
 * @param included             最终纳入预览的条目数（不超过 maxItems）
 * @param truncated            是否存在通过规则但因 maxItems 上限而未纳入的条目
 * @param scanTruncated        窗口内条目数超过 maxCandidates 扫描上限，结果基于部分扫描
 * @param estimatedEpubBytes   估算 EPUB 字节数（空列表为 0，否则含固定容器开销）
 * @param exceedsMaxEpubBytes  估算体积是否超过系统配置上限
 * @author zhangjie
 */
public record DeliveryPreviewSummary(
    int windowEntries,
    int excludedByRules,
    int included,
    boolean truncated,
    boolean scanTruncated,
    long estimatedEpubBytes,
    boolean exceedsMaxEpubBytes) {
}
