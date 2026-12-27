package com.openkindlerss.delivery.application;

import com.openkindlerss.delivery.domain.DeliveryPlan;

import java.time.Instant;
import java.util.List;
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
     * 锁定并读取当前用户的投递计划，用于自动调度事务内串行推进窗口。
     */
    Optional<DeliveryPlan> lockByUserId(UUID userId);

    /**
     * 查询已启用且待处理窗口已到期（或尚未初始化游标）的计划；
     * 按待处理窗口终点/更新时间从早到晚排序，单次最多返回 {@code limit} 条。
     */
    List<DeliveryPlan> findDueSchedules(Instant now, int limit);

    /**
     * 原子创建或更新当前用户计划：首次保存 {@code planVersion=1}，之后每次保存递增版本并保留主键。
     */
    DeliveryPlan upsert(DeliveryPlanDraft draft);

    /**
     * 为缺少窗口游标的已启用计划初始化下一待处理窗口。
     */
    boolean initializeSchedule(UUID userId, Instant nextWindowStart, Instant nextWindowEnd);

    /**
     * 仅当窗口终点与计划版本仍匹配时推进下一待处理窗口，防止并发触发覆盖新游标。
     */
    boolean advanceSchedule(
        UUID userId,
        int expectedPlanVersion,
        Instant expectedWindowEnd,
        Instant nextWindowStart,
        Instant nextWindowEnd);
}
