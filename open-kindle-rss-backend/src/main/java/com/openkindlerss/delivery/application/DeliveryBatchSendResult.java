package com.openkindlerss.delivery.application;

/**
 * 显式发送或确认重发结果。
 *
 * @param detail  发送/重发后的批次详情
 * @param created 是否因确认重发新建了批次（新建返回 201，否则 200）
 * @author zhangjie
 */
public record DeliveryBatchSendResult(DeliveryBatchDetailView detail, boolean created) {
}
