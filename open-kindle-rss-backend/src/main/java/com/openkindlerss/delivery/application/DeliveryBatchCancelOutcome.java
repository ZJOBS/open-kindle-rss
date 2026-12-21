package com.openkindlerss.delivery.application;

import com.openkindlerss.delivery.domain.DeliveryBatch;

/**
 * 批次取消命令结果。
 *
 * @param status 取消结果分类
 * @param batch  成功或已取消时返回的批次；其他分类为空
 * @author zhangjie
 */
public record DeliveryBatchCancelOutcome(CancelStatus status, DeliveryBatch batch) {

    /**
     * 取消结果分类。
     */
    public enum CancelStatus {
        /** 本次从可取消状态转为 CANCELLED。 */
        CANCELLED,
        /** 批次已处于 CANCELLED，按幂等返回。 */
        ALREADY_CANCELLED,
        /** 批次不存在或不属于当前用户。 */
        NOT_FOUND,
        /** 批次处于不允许取消的状态。 */
        NOT_CANCELLABLE
    }
}
