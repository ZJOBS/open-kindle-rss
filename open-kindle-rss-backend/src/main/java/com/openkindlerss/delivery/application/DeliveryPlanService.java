package com.openkindlerss.delivery.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.delivery.domain.DeliveryPlan;
import com.openkindlerss.delivery.domain.DeliveryWindowPolicy;

import java.time.Clock;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 当前用户投递计划的读取与保存应用服务。
 *
 * <p>Kindle 收件邮箱、IANA 时区、本地时间与受白名单约束的 {@code schedule_config} 全部在服务端校验，
 * 错误不携带原始邮箱值。每次保存通过存储层原子递增 {@code planVersion}；SMTP 凭据不属于用户计划，
 * 本服务不读取也不返回任何 SMTP secret。所有操作以会话用户 ID 为边界。
 *
 * @author zhangjie
 */
@Service
public class DeliveryPlanService {

    private static final int MAX_EMAIL_LENGTH = 320;
    private static final int MAX_LOCAL_PART_LENGTH = 64;
    private static final int MAX_DOMAIN_LENGTH = 255;
    private static final int MAX_TIMEZONE_LENGTH = 64;
    private static final Pattern LOCAL_PART = Pattern.compile("[A-Za-z0-9!#$%&'*+/=?^_`{|}~.-]+");
    private static final Pattern DOMAIN = Pattern.compile(
        "[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+");
    private static final Set<String> IANA_ZONE_IDS = ZoneId.getAvailableZoneIds();

    private final DeliveryPlanStore plans;
    private final Clock clock;

    public DeliveryPlanService(DeliveryPlanStore plans, Clock clock) {
        this.plans = plans;
        this.clock = clock;
    }

    /**
     * 读取当前用户投递计划；尚未配置时返回 404。
     */
    public DeliveryPlanView get(UUID userId) {
        DeliveryPlan plan = plans.findByUserId(userId)
            .orElseThrow(DeliveryPlanService::planNotFound);
        return toView(plan);
    }

    /**
     * 规范化并保存当前用户投递计划；首次创建版本为 1，之后每次保存递增版本。
     */
    public DeliveryPlanView save(
        UUID userId,
        Boolean enabled,
        String kindleEmail,
        String timezone,
        String localTime,
        JsonNode scheduleConfig) {
        String normalizedEmail = normalizeKindleEmail(kindleEmail);
        String normalizedTimezone = normalizeTimezone(timezone);
        LocalTime normalizedLocalTime = parseLocalTime(localTime);
        DeliveryWindowPolicy windowPolicy = parseScheduleConfig(scheduleConfig);
        boolean planEnabled = enabled != null && enabled;
        DeliveryPlan saved = plans.upsert(new DeliveryPlanDraft(
            userId,
            planEnabled,
            normalizedEmail,
            normalizedTimezone,
            normalizedLocalTime,
            windowPolicy,
            clock.instant()));
        return toView(saved);
    }

    private static DeliveryPlanView toView(DeliveryPlan plan) {
        return new DeliveryPlanView(
            plan.id(),
            plan.enabled(),
            maskKindleEmail(plan.kindleEmail()),
            plan.timezone(),
            plan.localTime(),
            new DeliveryPlanView.ScheduleConfigView(plan.windowPolicy().name()),
            plan.ruleVersion(),
            plan.planVersion(),
            plan.updatedAt());
    }

    private static String normalizeKindleEmail(String raw) {
        if (raw == null) {
            throw invalidKindleEmail();
        }
        String trimmed = raw.strip();
        if (trimmed.isEmpty() || trimmed.length() > MAX_EMAIL_LENGTH) {
            throw invalidKindleEmail();
        }
        int at = trimmed.indexOf('@');
        if (at <= 0 || at != trimmed.lastIndexOf('@') || at == trimmed.length() - 1) {
            throw invalidKindleEmail();
        }
        String localPart = trimmed.substring(0, at);
        String domain = trimmed.substring(at + 1).toLowerCase(Locale.ROOT);
        if (localPart.length() > MAX_LOCAL_PART_LENGTH
            || domain.length() > MAX_DOMAIN_LENGTH
            || !LOCAL_PART.matcher(localPart).matches()
            || !DOMAIN.matcher(domain).matches()) {
            throw invalidKindleEmail();
        }
        return localPart + "@" + domain;
    }

