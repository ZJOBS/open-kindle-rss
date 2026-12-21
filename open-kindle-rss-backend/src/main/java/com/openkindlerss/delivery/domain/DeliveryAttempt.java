package com.openkindlerss.delivery.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * 批次 SMTP 投递尝试，映射 {@code app.delivery_attempt}。
 *
 * <p>阶段 5.2 只提供只读查询；实际创建与发送由阶段 6 实现。对象不包含完整收件邮箱或 SMTP 密码。
 *
 * @param id               尝试主键
 * @param batchId          所属批次
 * @param attemptNo        批次内尝试序号，从 1 开始
 * @param status           尝试状态
 * @param startedAt        开始时间（UTC），可空
 * @param finishedAt       结束时间（UTC），可空
 * @param smtpMessageId    SMTP 返回消息 ID，可空
 * @param errorCode        稳定错误码，可空
 * @param sanitizedDetail  脱敏后的错误详情，可空
 * @author zhangjie
 */
public record DeliveryAttempt(
    UUID id,
    UUID batchId,
    int attemptNo,
    DeliveryAttemptStatus status,
    Instant startedAt,
    Instant finishedAt,
    String smtpMessageId,
    String errorCode,
    String sanitizedDetail) {

    @Override
    public String toString() {
        // 错误详情已脱敏，但日志仍不输出详情正文。
        return "DeliveryAttempt[id=" + id
            + ", batchId=" + batchId
            + ", attemptNo=" + attemptNo
            + ", status=" + status
            + ", errorCode=" + errorCode + "]";
    }
}
