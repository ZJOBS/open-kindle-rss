package com.openkindlerss.delivery.application;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * 返回给 API 的投递批次摘要；不暴露内部 artifact 存储位置、租约持有者或完整收件邮箱。
 *
 * @param id               批次主键
 * @param triggerType      触发类型 SCHEDULED/MANUAL
 * @param status           批次状态
 * @param windowStart      窗口起点（含，UTC）
 * @param windowEnd        窗口终点（不含，UTC）
 * @param timezone         计算窗口使用的 IANA 时区
 * @param planVersion      创建批次时的计划版本
 * @param createdAt        创建时间（UTC）
 * @param buildStartedAt   构建开始时间（UTC），可空
 * @param readyAt          EPUB 可下载时间（UTC），可空
 * @param sentAt           SMTP 接受时间（UTC），可空
 * @param itemCount        批次快照条目数
 * @param epubFilename     EPUB 文件名，可空
 * @param epubSha256       EPUB SHA-256 十六进制字符串，可空
 * @param epubSizeBytes    EPUB 字节大小，可空
 * @param epubGeneratorVersion EPUB 生成器版本，可空
 * @param epubTemplateVersion  EPUB 模板版本，可空
 * @param lastErrorCode    最近一次失败错误码，可空
 * @param resentFromBatchId 显式重发来源批次 ID，可空
 * @author zhangjie
 */
@Schema(description = "投递批次摘要；不暴露内部存储位置、租约持有者或完整收件邮箱")
public record DeliveryBatchView(
    @Schema(description = "批次主键", format = "uuid") UUID id,
    @Schema(description = "触发类型：SCHEDULED 或 MANUAL", example = "MANUAL") String triggerType,
    @Schema(description = "批次状态") String status,
    @Schema(description = "窗口起点（含，UTC）") Instant windowStart,
    @Schema(description = "窗口终点（不含，UTC）") Instant windowEnd,
    @Schema(description = "计算窗口使用的 IANA 时区") String timezone,
    @Schema(description = "创建批次时的计划版本") int planVersion,
    @Schema(description = "创建时间（UTC）") Instant createdAt,
    @Schema(description = "构建开始时间（UTC），可为空") Instant buildStartedAt,
    @Schema(description = "EPUB 可下载时间（UTC），可为空") Instant readyAt,
    @Schema(description = "SMTP 接受时间（UTC），可为空") Instant sentAt,
    @Schema(description = "批次快照条目数") int itemCount,
    @Schema(description = "EPUB 文件名，可为空") String epubFilename,
    @Schema(description = "EPUB SHA-256 十六进制摘要，可为空") String epubSha256,
    @Schema(description = "EPUB 字节大小，可为空") Long epubSizeBytes,
    @Schema(description = "EPUB 生成器版本，可为空") String epubGeneratorVersion,
    @Schema(description = "EPUB 模板版本，可为空") String epubTemplateVersion,
    @Schema(description = "最近一次失败错误码，可为空") String lastErrorCode,
    @Schema(description = "显式重发来源批次 ID，可为空", format = "uuid") UUID resentFromBatchId) {
}
