package com.openkindlerss.delivery.application;

/**
 * 手动创建批次结果：{@code created=false} 表示命中幂等键并返回既有批次。
 *
 * @param detail  批次详情视图
 * @param created 本次是否新建批次
 * @author zhangjie
 */
public record DeliveryBatchCreationResult(DeliveryBatchDetailView detail, boolean created) {
}
