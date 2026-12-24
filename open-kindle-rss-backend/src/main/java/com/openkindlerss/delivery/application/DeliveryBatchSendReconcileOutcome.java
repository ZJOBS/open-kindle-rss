package com.openkindlerss.delivery.application;

import com.openkindlerss.delivery.domain.DeliveryBatch;

/**
 * 过期 {@code SENDING} 租约核对结果。
 *
 * @param status 核对分类
 * @param batch  协调后的批次；仅 {@code RECONCILED} 时非空
 * @author zhangjie
 */
public record DeliveryBatchSendReconcileOutcome(Status status, DeliveryBatch batch) {

    /**
     * 租约核对分类。
     */
    public enum Status {
        /** 批次不存在或不属于当前用户。 */
        NOT_FOUND,
        /** 批次当前不处于 SENDING，无需核对。 */
        NOT_SENDING,
        /** SENDING 租约仍在有效期内，发送可能正在进行。 */
        STILL_ACTIVE,
        /** 租约已过期，已保守记为 UNKNOWN/UNCERTAIN 并清除租约。 */
        RECONCILED
    }
}
