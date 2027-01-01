package com.openkindlerss.delivery.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 批次条目的不可变内容快照，映射 {@code app.delivery_batch_item}。
 *
 * <p>快照保存生成批次时的标题、作者、来源、链接、发布时间与正文/摘要；源条目或正文之后更新
 * 不会改写已保存快照。{@code contentSource} 区分 READY 净化 HTML 与安全摘要回退；正文图片
 * 作为不可变子快照随条目一起保存，仅 {@code FULL_TEXT} 条目可能包含图片。
 *
 * @param batchId                所属批次
 * @param feedEntryId            源条目 ID
 * @param ordinal                批次内从 0 开始的顺序号
 * @param titleSnapshot          标题快照
 * @param authorSnapshot         作者快照，可空
 * @param sourceTitleSnapshot    来源标题快照，可空
 * @param urlSnapshot            条目原文链接快照，可空
 * @param publishedAtSnapshot    发布时间快照，可空
 * @param sanitizedContentSnapshot 内容快照：FULL_TEXT 为净化 HTML，SUMMARY 为安全摘要
 * @param contentSource          内容来源
 * @param images                 不可变图片快照列表，按图片顺序号升序
 * @author zhangjie
 */
public record DeliveryBatchItem(
    UUID batchId,
    UUID feedEntryId,
    int ordinal,
    String titleSnapshot,
    String authorSnapshot,
    String sourceTitleSnapshot,
    String urlSnapshot,
    Instant publishedAtSnapshot,
    String sanitizedContentSnapshot,
    DeliveryItemContentSource contentSource,
    List<DeliveryBatchItemImage> images) {

    public DeliveryBatchItem {
        if (batchId == null || feedEntryId == null || contentSource == null) {
            throw new IllegalArgumentException("Delivery batch item required fields must not be null");
        }
        if (ordinal < 0) {
            throw new IllegalArgumentException("Delivery batch item ordinal must not be negative");
        }
        if (titleSnapshot == null || sanitizedContentSnapshot == null) {
            throw new IllegalArgumentException("Delivery batch item snapshots must not be null");
        }
        images = images == null ? List.of() : List.copyOf(images);
    }

    /** 兼容无图片快照调用方的构造器。 */
    public DeliveryBatchItem(
        UUID batchId,
        UUID feedEntryId,
        int ordinal,
        String titleSnapshot,
        String authorSnapshot,
        String sourceTitleSnapshot,
        String urlSnapshot,
        Instant publishedAtSnapshot,
        String sanitizedContentSnapshot,
        DeliveryItemContentSource contentSource) {
        this(batchId, feedEntryId, ordinal, titleSnapshot, authorSnapshot, sourceTitleSnapshot,
            urlSnapshot, publishedAtSnapshot, sanitizedContentSnapshot, contentSource, List.of());
    }

    @Override
    public String toString() {
        // 快照正文可能包含用户内容，日志字符串不输出完整正文。
        return "DeliveryBatchItem[batchId=" + batchId
            + ", feedEntryId=" + feedEntryId
            + ", ordinal=" + ordinal
            + ", titleSnapshot=" + titleSnapshot
            + ", contentSource=" + contentSource
            + ", images=" + images.size()
            + ", contentChars=" + sanitizedContentSnapshot.codePointCount(
                0, sanitizedContentSnapshot.length()) + "]";
    }
}
