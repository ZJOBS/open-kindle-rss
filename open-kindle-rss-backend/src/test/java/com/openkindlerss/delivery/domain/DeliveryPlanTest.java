package com.openkindlerss.delivery.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;

/**
 * 投递计划领域对象字符串脱敏测试。
 */
class DeliveryPlanTest {

    @Test
    void toStringRedactsKindleEmail() {
        DeliveryPlan plan = new DeliveryPlan(
            UUID.randomUUID(),
            UUID.randomUUID(),
            true,
            "private.kindle@kindle.example",
            "Asia/Shanghai",
            LocalTime.of(8, 0),
            DeliveryWindowPolicy.DAILY_V1,
            1,
            1,
            Instant.parse("2026-12-21T00:00:00Z"),
            Instant.parse("2026-12-21T08:00:00Z"),
            Instant.parse("2026-12-22T08:00:00Z"));

        assertThat(plan.toString())
            .contains("kindleEmail=<redacted>")
            .doesNotContain("private.kindle")
            .doesNotContain("private.kindle@kindle.example");
    }

    @Test
    void scheduleCursorRequiresCompleteOrderedWindow() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new DeliveryPlan(
            UUID.randomUUID(),
            UUID.randomUUID(),
            true,
            "private.kindle@kindle.example",
            "Asia/Shanghai",
            LocalTime.of(8, 0),
            DeliveryWindowPolicy.DAILY_V1,
            1,
            1,
            Instant.parse("2026-12-21T00:00:00Z"),
            Instant.parse("2026-12-21T08:00:00Z"),
            null))
            .isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new DeliveryPlan(
            UUID.randomUUID(),
            UUID.randomUUID(),
            true,
            "private.kindle@kindle.example",
            "Asia/Shanghai",
            LocalTime.of(8, 0),
            DeliveryWindowPolicy.DAILY_V1,
            1,
            1,
            Instant.parse("2026-12-21T00:00:00Z"),
            Instant.parse("2026-12-22T08:00:00Z"),
            Instant.parse("2026-12-22T08:00:00Z")))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
