package com.openkindlerss.delivery.domain;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

/**
 * 自动投递窗口处理记录领域校验测试。
 */
class DeliveryScheduleRunTest {

    private static final Instant START = Instant.parse("2026-06-14T08:00:00Z");
    private static final Instant END = Instant.parse("2026-06-15T08:00:00Z");

    @Test
    void emptyWindowRequiresNullBatchAndBatchOutcomesRequireBatchId() {
        UUID userId = UUID.randomUUID();
        UUID batchId = UUID.randomUUID();
        new DeliveryScheduleRun(
            UUID.randomUUID(), userId, 1, START, END,
            DeliveryScheduleOutcome.WINDOW_EMPTY, null, END);
        new DeliveryScheduleRun(
            UUID.randomUUID(), userId, 1, START, END,
            DeliveryScheduleOutcome.BATCH_CREATED, batchId, END);
        new DeliveryScheduleRun(
            UUID.randomUUID(), userId, 1, START, END,
            DeliveryScheduleOutcome.BATCH_EXISTING, batchId, END);

        assertThatThrownBy(() -> new DeliveryScheduleRun(
            UUID.randomUUID(), userId, 1, START, END,
            DeliveryScheduleOutcome.WINDOW_EMPTY, batchId, END))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DeliveryScheduleRun(
            UUID.randomUUID(), userId, 1, START, END,
            DeliveryScheduleOutcome.BATCH_CREATED, null, END))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void planVersionAndWindowBoundsAreValidated() {
        UUID userId = UUID.randomUUID();
        assertThatThrownBy(() -> new DeliveryScheduleRun(
            UUID.randomUUID(), userId, 0, START, END,
            DeliveryScheduleOutcome.WINDOW_EMPTY, null, END))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DeliveryScheduleRun(
            UUID.randomUUID(), userId, 1, END, START,
            DeliveryScheduleOutcome.WINDOW_EMPTY, null, END))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
