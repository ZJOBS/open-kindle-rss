package com.openkindlerss.delivery.application;

import com.openkindlerss.delivery.domain.DeliveryAttempt;
import com.openkindlerss.delivery.domain.DeliveryBatch;

/**
 * 发送领取成功结果：批次已条件转为 {@code SENDING} 并写入发送租约，同时登记了一条
 * {@code SENDING} 投递尝试。
 *
 * @param batch   已领取发送租约的批次
 * @param attempt 本次发送尝试
 * @author zhangjie
 */
public record DeliveryBatchSendClaim(DeliveryBatch batch, DeliveryAttempt attempt) {
}
