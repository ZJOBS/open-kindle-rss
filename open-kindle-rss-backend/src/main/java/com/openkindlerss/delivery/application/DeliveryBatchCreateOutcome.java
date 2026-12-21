package com.openkindlerss.delivery.application;

import com.openkindlerss.delivery.domain.DeliveryBatch;

/**
 * 批次创建结果；{@code created=false} 表示命中唯一键并返回既有批次。
 *
 * @param batch   新建或既有批次
 * @param created 本次是否新建
 * @author zhangjie
 */
public record DeliveryBatchCreateOutcome(DeliveryBatch batch, boolean created) {
}
