package com.openkindlerss.delivery.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * 投递批次快照状态，映射 {@code app.delivery_batch}。
 *
 * <p>批次保存创建时的实际窗口、时区与计划版本，后续修改计划或源条目不能重算历史窗口。
 * 手动重发通过新的请求键创建新批次，并可用 {@code resentFromBatchId} 记录审计关联。
 *
 * @param id                 批次主键
 * @param userId             所属用户
 * @param triggerType        触发类型
 * @param triggerRequestId   手动批次幂等请求键（MANUAL 必须非空）
 * @param windowStart        窗口起点（含，UTC）
 * @param windowEnd          窗口终点（不含，UTC）
 * @param timezone           计算窗口使用的 IANA 时区
 * @param planVersion        创建批次时的计划版本号
 * @param status             批次状态
 * @param createdAt          创建时间（UTC）
 * @param buildStartedAt     首次构建开始时间（UTC），可空
 * @param readyAt            EPUB 构建完成时间（UTC），可空
 * @param sentAt             邮件投递时间（UTC），可空
 * @param epubFilename       EPUB 文件名，可空
 * @param epubSha256         EPUB SHA-256，可空
 * @param epubSizeBytes      EPUB 字节大小，可空且大于 0
 * @param epubGeneratorVersion EPUB 生成器版本，可空
 * @param epubTemplateVersion EPUB 模板版本，可空
 * @param artifactLocation   EPUB 内部存储位置，可空；不通过用户 API 返回
 * @param lastErrorCode      最近一次失败错误码，可空且不含敏感信息
 * @param leaseOwner         当前构建租约持有者，可空
 * @param leaseUntil         构建租约到期时间（UTC），可空
 * @param resentFromBatchId  显式重发来源批次 ID，可空
 * @author zhangjie
 */
public record DeliveryBatch(
    UUID id,
    UUID userId,
    DeliveryBatchTriggerType triggerType,
    UUID triggerRequestId,
    Instant windowStart,
    Instant windowEnd,
    String timezone,
    int planVersion,
    DeliveryBatchStatus status,
    Instant createdAt,
    Instant buildStartedAt,
    Instant readyAt,
    Instant sentAt,
    String epubFilename,
    byte[] epubSha256,
    Long epubSizeBytes,
    String epubGeneratorVersion,
    String epubTemplateVersion,
    String artifactLocation,
    String lastErrorCode,
    String leaseOwner,
    Instant leaseUntil,
    UUID resentFromBatchId) {

    public DeliveryBatch {
        if (id == null || userId == null || triggerType == null || status == null || createdAt == null) {
            throw new IllegalArgumentException("Delivery batch required fields must not be null");
        }
        if (windowStart == null || windowEnd == null || timezone == null || timezone.isBlank()) {
            throw new IllegalArgumentException("Delivery batch window fields must not be null");
        }
        if (!windowEnd.isAfter(windowStart)) {
            throw new IllegalArgumentException("Delivery batch window must end after it starts");
        }
        if (planVersion <= 0) {
            throw new IllegalArgumentException("Delivery batch plan version must be positive");
        }
        if (triggerType == DeliveryBatchTriggerType.MANUAL && triggerRequestId == null) {
            throw new IllegalArgumentException("Manual delivery batch requires trigger request id");
        }
        if (epubSha256 != null) {
            epubSha256 = epubSha256.clone();
        }
        if (epubSizeBytes != null && epubSizeBytes <= 0) {
            throw new IllegalArgumentException("Delivery batch EPUB size must be positive");
        }
        if (epubSizeBytes != null || epubGeneratorVersion != null || epubTemplateVersion != null) {
            if (epubSizeBytes == null
                || epubGeneratorVersion == null || epubGeneratorVersion.isBlank()
                || epubGeneratorVersion.length() > 64
                || epubTemplateVersion == null || epubTemplateVersion.isBlank()
                || epubTemplateVersion.length() > 64) {
                throw new IllegalArgumentException(
                    "Delivery batch EPUB metadata must be complete and within bounds");
            }
        }
    }

    @Override
    public byte[] epubSha256() {
        return epubSha256 == null ? null : epubSha256.clone();
    }

    @Override
    public String toString() {
        // 不输出内部存储路径或完整 EPUB 哈希；仅保留排错所需状态信息。
        return "DeliveryBatch[id=" + id
            + ", userId=" + userId
            + ", triggerType=" + triggerType
            + ", triggerRequestId=" + triggerRequestId
            + ", windowStart=" + windowStart
            + ", windowEnd=" + windowEnd
            + ", timezone=" + timezone
            + ", planVersion=" + planVersion
            + ", status=" + status
            + ", createdAt=" + createdAt
            + ", buildStartedAt=" + buildStartedAt
            + ", readyAt=" + readyAt
            + ", sentAt=" + sentAt
            + ", epubSizeBytes=" + epubSizeBytes
            + ", epubGeneratorVersion=" + epubGeneratorVersion
            + ", epubTemplateVersion=" + epubTemplateVersion
            + ", lastErrorCode=" + lastErrorCode
            + ", resentFromBatchId=" + resentFromBatchId + "]";
    }
}
