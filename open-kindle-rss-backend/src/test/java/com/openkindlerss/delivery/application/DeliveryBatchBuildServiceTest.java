package com.openkindlerss.delivery.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.openkindlerss.config.DeliveryProperties;
import com.openkindlerss.delivery.domain.DeliveryBatch;
import com.openkindlerss.delivery.domain.DeliveryBatchItem;
import com.openkindlerss.delivery.domain.DeliveryBatchStatus;
import com.openkindlerss.delivery.domain.DeliveryBatchTriggerType;
import com.openkindlerss.delivery.domain.DeliveryItemContentSource;
import com.openkindlerss.epub.application.EpubArtifact;
import com.openkindlerss.epub.application.EpubBook;
import com.openkindlerss.epub.application.EpubBuildException;
import com.openkindlerss.epub.application.EpubGenerator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * 构建编排服务的租约、成功完成、失败错误码与丢失租约清理行为单元测试。
 */
class DeliveryBatchBuildServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-21T10:00:00Z");
    private static final String OWNER = "worker-1";

    private DeliveryBatchStore store;
    private EpubGenerator generator;
    private EpubArtifactStore artifacts;
    private DeliveryBatchBuildService service;

    @BeforeEach
    void setUp() {
        store = mock(DeliveryBatchStore.class);
        generator = mock(EpubGenerator.class);
        artifacts = mock(EpubArtifactStore.class);
        service = new DeliveryBatchBuildService(
            store, new DeliveryProperties(), generator, artifacts);
    }

    @Test
    void buildNextGeneratesStoresAndMarksReady() throws IOException {
        DeliveryBatch claimed = batch(DeliveryBatchStatus.BUILDING, null);
        DeliveryBatchItem item = item(claimed);
        byte[] bytes = "zip-bytes".getBytes(StandardCharsets.UTF_8);
        byte[] sha = sha256(bytes);
        EpubArtifact artifact = new EpubArtifact(
            bytes, "book.epub", sha, bytes.length, "epub3-java-1", "v1");
        DeliveryBatch ready = readyBatch(claimed, bytes.length);

        when(store.claimNextBuildable(eq(OWNER), eq(NOW), any())).thenReturn(Optional.of(claimed));
        when(store.listItems(claimed.id())).thenReturn(List.of(item));
        when(generator.generate(any(EpubBook.class))).thenReturn(artifact);
        when(store.renewLease(claimed.id(), OWNER, NOW, NOW.plusSeconds(120))).thenReturn(true);
        when(artifacts.store(eq(claimed.id()), any(byte[].class))).thenReturn("batch/file.epub");
        when(store.markReady(
            eq(claimed.id()), eq(OWNER), eq(NOW), eq("book.epub"), aryEq(sha),
            eq((long) bytes.length), eq("epub3-java-1"), eq("v1"), eq("batch/file.epub")))
            .thenReturn(true);
        when(store.findOwned(claimed.id(), claimed.userId())).thenReturn(Optional.of(ready));

        Optional<DeliveryBatch> result = service.buildNext(OWNER, NOW);

        assertThat(result).contains(ready);
        verify(artifacts).store(eq(claimed.id()), aryEq(bytes));
        verify(store).markReady(
            eq(claimed.id()), eq(OWNER), eq(NOW), eq("book.epub"), aryEq(sha),
            eq((long) bytes.length), eq("epub3-java-1"), eq("v1"), eq("batch/file.epub"));
        verify(store, never()).markFailed(any(), anyString(), any(), anyString());
        verify(artifacts, never()).delete(anyString());
    }

    @Test
    void buildNextRecordsStableErrorCodeWhenGeneratorRejectsBook() throws IOException {
        DeliveryBatch claimed = batch(DeliveryBatchStatus.BUILDING, null);
        DeliveryBatch failed = batch(DeliveryBatchStatus.FAILED, "EPUB_TOO_LARGE");
        when(store.claimNextBuildable(eq(OWNER), eq(NOW), any())).thenReturn(Optional.of(claimed));
        when(store.listItems(claimed.id())).thenReturn(List.of(item(claimed)));
        when(generator.generate(any(EpubBook.class)))
            .thenThrow(new EpubBuildException("EPUB_TOO_LARGE", "too large"));
        when(store.markFailed(claimed.id(), OWNER, NOW, "EPUB_TOO_LARGE")).thenReturn(true);
        when(store.findOwned(claimed.id(), claimed.userId())).thenReturn(Optional.of(failed));

        assertThat(service.buildNext(OWNER, NOW)).contains(failed);
        verify(store).markFailed(claimed.id(), OWNER, NOW, "EPUB_TOO_LARGE");
        verify(store, never()).renewLease(any(), anyString(), any(), any());
        verify(artifacts, never()).store(any(), any());
        verify(store, never()).markReady(
            any(), anyString(), any(), anyString(), any(), anyLong(), anyString(), anyString(),
            anyString());
        verify(artifacts, never()).delete(anyString());
    }

    @Test
    void buildNextMapsEmptySnapshotAndUnexpectedFailureToErrorCodes() {
        DeliveryBatch claimed = batch(DeliveryBatchStatus.BUILDING, null);
        DeliveryBatch failed = batch(DeliveryBatchStatus.FAILED, "EPUB_EMPTY_BATCH");
        when(store.claimNextBuildable(eq(OWNER), eq(NOW), any())).thenReturn(Optional.of(claimed));
        when(store.listItems(claimed.id())).thenReturn(List.of());
        when(store.markFailed(claimed.id(), OWNER, NOW, "EPUB_EMPTY_BATCH")).thenReturn(true);
        when(store.findOwned(claimed.id(), claimed.userId())).thenReturn(Optional.of(failed));

        assertThat(service.buildNext(OWNER, NOW)).contains(failed);
        verify(generator, never()).generate(any());
        verify(store).markFailed(claimed.id(), OWNER, NOW, "EPUB_EMPTY_BATCH");

        DeliveryBatch unexpected = batch(DeliveryBatchStatus.BUILDING, null);
        DeliveryBatch failedUnexpected = batch(DeliveryBatchStatus.FAILED, "EPUB_GENERATION_FAILED");
        when(store.claimNextBuildable(eq(OWNER), eq(NOW), any())).thenReturn(Optional.of(unexpected));
        when(store.listItems(unexpected.id())).thenReturn(List.of(item(unexpected)));
        when(generator.generate(any(EpubBook.class))).thenThrow(new IllegalStateException("boom"));
        when(store.markFailed(unexpected.id(), OWNER, NOW, "EPUB_GENERATION_FAILED")).thenReturn(true);
        when(store.findOwned(unexpected.id(), unexpected.userId()))
            .thenReturn(Optional.of(failedUnexpected));

        assertThat(service.buildNext(OWNER, NOW)).contains(failedUnexpected);
        verify(store).markFailed(unexpected.id(), OWNER, NOW, "EPUB_GENERATION_FAILED");
    }

    @Test
    void buildNextRecordsStorageFailureWithoutMarkingReady() throws Exception {
        DeliveryBatch claimed = batch(DeliveryBatchStatus.BUILDING, null);
        EpubArtifact artifact = artifact();
        DeliveryBatch failed = batch(DeliveryBatchStatus.FAILED, "EPUB_STORAGE_FAILED");
        when(store.claimNextBuildable(eq(OWNER), eq(NOW), any())).thenReturn(Optional.of(claimed));
        when(store.listItems(claimed.id())).thenReturn(List.of(item(claimed)));
        when(generator.generate(any(EpubBook.class))).thenReturn(artifact);
        when(store.renewLease(claimed.id(), OWNER, NOW, NOW.plusSeconds(120))).thenReturn(true);
        when(artifacts.store(eq(claimed.id()), any(byte[].class)))
            .thenThrow(new IOException("disk full"));
        when(store.markFailed(claimed.id(), OWNER, NOW, "EPUB_STORAGE_FAILED")).thenReturn(true);
        when(store.findOwned(claimed.id(), claimed.userId())).thenReturn(Optional.of(failed));

        assertThat(service.buildNext(OWNER, NOW)).contains(failed);
        verify(store).markFailed(claimed.id(), OWNER, NOW, "EPUB_STORAGE_FAILED");
        verify(store, never()).markReady(
            any(), anyString(), any(), anyString(), any(), anyLong(), anyString(), anyString(),
            anyString());
    }

    @Test
    void buildNextDoesNotWriteWhenLeaseIsLostBeforeStorage() throws Exception {
        DeliveryBatch claimed = batch(DeliveryBatchStatus.BUILDING, null);
        when(store.claimNextBuildable(eq(OWNER), eq(NOW), any())).thenReturn(Optional.of(claimed));
        when(store.listItems(claimed.id())).thenReturn(List.of(item(claimed)));
        when(generator.generate(any(EpubBook.class))).thenReturn(artifact());
        when(store.renewLease(claimed.id(), OWNER, NOW, NOW.plusSeconds(120))).thenReturn(false);

        assertThat(service.buildNext(OWNER, NOW)).isEmpty();
        verify(artifacts, never()).store(any(), any());
        verify(store, never()).markReady(
            any(), anyString(), any(), anyString(), any(), anyLong(), anyString(), anyString(),
            anyString());
        verify(store, never()).markFailed(any(), anyString(), any(), anyString());
    }

    @Test
    void buildNextCleansArtifactWhenBatchWasCancelledBeforeCompletion() throws Exception {
        DeliveryBatch claimed = batch(DeliveryBatchStatus.BUILDING, null);
        EpubArtifact artifact = artifact();
        when(store.claimNextBuildable(eq(OWNER), eq(NOW), any())).thenReturn(Optional.of(claimed));
        when(store.listItems(claimed.id())).thenReturn(List.of(item(claimed)));
        when(generator.generate(any(EpubBook.class))).thenReturn(artifact);
        when(store.renewLease(claimed.id(), OWNER, NOW, NOW.plusSeconds(120))).thenReturn(true);
        when(artifacts.store(eq(claimed.id()), any(byte[].class))).thenReturn("batch/file.epub");
        when(store.markReady(
            eq(claimed.id()), eq(OWNER), eq(NOW), eq("book.epub"), any(byte[].class),
            eq(artifact.sizeBytes()), eq("epub3-java-1"), eq("v1"), eq("batch/file.epub")))
            .thenReturn(false);

        assertThat(service.buildNext(OWNER, NOW)).isEmpty();
        verify(artifacts).delete("batch/file.epub");
        verify(store, never()).markFailed(any(), anyString(), any(), anyString());
    }

    @Test
    void buildNextPassesSnapshotFieldsToGenerator() throws IOException {
        DeliveryBatch claimed = batch(DeliveryBatchStatus.BUILDING, null);
        DeliveryBatchItem item = item(claimed);
        EpubArtifact artifact = artifact();
        DeliveryBatch ready = readyBatch(claimed, artifact.sizeBytes());
        when(store.claimNextBuildable(eq(OWNER), eq(NOW), any())).thenReturn(Optional.of(claimed));
        when(store.listItems(claimed.id())).thenReturn(List.of(item));
        when(generator.generate(any(EpubBook.class))).thenReturn(artifact);
        when(store.renewLease(claimed.id(), OWNER, NOW, NOW.plusSeconds(120))).thenReturn(true);
        when(artifacts.store(eq(claimed.id()), any(byte[].class))).thenReturn("batch/file.epub");
        when(store.markReady(
            eq(claimed.id()), eq(OWNER), eq(NOW), eq(artifact.fileName()), any(byte[].class),
            eq(artifact.sizeBytes()), eq(artifact.generatorVersion()), eq(artifact.templateVersion()),
            eq("batch/file.epub"))).thenReturn(true);
        when(store.findOwned(claimed.id(), claimed.userId())).thenReturn(Optional.of(ready));

        assertThat(service.buildNext(OWNER, NOW)).contains(ready);

        ArgumentCaptor<EpubBook> captor = ArgumentCaptor.forClass(EpubBook.class);
        verify(generator).generate(captor.capture());
        EpubBook book = captor.getValue();
        assertThat(book.batchId()).isEqualTo(claimed.id());
        assertThat(book.createdAt()).isEqualTo(claimed.createdAt());
        assertThat(book.windowStart()).isEqualTo(claimed.windowStart());
        assertThat(book.windowEnd()).isEqualTo(claimed.windowEnd());
        assertThat(book.timezone()).isEqualTo("Asia/Shanghai");
        assertThat(book.articles()).hasSize(1);
        assertThat(book.articles().get(0).title()).isEqualTo("标题");
        assertThat(book.articles().get(0).author()).isEqualTo("作者");
        assertThat(book.articles().get(0).sourceTitle()).isEqualTo("来源");
        assertThat(book.articles().get(0).url()).isEqualTo("https://example.test/a");
        assertThat(book.articles().get(0).publishedAt())
            .isEqualTo(Instant.parse("2026-06-15T10:00:00Z"));
        assertThat(book.articles().get(0).content()).isEqualTo("<p>正文</p>");
    }

    private static EpubArtifact artifact() {
        byte[] bytes = "zip-bytes".getBytes(StandardCharsets.UTF_8);
        return new EpubArtifact(
            bytes, "book.epub", sha256(bytes), bytes.length, "epub3-java-1", "v1");
    }

    private static DeliveryBatch batch(DeliveryBatchStatus status, String lastErrorCode) {
        return new DeliveryBatch(
            UUID.randomUUID(),
            UUID.randomUUID(),
            DeliveryBatchTriggerType.MANUAL,
            UUID.randomUUID(),
            Instant.parse("2026-06-14T16:00:00Z"),
            Instant.parse("2026-06-15T16:00:00Z"),
            "Asia/Shanghai",
            1,
            status,
            Instant.parse("2026-06-15T16:00:05Z"),
            status == DeliveryBatchStatus.BUILDING ? NOW : null,
            null,
            null,
            status == DeliveryBatchStatus.READY ? "book.epub" : null,
            status == DeliveryBatchStatus.READY ? new byte[32] : null,
            status == DeliveryBatchStatus.READY ? 100L : null,
            status == DeliveryBatchStatus.READY ? "epub3-java-1" : null,
            status == DeliveryBatchStatus.READY ? "v1" : null,
            status == DeliveryBatchStatus.READY ? "batch/file.epub" : null,
            lastErrorCode,
            status == DeliveryBatchStatus.BUILDING ? OWNER : null,
            status == DeliveryBatchStatus.BUILDING ? NOW.plusSeconds(120) : null,
            null);
    }

    private static DeliveryBatch readyBatch(DeliveryBatch claimed, long sizeBytes) {
        return new DeliveryBatch(
            claimed.id(),
            claimed.userId(),
            claimed.triggerType(),
            claimed.triggerRequestId(),
            claimed.windowStart(),
            claimed.windowEnd(),
            claimed.timezone(),
            claimed.planVersion(),
            DeliveryBatchStatus.READY,
            claimed.createdAt(),
            claimed.buildStartedAt(),
            NOW,
            null,
            "book.epub",
            sha256("zip-bytes".getBytes(StandardCharsets.UTF_8)),
            sizeBytes,
            "epub3-java-1",
            "v1",
            "batch/file.epub",
            null,
            null,
            null,
            null);
    }

    private static DeliveryBatchItem item(DeliveryBatch batch) {
        return new DeliveryBatchItem(
            batch.id(),
            UUID.randomUUID(),
            0,
            "标题",
            "作者",
            "来源",
            "https://example.test/a",
            Instant.parse("2026-06-15T10:00:00Z"),
            "<p>正文</p>",
            DeliveryItemContentSource.FULL_TEXT);
    }

    private static byte[] sha256(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
