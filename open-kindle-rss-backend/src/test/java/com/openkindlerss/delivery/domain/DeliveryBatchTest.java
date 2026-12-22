package com.openkindlerss.delivery.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

/**
 * 投递批次领域对象与状态机单元测试。
 */
class DeliveryBatchTest {

    private static final Instant START = Instant.parse("2026-12-16T23:00:00Z");
    private static final Instant END = Instant.parse("2026-12-17T23:00:00Z");

    @Test
    void validatesRequiredFieldsWindowPlanVersionAndManualRequestId() {
        assertThatThrownBy(() -> batch(DeliveryBatchTriggerType.MANUAL, null, START, END, 1))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("trigger request");
        assertThatThrownBy(() -> batch(DeliveryBatchTriggerType.SCHEDULED, null, END, START, 1))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("end after");
        assertThatThrownBy(() -> batch(DeliveryBatchTriggerType.SCHEDULED, null, START, START, 1))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("end after");
        assertThatThrownBy(() -> batch(DeliveryBatchTriggerType.SCHEDULED, null, START, END, 0))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("plan version");
    }

    @Test
    void toStringDoesNotExposeArtifactLocationOrFullHash() {
        byte[] hash = new byte[32];
        hash[0] = 1;
        DeliveryBatch batch = new DeliveryBatch(
            UUID.randomUUID(),
            UUID.randomUUID(),
            DeliveryBatchTriggerType.SCHEDULED,
            null,
            START,
            END,
            "UTC",
            1,
            DeliveryBatchStatus.READY,
            START,
            START,
            END,
            null,
            "book.epub",
            hash,
            2048L,
            "epub3-java-1",
            "v1",
            "/private/artifacts/book.epub",
            null,
            null,
            null,
            null);
        String text = batch.toString();
        assertThat(text)
            .contains("status=READY")
            .contains("epubSizeBytes=2048")
            .contains("epubGeneratorVersion=epub3-java-1")
            .contains("epubTemplateVersion=v1")
            .doesNotContain("/private/artifacts")
            .doesNotContain("0100000000000000");
    }

    @Test
    void validatesEpubMetadataCompletenessAndPositiveSize() {
        assertThatThrownBy(() -> batchWithEpub(0L, "epub3-java-1", "v1"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("positive");
        assertThatThrownBy(() -> batchWithEpub(100L, null, "v1"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("complete");
        assertThatThrownBy(() -> batchWithEpub(100L, "epub3-java-1", " "))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("complete");
        assertThatThrownBy(() -> batchWithEpub(null, "epub3-java-1", "v1"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("complete");
    }

    private static DeliveryBatch batchWithEpub(
        Long sizeBytes, String generatorVersion, String templateVersion) {
        return new DeliveryBatch(
            UUID.randomUUID(),
            UUID.randomUUID(),
            DeliveryBatchTriggerType.SCHEDULED,
            null,
            START,
            END,
            "UTC",
            1,
            DeliveryBatchStatus.READY,
            START,
            START,
            END,
            null,
            "book.epub",
            new byte[32],
            sizeBytes,
            generatorVersion,
            templateVersion,
            "batches/book.epub",
            null,
            null,
            null,
            null);
    }

    @Test
    void stateMachineDefinesCancellableAndAllowedTransitions() {
        assertThat(DeliveryBatchStatus.PLANNED.canTransitionTo(DeliveryBatchStatus.BUILDING)).isTrue();
        assertThat(DeliveryBatchStatus.PLANNED.canTransitionTo(DeliveryBatchStatus.READY)).isFalse();
        assertThat(DeliveryBatchStatus.BUILDING.canTransitionTo(DeliveryBatchStatus.READY)).isTrue();
        assertThat(DeliveryBatchStatus.BUILDING.canTransitionTo(DeliveryBatchStatus.FAILED)).isTrue();
        assertThat(DeliveryBatchStatus.BUILDING.canTransitionTo(DeliveryBatchStatus.BUILDING)).isFalse();
        assertThat(DeliveryBatchStatus.READY.canTransitionTo(DeliveryBatchStatus.SENDING)).isTrue();
        assertThat(DeliveryBatchStatus.SENDING.canTransitionTo(DeliveryBatchStatus.SENT)).isTrue();
        assertThat(DeliveryBatchStatus.SENDING.canTransitionTo(DeliveryBatchStatus.UNCERTAIN)).isTrue();
        assertThat(DeliveryBatchStatus.SENT.canTransitionTo(DeliveryBatchStatus.CANCELLED)).isFalse();
        assertThat(DeliveryBatchStatus.UNCERTAIN.cancellable()).isFalse();
        assertThat(DeliveryBatchStatus.SENDING.cancellable()).isFalse();
        assertThat(DeliveryBatchStatus.SENT.cancellable()).isFalse();
        assertThat(DeliveryBatchStatus.PLANNED.cancellable()).isTrue();
        assertThat(DeliveryBatchStatus.FAILED.canTransitionTo(DeliveryBatchStatus.CANCELLED)).isTrue();
        assertThat(DeliveryBatchStatus.CANCELLED.canTransitionTo(DeliveryBatchStatus.PLANNED)).isFalse();
    }

    private static DeliveryBatch batch(
        DeliveryBatchTriggerType type,
        UUID requestId,
        Instant start,
        Instant end,
        int planVersion) {
        return new DeliveryBatch(UUID.randomUUID(), UUID.randomUUID(),
            type,
            requestId,
            start,
            end,
            "UTC",
            planVersion,
            DeliveryBatchStatus.PLANNED,
            START,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null);
    }
}
