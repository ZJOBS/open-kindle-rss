package com.openkindlerss.delivery.application;

import com.openkindlerss.delivery.domain.DeliveryPlan;

import java.util.Optional;
import java.util.UUID;

/**
 * 投递计划持久化端口；所有查询与更新必须以用户 ID 为边界。
 *
 * @author zhangjie
 */
public interface DeliveryPlanStore {

    /**
     * 查询当前用户的投递计划；尚未配置时返回空。
     */
    Optional<DeliveryPlan> findByUserId(UUID userId);

    /**
     * 原子创建或更新当前用户计划：首次保存 {@code planVersion=1}，之后每次保存递增版本并保留主键。
     */
    DeliveryPlan upsert(DeliveryPlanDraft draft);
}
