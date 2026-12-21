package com.openkindlerss.delivery.domain;

/**
 * 投递批次触发类型，对应 {@code app.delivery_batch.trigger_type}。
 *
 * @author zhangjie
 */
public enum DeliveryBatchTriggerType {

    /** 定时窗口自动创建，按用户、窗口与计划版本唯一。 */
    SCHEDULED,
    /** 用户手动创建，按用户与请求幂等键唯一。 */
    MANUAL
}
