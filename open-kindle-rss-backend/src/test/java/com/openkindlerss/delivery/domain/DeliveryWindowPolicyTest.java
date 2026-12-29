package com.openkindlerss.delivery.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;

/**
 * 版本化窗口规则单元测试：普通日、跨午夜、夏令时跳时/重叠与下一窗口计算。
 */
class DeliveryWindowPolicyTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");

    @Test
    void dailyWindowUsesConfiguredLocalTimeAndPreviousLocalDate() {
        DeliveryWindow window = DeliveryWindowPolicy.DAILY_V1.windowEndingOn(
            LocalDate.of(2026, 6, 15),
            LocalTime.of(8, 0),
            NEW_YORK);

        assertThat(window.start()).isEqualTo(Instant.parse("2026-06-14T12:00:00Z"));
        assertThat(window.end()).isEqualTo(Instant.parse("2026-06-15T12:00:00Z"));
        assertThat(window.policy()).isEqualTo(DeliveryWindowPolicy.DAILY_V1);
        assertThat(window.zone()).isEqualTo(NEW_YORK);
        assertThat(Duration.between(window.start(), window.end())).isEqualTo(Duration.ofHours(24));
    }

    @Test
    void dailyWindowHandlesLocalMidnightBoundary() {
        DeliveryWindow window = DeliveryWindowPolicy.DAILY_V1.windowEndingOn(
            LocalDate.of(2026, 6, 15),
            LocalTime.MIDNIGHT,
            SHANGHAI);

        assertThat(window.start()).isEqualTo(Instant.parse("2026-06-13T16:00:00Z"));
        assertThat(window.end()).isEqualTo(Instant.parse("2026-06-14T16:00:00Z"));
    }

    @Test
    void springForwardDayCanBeTwentyThreeHoursAndGapTimeShiftsForward() {
        // 2026-03-08 02:00 纽约进入夏令时；03:00 边界窗口为 23 小时。
        DeliveryWindow twentyThreeHours = DeliveryWindowPolicy.DAILY_V1.windowEndingOn(
            LocalDate.of(2026, 3, 8),
            LocalTime.of(3, 0),
            NEW_YORK);
        assertThat(twentyThreeHours.start()).isEqualTo(Instant.parse("2026-03-07T08:00:00Z"));
        assertThat(twentyThreeHours.end()).isEqualTo(Instant.parse("2026-03-08T07:00:00Z"));
        assertThat(Duration.between(twentyThreeHours.start(), twentyThreeHours.end()))
            .isEqualTo(Duration.ofHours(23));

        // 02:30 在跳时缺口内，按候选策略向后顺延一小时到 03:30 EDT。
        DeliveryWindow gap = DeliveryWindowPolicy.DAILY_V1.windowEndingOn(
            LocalDate.of(2026, 3, 8),
            LocalTime.of(2, 30),
            NEW_YORK);
        assertThat(gap.end()).isEqualTo(Instant.parse("2026-03-08T07:30:00Z"));
    }

    @Test
    void fallBackOverlapPicksEarlierOccurrenceAndCanBeTwentyFiveHours() {
        // 2026-11-01 01:30 出现两次；DAILY_V1 取较早一次（EDT，UTC-4）。
        DeliveryWindow overlap = DeliveryWindowPolicy.DAILY_V1.windowEndingOn(
            LocalDate.of(2026, 11, 1),
            LocalTime.of(1, 30),
            NEW_YORK);
        assertThat(overlap.end()).isEqualTo(Instant.parse("2026-11-01T05:30:00Z"));
        assertThat(overlap.start()).isEqualTo(Instant.parse("2026-10-31T05:30:00Z"));

        // 02:30 位于回拨之后，边界从 EDT 落到 EST，窗口为 25 小时。
        DeliveryWindow twentyFiveHours = DeliveryWindowPolicy.DAILY_V1.windowEndingOn(
            LocalDate.of(2026, 11, 1),
            LocalTime.of(2, 30),
            NEW_YORK);
        assertThat(twentyFiveHours.start()).isEqualTo(Instant.parse("2026-10-31T06:30:00Z"));
        assertThat(twentyFiveHours.end()).isEqualTo(Instant.parse("2026-11-01T07:30:00Z"));
        assertThat(Duration.between(twentyFiveHours.start(), twentyFiveHours.end()))
            .isEqualTo(Duration.ofHours(25));
    }

    @Test
    void nextWindowSelectsTodayOrTomorrowBoundaryBasedOnInstant() {
        LocalTime localTime = LocalTime.of(8, 0);

        // 当地 07:59:59，尚未到达当天 08:00 边界，窗口结束于当天。
        DeliveryWindow beforeBoundary = DeliveryWindowPolicy.DAILY_V1.nextWindowAt(
            Instant.parse("2026-06-15T11:59:59Z"), localTime, NEW_YORK);
        assertThat(beforeBoundary.start()).isEqualTo(Instant.parse("2026-06-14T12:00:00Z"));
        assertThat(beforeBoundary.end()).isEqualTo(Instant.parse("2026-06-15T12:00:00Z"));

        // 恰在边界时刻视为已过当前窗口，选择下一个窗口。
        DeliveryWindow atBoundary = DeliveryWindowPolicy.DAILY_V1.nextWindowAt(
            Instant.parse("2026-06-15T12:00:00Z"), localTime, NEW_YORK);
        assertThat(atBoundary.start()).isEqualTo(Instant.parse("2026-06-15T12:00:00Z"));
        assertThat(atBoundary.end()).isEqualTo(Instant.parse("2026-06-16T12:00:00Z"));

        // UTC 与当地日期不同时，按计划时区当地日期选择窗口。
        DeliveryWindow shanghai = DeliveryWindowPolicy.DAILY_V1.nextWindowAt(
            Instant.parse("2026-06-15T23:30:00Z"), localTime, SHANGHAI);
        assertThat(shanghai.start()).isEqualTo(Instant.parse("2026-06-15T00:00:00Z"));
        assertThat(shanghai.end()).isEqualTo(Instant.parse("2026-06-16T00:00:00Z"));
    }

    @Test
    void countDueWindowsCountsConsecutiveUnprocessedBoundariesWithoutSkipping() {
        LocalTime localTime = LocalTime.of(8, 0);
        // 下一窗口终点为 6-13 08:00 UTC。
        Instant windowEnd = Instant.parse("2026-06-13T08:00:00Z");

        // 尚未到达窗口终点时不积压。
        assertThat(DeliveryWindowPolicy.DAILY_V1.countDueWindows(
            windowEnd, localTime, ZoneId.of("UTC"), Instant.parse("2026-06-13T07:59:59Z")))
            .isZero();
        // 恰在窗口终点时计入该窗口。
        assertThat(DeliveryWindowPolicy.DAILY_V1.countDueWindows(
            windowEnd, localTime, ZoneId.of("UTC"), Instant.parse("2026-06-13T08:00:00Z")))
            .isEqualTo(1);
        // 关机到 6-15 10:00：6-13、6-14、6-15 三个原计划窗口均到期。
        assertThat(DeliveryWindowPolicy.DAILY_V1.countDueWindows(
            windowEnd, localTime, ZoneId.of("UTC"), Instant.parse("2026-06-15T10:00:00Z")))
            .isEqualTo(3);
        // 当天 08:00 前只算到前一天，不把当天尚未到终点的窗口计入积压。
        assertThat(DeliveryWindowPolicy.DAILY_V1.countDueWindows(
            windowEnd, localTime, ZoneId.of("UTC"), Instant.parse("2026-06-15T07:59:59Z")))
            .isEqualTo(2);
        // 非 UTC 计划按计划时区本地日期边界计数：纽约 6-14 23:00（UTC 6-15 03:00）仍只有两个窗口到期。
        assertThat(DeliveryWindowPolicy.DAILY_V1.countDueWindows(
            Instant.parse("2026-06-13T12:00:00Z"),
            localTime,
            NEW_YORK,
            Instant.parse("2026-06-15T03:00:00Z")))
            .isEqualTo(2);

        assertThatThrownBy(() -> DeliveryWindowPolicy.DAILY_V1.countDueWindows(
            null, localTime, ZoneId.of("UTC"), Instant.parse("2026-06-15T10:00:00Z")))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void policyVersionLookupRejectsUnknownVersion() {
        assertThat(DeliveryWindowPolicy.fromVersion(1)).isEqualTo(DeliveryWindowPolicy.DAILY_V1);
        assertThat(DeliveryWindowPolicy.DAILY_V1.policyVersion()).isEqualTo(1);
        assertThatThrownBy(() -> DeliveryWindowPolicy.fromVersion(2))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void deliveryWindowRejectsInvalidRangeOrNullFields() {
        Instant start = Instant.parse("2026-06-14T12:00:00Z");
        assertThatThrownBy(() -> new DeliveryWindow(start, start, NEW_YORK, DeliveryWindowPolicy.DAILY_V1))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DeliveryWindow(
            start.plusSeconds(1), start, NEW_YORK, DeliveryWindowPolicy.DAILY_V1))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DeliveryWindow(null, start, NEW_YORK, DeliveryWindowPolicy.DAILY_V1))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
