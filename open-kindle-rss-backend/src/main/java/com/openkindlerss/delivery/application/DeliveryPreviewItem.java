package com.openkindlerss.delivery.application;

import com.openkindlerss.library.application.EntrySummary;

/**
 * 投递预览中的候选条目与估算信息。
 *
 * @param entry          条目元数据
 * @param contentSource  内容来源：{@code FULL_TEXT} 表示 READY 净化正文，{@code SUMMARY} 表示安全摘要回退
 * @param contentChars   所选内容字符数
 * @param estimatedBytes 该条目纳入 EPUB 时的粗略 UTF-8 字节估算（含固定模板开销）
 * @author zhangjie
 */
public record DeliveryPreviewItem(
    EntrySummary entry,
    String contentSource,
    int contentChars,
    long estimatedBytes) {
}
