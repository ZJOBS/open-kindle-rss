package com.openkindlerss.delivery.application;

import com.openkindlerss.delivery.domain.DeliveryWindowPolicy;

import java.time.Instant;
import java.time.LocalTime;
import java.util.UUID;

/**
 * 保存投递计划的规范化草稿；由存储层原子插入或递增计划版本。
 *
 * @param userId       所属用户
 * @param enabled      是否启用计划
 * @param kindleEmail  规范化后的 Kindle 收件邮箱
 * @param timezone     IANA 时区标识
 * @param localTime    本地投递时间
 * @param windowPolicy 窗口规则
 * @param updatedAt    本次保存时间（UTC）
 * @author zhangjie
 */
public record DeliveryPlanDraft(
    UUID userId,
    boolean enabled,
    String kindleEmail,
    String timezone,
    LocalTime localTime,
    DeliveryWindowPolicy windowPolicy,
    Instant updatedAt) {
}
