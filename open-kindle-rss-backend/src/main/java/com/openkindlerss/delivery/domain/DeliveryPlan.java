package com.openkindlerss.delivery.domain;

import java.time.Instant;
import java.time.LocalTime;
import java.util.UUID;

/**
 * 当前用户的投递计划快照，映射 {@code app.delivery_plan}。
 *
 * <p>每个用户最多一条计划记录；{@code planVersion} 每次保存递增，{@code ruleVersion}
 * 记录窗口规则版本。SMTP 凭据属于实例级部署配置，不进入本领域对象。
 *
 * @param id           计划主键
 * @param userId       所属用户
 * @param enabled      是否启用自动计划（不表示允许直接发送真实邮件）
 * @param kindleEmail  规范化后的 Kindle 收件邮箱
 * @param timezone     IANA 时区标识
 * @param localTime    计划时区内的本地投递时间
 * @param windowPolicy 版本化窗口规则
 * @param ruleVersion  窗口规则版本号
 * @param planVersion      计划版本号，每次保存递增
 * @param updatedAt        最近更新时间（UTC）
 * @param nextWindowStart         自动调度下一待处理窗口起点（UTC），可空
 * @param nextWindowEnd           自动调度下一待处理窗口终点（UTC），可空
 * @param backlogHoldSince        因跨窗口积压超过阈值而挂起自动推进的时间（UTC），可空
 * @param backlogReleasedThrough  人工确认释放积压后的允许处理水位（UTC），可空
 * @author zhangjie
 */
public record DeliveryPlan(
    UUID id,
    UUID userId,
    boolean enabled,
    String kindleEmail,
    String timezone,
    LocalTime localTime,
    DeliveryWindowPolicy windowPolicy,
    int ruleVersion,
    int planVersion,
    Instant updatedAt,
    Instant nextWindowStart,
    Instant nextWindowEnd,
    Instant backlogHoldSince,
    Instant backlogReleasedThrough) {

    /**
     * 兼容阶段 7.1–7.4 的构造方式，未设置积压挂起/释放状态时二者均为空。
     */
    public DeliveryPlan(
        UUID id,
        UUID userId,
        boolean enabled,
        String kindleEmail,
        String timezone,
        LocalTime localTime,
        DeliveryWindowPolicy windowPolicy,
        int ruleVersion,
        int planVersion,
        Instant updatedAt,
        Instant nextWindowStart,
        Instant nextWindowEnd) {
        this(
            id,
            userId,
            enabled,
            kindleEmail,
            timezone,
            localTime,
            windowPolicy,
            ruleVersion,
            planVersion,
            updatedAt,
            nextWindowStart,
            nextWindowEnd,
            null,
            null);
    }

    public DeliveryPlan {
        if ((nextWindowStart == null) != (nextWindowEnd == null)) {
            throw new IllegalArgumentException(
                "Delivery plan schedule cursor must provide both window boundaries");
        }
        if (nextWindowStart != null && !nextWindowEnd.isAfter(nextWindowStart)) {
            throw new IllegalArgumentException(
                "Delivery plan schedule cursor window must end after it starts");
        }
        if ((backlogHoldSince != null || backlogReleasedThrough != null)
            && (nextWindowStart == null || nextWindowEnd == null)) {
            throw new IllegalArgumentException(
                "Delivery plan backlog state requires a schedule cursor");
        }
    }

    @Override
    public String toString() {
        // 收件邮箱属于敏感配置，日志中不输出完整值。
        return "DeliveryPlan[id=" + id
            + ", userId=" + userId
            + ", enabled=" + enabled
            + ", kindleEmail=<redacted>"
            + ", timezone=" + timezone
            + ", localTime=" + localTime
            + ", windowPolicy=" + windowPolicy
            + ", ruleVersion=" + ruleVersion
            + ", planVersion=" + planVersion
            + ", updatedAt=" + updatedAt
            + ", nextWindowStart=" + nextWindowStart
            + ", nextWindowEnd=" + nextWindowEnd
            + ", backlogHoldSince=" + backlogHoldSince
            + ", backlogReleasedThrough=" + backlogReleasedThrough + "]";
    }
}
