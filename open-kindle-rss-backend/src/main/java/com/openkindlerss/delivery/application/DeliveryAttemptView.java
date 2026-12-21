package com.openkindlerss.delivery.application;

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
public record DeliveryAttemptView(
    UUID id,
    int attemptNo,
    String status,
    Instant startedAt,
    Instant finishedAt,
    String smtpMessageId,
    String errorCode,
    String sanitizedDetail) {
}
