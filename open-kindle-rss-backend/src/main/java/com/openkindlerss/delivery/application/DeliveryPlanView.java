package com.openkindlerss.delivery.application;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.Instant;
import java.time.LocalTime;
import java.util.UUID;

/**
 * 返回给 API 的投递计划视图；不包含 SMTP secret，也不回显完整收件邮箱。
 *
 * @param id                计划主键
 * @param enabled           是否启用计划
 * @param kindleEmailMasked 脱敏后的 Kindle 收件邮箱
 * @param timezone          IANA 时区标识
 * @param localTime         本地投递时间
 * @param scheduleConfig    规范化后的调度配置
 * @param ruleVersion       窗口规则版本号
 * @param planVersion       计划版本号
 * @param updatedAt         最近更新时间（UTC）
 * @author zhangjie
 */
public record DeliveryPlanView(
    UUID id,
    boolean enabled,
    String kindleEmailMasked,
    String timezone,
    @JsonFormat(pattern = "HH:mm:ss") LocalTime localTime,
    ScheduleConfigView scheduleConfig,
    int ruleVersion,
    int planVersion,
    Instant updatedAt) {

    /**
     * 受服务端白名单 schema 约束的调度配置视图。
     *
     * @param windowPolicy 窗口规则名称
     */
    public record ScheduleConfigView(String windowPolicy) {
    }
}
