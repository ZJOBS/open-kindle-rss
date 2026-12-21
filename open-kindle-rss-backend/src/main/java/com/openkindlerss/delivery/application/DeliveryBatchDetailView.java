package com.openkindlerss.delivery.application;

import java.util.List;

/**
 * 单个批次详情响应：批次摘要、不可变条目快照与投递尝试列表。
 *
 * @param batch    批次摘要
 * @param items    按 ordinal 升序的快照条目
 * @param attempts 按 attemptNo 升序的投递尝试（当前阶段为空）
 * @author zhangjie
 */
public record DeliveryBatchDetailView(
    DeliveryBatchView batch,
    List<DeliveryBatchItemView> items,
    List<DeliveryAttemptView> attempts) {

    public DeliveryBatchDetailView {
        items = List.copyOf(items);
        attempts = List.copyOf(attempts);
    }
}
