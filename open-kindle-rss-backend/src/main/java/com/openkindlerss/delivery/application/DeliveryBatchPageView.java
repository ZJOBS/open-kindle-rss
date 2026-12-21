package com.openkindlerss.delivery.application;

import java.util.List;

/**
 * 当前用户批次分页响应。
 *
 * @param items      当前页批次摘要（按创建时间倒序）
 * @param nextCursor 下一页 opaque 游标；没有更多数据时为 null
 * @author zhangjie
 */
public record DeliveryBatchPageView(List<DeliveryBatchView> items, String nextCursor) {

    public DeliveryBatchPageView {
        items = List.copyOf(items);
    }
}
