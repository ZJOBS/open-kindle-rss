package com.openkindlerss.delivery.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;

/**
 * 用户投递计划对应的版本化窗口规则。
 *
 * <p>首版仅提供 {@link #DAILY_V1}：以用户在计划时区配置的本地投递时间为日界，
 * 一个计划窗口覆盖相邻两个本地投递时间之间的半开区间 {@code [start, end)}。
 * 夏令时重叠时取较早一次出现的时间；夏令时跳过的本地时间按缺口长度向后顺延。
 * 具体“当天”语义（发布时间/首次发现时间、迟到内容与空包）仍属 V-06 TBD 的候选实现。
 *
 * @author zhangjie
 */
public enum DeliveryWindowPolicy {

    /** 每日固定本地时间的 24 小时滚动窗口（夏令时切换日可为 23 或 25 小时）。 */
    DAILY_V1(1);

    private final int version;

    DeliveryWindowPolicy(int version) {
        this.version = version;
    }

    /**
     * 写入 {@code delivery_plan.rule_version} 的策略版本号。
     */
    public int policyVersion() {
        return version;
    }

    /**
     * 按策略版本号恢复窗口规则；未知版本直接拒绝，避免静默改变已有计划语义。
     */
    public static DeliveryWindowPolicy fromVersion(int version) {
        for (DeliveryWindowPolicy policy : values()) {
            if (policy.version == version) {
                return policy;
            }
        }
        throw new IllegalArgumentException("Unsupported delivery window policy version: " + version);
    }

    /**
     * 计算以指定本地日期为触发日（结束边界）的计划窗口。
     *
     * <p>窗口起点为前一个本地日期的同一 {@code localTime}，终点为 {@code localDate} 的
     * {@code localTime}；使用 {@link java.time.ZonedDateTime#ofLocal} 的固定夏令时策略。
     */
    public DeliveryWindow windowEndingOn(LocalDate localDate, LocalTime localTime, ZoneId zone) {
        Instant end = resolve(localDate, localTime, zone);
        Instant start = resolve(localDate.minusDays(1), localTime, zone);
        return new DeliveryWindow(start, end, zone, this);
    }

    /**
     * 计算给定时刻之后（或恰在触发时刻时的下一个）待执行计划窗口。
     *
     * <p>若 {@code at} 早于当地当天 {@code localTime}，窗口结束于当天边界；否则结束于次日边界。
     */
    public DeliveryWindow nextWindowAt(Instant at, LocalTime localTime, ZoneId zone) {
        LocalDate localDate = at.atZone(zone).toLocalDate();
        Instant todayBoundary = resolve(localDate, localTime, zone);
        LocalDate endDate = at.isBefore(todayBoundary) ? localDate : localDate.plusDays(1);
        return windowEndingOn(endDate, localTime, zone);
    }

    /**
     * 统计从 {@code windowEnd} 起已到期（窗口终点不晚于 {@code now}）的连续计划窗口数量。
     *
     * <p>仅统计未处理的原计划窗口，不改变窗口时间、不跳过任何窗口；用于积压限速判断。
     * {@code DAILY_V1} 的窗口终点按计划时区的本地日边界逐日推进，因此按本地日期差计算。
     */
    public long countDueWindows(
        Instant windowEnd, LocalTime localTime, ZoneId zone, Instant now) {
        if (windowEnd == null || localTime == null || zone == null || now == null) {
            throw new IllegalArgumentException("window backlog inputs must not be null");
        }
        if (windowEnd.isAfter(now)) {
            return 0;
        }
        LocalDate firstEndDate = windowEnd.atZone(zone).toLocalDate();
        LocalDate today = now.atZone(zone).toLocalDate();
        Instant todayBoundary = resolve(today, localTime, zone);
        LocalDate lastEndDate = now.isBefore(todayBoundary) ? today.minusDays(1) : today;
        if (lastEndDate.isBefore(firstEndDate)) {
            return 0;
        }
        return ChronoUnit.DAYS.between(firstEndDate, lastEndDate) + 1;
    }

    private static Instant resolve(LocalDate localDate, LocalTime localTime, ZoneId zone) {
        // 固定策略由 JDK 语义保证：重叠取较早偏移，跳时不存在时刻向后顺延缺口长度。
        return ZonedDateTime.ofLocal(LocalDateTime.of(localDate, localTime), zone, null).toInstant();
    }
}
