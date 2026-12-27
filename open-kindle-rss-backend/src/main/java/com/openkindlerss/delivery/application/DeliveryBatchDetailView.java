package com.openkindlerss.delivery.application;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 单个批次详情响应：批次摘要、不可变条目快照与投递尝试列表。
 *
 * @param batch    批次摘要
 * @param items    按 ordinal 升序的快照条目
 * @param attempts 按 attemptNo 升序的投递尝试（当前阶段为空）
 * @author zhangjie
 */
@Schema(description = "单个批次详情：批次摘要、不可变条目快照与投递尝试列表")
public record DeliveryBatchDetailView(
    @Schema(description = "批次摘要") DeliveryBatchView batch,
    @Schema(description = "按 ordinal 升序的不可变快照条目") List<DeliveryBatchItemView> items,
    @Schema(description = "按 attemptNo 升序的投递尝试") List<DeliveryAttemptView> attempts) {

    public DeliveryBatchDetailView {
        items = List.copyOf(items);
        attempts = List.copyOf(attempts);
    }
}
