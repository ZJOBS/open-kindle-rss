package com.openkindlerss.delivery.application;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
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
@Schema(description = "投递计划视图；仅返回脱敏收件邮箱与公开调度配置")
public record DeliveryPlanView(
    @Schema(description = "计划主键", format = "uuid") UUID id,
    @Schema(description = "是否启用定时投递") boolean enabled,
    @Schema(description = "脱敏后的 Kindle 收件邮箱") String kindleEmailMasked,
    @Schema(description = "IANA 时区标识", example = "Asia/Shanghai") String timezone,
    @Schema(description = "本地投递时间（HH:mm:ss）", example = "08:30:00")
    @JsonFormat(pattern = "HH:mm:ss") LocalTime localTime,
    @Schema(description = "规范化后的调度配置") ScheduleConfigView scheduleConfig,
    @Schema(description = "窗口规则版本号") int ruleVersion,
    @Schema(description = "计划版本号；每次保存递增") int planVersion,
    @Schema(description = "最近更新时间（UTC）") Instant updatedAt) {

    /**
     * 受服务端白名单 schema 约束的调度配置视图。
     *
     * @param windowPolicy 窗口规则名称
     */
    @Schema(description = "按服务端白名单保存的调度配置")
    public record ScheduleConfigView(
        @Schema(description = "窗口规则名称，当前仅支持 DAILY_V1", example = "DAILY_V1")
        String windowPolicy) {
    }
}
