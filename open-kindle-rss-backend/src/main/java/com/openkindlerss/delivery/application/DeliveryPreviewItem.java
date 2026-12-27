package com.openkindlerss.delivery.application;

import com.openkindlerss.library.application.EntrySummary;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 投递预览中的候选条目与估算信息。
 *
 * @param entry          条目元数据
 * @param contentSource  内容来源：{@code FULL_TEXT} 表示 READY 净化正文，{@code SUMMARY} 表示安全摘要回退
 * @param contentChars   所选内容字符数
 * @param estimatedBytes 该条目纳入 EPUB 时的粗略 UTF-8 字节估算（含固定模板开销）
 * @author zhangjie
 */
@Schema(description = "投递预览中的候选条目与内容包括估算")
public record DeliveryPreviewItem(
    @Schema(description = "条目元数据") EntrySummary entry,
    @Schema(description = "内容来源：FULL_TEXT 表示 READY 净化正文，SUMMARY 表示安全摘要回退", example = "FULL_TEXT")
    String contentSource,
    @Schema(description = "所选内容字符数") int contentChars,
    @Schema(description = "纳入 EPUB 时的粗略 UTF-8 字节估算（含固定模板开销）") long estimatedBytes) {
}
