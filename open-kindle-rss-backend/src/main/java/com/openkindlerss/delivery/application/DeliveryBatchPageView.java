package com.openkindlerss.delivery.application;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 当前用户批次分页响应。
 *
 * @param items      当前页批次摘要（按创建时间倒序）
 * @param nextCursor 下一页 opaque 游标；没有更多数据时为 null
 * @author zhangjie
 */
@Schema(description = "当前用户投递批次分页响应")
public record DeliveryBatchPageView(
    @Schema(description = "当前页批次摘要，按创建时间倒序") List<DeliveryBatchView> items,
    @Schema(description = "下一页 opaque 游标；没有更多数据时为 null") String nextCursor) {

    public DeliveryBatchPageView {
        items = List.copyOf(items);
    }
}
