package com.openkindlerss.delivery.domain;

/**
 * 投递尝试状态，对应 {@code app.delivery_attempt.status}。
 *
 * @author zhangjie
 */
public enum DeliveryAttemptStatus {

    /** 已创建尝试记录，尚未开始发送。 */
    CREATED,
    /** 正在提交 SMTP。 */
    SENDING,
    /** SMTP 明确接受。 */
    ACCEPTED,
    /** SMTP 明确拒绝。 */
    REJECTED,
    /** 结果不确定，可能已被接受。 */
    UNKNOWN
}
