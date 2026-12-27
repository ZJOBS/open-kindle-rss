package com.openkindlerss.delivery.application;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * 批次投递尝试视图；不包含收件地址哈希或 SMTP 对话内容。
 *
 * @param id              尝试主键
 * @param attemptNo       批次内尝试序号
 * @param status          尝试状态
 * @param startedAt       开始时间（UTC），可空
 * @param finishedAt      结束时间（UTC），可空
 * @param smtpMessageId   SMTP 返回消息 ID，可空
 * @param errorCode       稳定错误码，可空
 * @param sanitizedDetail 脱敏错误详情，可空
 * @author zhangjie
 */
@Schema(description = "批次投递尝试视图；不包含收件地址哈希或 SMTP 对话内容")
public record DeliveryAttemptView(
    @Schema(description = "尝试主键", format = "uuid") UUID id,
    @Schema(description = "批次内尝试序号") int attemptNo,
    @Schema(description = "尝试状态") String status,
    @Schema(description = "开始时间（UTC），可为空") Instant startedAt,
    @Schema(description = "结束时间（UTC），可为空") Instant finishedAt,
    @Schema(description = "SMTP 返回的消息 ID，可为空") String smtpMessageId,
    @Schema(description = "稳定错误码，可为空") String errorCode,
    @Schema(description = "脱敏错误详情，可为空") String sanitizedDetail) {
}
