package com.openkindlerss.delivery.application;

import com.openkindlerss.delivery.domain.DeliveryBatch;

/**
 * 批次列表行：批次摘要与条目数量。
 *
 * @param batch     批次领域对象
 * @param itemCount 不可变快照条目数
 * @author zhangjie
 */
public record DeliveryBatchSummary(DeliveryBatch batch, int itemCount) {
}
