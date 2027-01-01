package com.openkindlerss.delivery.domain;

import java.util.UUID;

/**
 * 批次条目不可变图片快照，映射 {@code app.delivery_batch_item_image}。
 *
 * <p>创建批次时从 {@code app.article_image} 复制；后续正文重试、保留期清理或源图片变化不会影响
 * 已保存快照。只包含重新编码后的 JPEG/PNG 字节与内容哈希。
 *
 * @param batchId      所属批次
 * @param feedEntryId  源条目 ID
 * @param ordinal      条目内图片顺序号，从 0 开始
 * @param sourceUrl    快照正文引用的原始图片绝对 HTTP(S) 地址
 * @param contentHash  图片字节的 SHA-256 小写十六进制哈希
 * @param mediaType    图片 MIME，仅 image/jpeg 或 image/png
 * @param width        像素宽度
 * @param height       像素高度
 * @param bytes        不可变图片字节
 * @author zhangjie
 */
public record DeliveryBatchItemImage(
    UUID batchId,
    UUID feedEntryId,
    int ordinal,
    String sourceUrl,
    String contentHash,
    String mediaType,
    int width,
    int height,
    byte[] bytes) {

    public DeliveryBatchItemImage {
        if (batchId == null || feedEntryId == null || sourceUrl == null || contentHash == null) {
            throw new IllegalArgumentException(
                "Delivery batch item image required fields must not be null");
        }
        if (ordinal < 0 || sourceUrl.isBlank()
            || !contentHash.matches("[0-9a-f]{64}")
            || (!"image/jpeg".equals(mediaType) && !"image/png".equals(mediaType))
            || width <= 0 || height <= 0 || bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("Delivery batch item image is invalid");
        }
    }

    public int sizeBytes() {
        return bytes.length;
    }

    @Override
    public String toString() {
        // 不输出图片字节内容。
        return "DeliveryBatchItemImage[batchId=" + batchId
            + ", feedEntryId=" + feedEntryId
            + ", ordinal=" + ordinal
            + ", contentHash=" + contentHash
            + ", mediaType=" + mediaType
            + ", sizeBytes=" + bytes.length + "]";
    }
}
