package com.openkindlerss.delivery.application;

import java.time.Instant;
import java.util.UUID;

/**
 * 批次快照条目视图；返回不可变元数据、内容来源与字符数，不回显完整正文内容。
 *
 * @param feedEntryId  源条目 ID
 * @param ordinal      批次内从 0 开始的顺序号
 * @param title        标题快照
 * @param author       作者快照，可空
 * @param sourceTitle  来源标题快照，可空
 * @param url          原文链接快照，可空
 * @param publishedAt  发布时间快照，可空
 * @param contentSource 内容来源 FULL_TEXT/SUMMARY
 * @param contentChars 快照内容字符数
 * @author zhangjie
 */
public record DeliveryBatchItemView(
    UUID feedEntryId,
    int ordinal,
    String title,
    String author,
    String sourceTitle,
    String url,
    Instant publishedAt,
    String contentSource,
    int contentChars) {
}
