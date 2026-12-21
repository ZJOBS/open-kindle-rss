package com.openkindlerss.delivery.domain;

import java.time.Instant;
import java.time.ZoneId;

/**
 * 由版本化窗口规则计算出的 UTC 投递窗口半开区间 {@code [start, end)}。
 *
 * @param start  窗口起点（含，UTC）
 * @param end    窗口终点（不含，UTC）
 * @param zone   计算使用的计划时区
 * @param policy 使用的窗口规则
 * @author zhangjie
 */
public record DeliveryWindow(
    Instant start,
    Instant end,
    ZoneId zone,
    DeliveryWindowPolicy policy) {

    public DeliveryWindow {
        if (start == null || end == null || zone == null || policy == null) {
            throw new IllegalArgumentException("Delivery window fields must not be null");
        }
        if (!end.isAfter(start)) {
            throw new IllegalArgumentException("Delivery window must end after it starts");
        }
    }
}