    private static String normalizeTimezone(String raw) {
        if (raw == null) {
            throw invalidTimezone();
        }
        String trimmed = raw.strip();
        if (trimmed.isEmpty()
            || trimmed.length() > MAX_TIMEZONE_LENGTH
            || !IANA_ZONE_IDS.contains(trimmed)) {
            throw invalidTimezone();
        }
        return ZoneId.of(trimmed).getId();
    }

    private static LocalTime parseLocalTime(String raw) {
        if (raw == null) {
            throw invalidLocalTime();
        }
        String trimmed = raw.strip();
        if (trimmed.isEmpty()) {
            throw invalidLocalTime();
        }
        try {
            LocalTime parsed = LocalTime.parse(trimmed);
            // PostgreSQL time 列保存到微秒；首版只接受整秒，避免纳秒截断导致响应变化。
            if (parsed.getNano() != 0) {
                throw invalidLocalTime();
            }
            return parsed;
        } catch (DateTimeParseException exception) {
            throw invalidLocalTime();
        }
    }

    private static DeliveryWindowPolicy parseScheduleConfig(JsonNode scheduleConfig) {
        if (scheduleConfig == null || scheduleConfig.isNull()) {
            return DeliveryWindowPolicy.DAILY_V1;
        }
        if (!scheduleConfig.isObject()) {
            throw invalidScheduleConfig();
        }
        Iterator<String> fieldNames = scheduleConfig.fieldNames();
        while (fieldNames.hasNext()) {
            if (!"windowPolicy".equals(fieldNames.next())) {
                throw invalidScheduleConfig();
            }
        }
        JsonNode policyNode = scheduleConfig.get("windowPolicy");
        if (policyNode == null || policyNode.isNull()) {
            return DeliveryWindowPolicy.DAILY_V1;
        }
        if (!policyNode.isTextual()) {
            throw invalidScheduleConfig();
        }
        String rawPolicy = policyNode.asText().strip().toUpperCase(Locale.ROOT);
        try {
            return DeliveryWindowPolicy.valueOf(rawPolicy);
        } catch (IllegalArgumentException exception) {
            throw invalidScheduleConfig();
        }
    }

    private static String maskKindleEmail(String email) {
        int at = email.indexOf('@');
        String localPart = email.substring(0, at);
        String domain = email.substring(at + 1);
        if (localPart.length() <= 1) {
            return "***@" + domain;
        }
        return localPart.charAt(0) + "***@" + domain;
    }

    private static ApiException planNotFound() {
        return new ApiException(
            HttpStatus.NOT_FOUND,
            "DELIVERY_PLAN_NOT_FOUND",
            "Delivery plan was not configured.",
            false);
    }

    private static ApiException invalidKindleEmail() {
        return new ApiException(
            HttpStatus.BAD_REQUEST,
            "INVALID_KINDLE_EMAIL",
            "Kindle email address is invalid.",
            false);
    }

    private static ApiException invalidTimezone() {
        return new ApiException(
            HttpStatus.BAD_REQUEST,
            "INVALID_TIMEZONE",
            "Timezone must be a valid IANA timezone identifier.",
            false);
    }

    private static ApiException invalidLocalTime() {
        return new ApiException(
            HttpStatus.BAD_REQUEST,
            "INVALID_LOCAL_TIME",
            "Local time must be a valid ISO local time with whole seconds.",
            false);
    }

    private static ApiException invalidScheduleConfig() {
        return new ApiException(
            HttpStatus.BAD_REQUEST,
            "INVALID_SCHEDULE_CONFIG",
            "Schedule config must be an object with a supported windowPolicy.",
            false);
    }
}
