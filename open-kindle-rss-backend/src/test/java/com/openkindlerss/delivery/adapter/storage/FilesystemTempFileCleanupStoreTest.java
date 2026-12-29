package com.openkindlerss.delivery.adapter.storage;

import static org.assertj.core.api.Assertions.assertThat;

import com.openkindlerss.config.DeliveryProperties;
import com.openkindlerss.config.DeliverySafetyProperties;
import com.openkindlerss.delivery.application.TempFileCleanupCandidate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 受控目录遗留写入临时文件清理适配器单元测试（阶段 7.7）。
 */
class FilesystemTempFileCleanupStoreTest {

    @TempDir
    Path tempDir;

    @Test
    void findsOnlyMatchingStaleTemporaryFilesAndNeverExposesPaths() throws IOException {
        Path artifactRoot = Files.createDirectory(tempDir.resolve("epubs"));
        Path runtime = Files.createDirectory(tempDir.resolve("runtime"));
        Path marker = runtime.resolve("instance-token");
        Files.writeString(marker, "token\n");
        FilesystemTempFileCleanupStore store = newStore(artifactRoot, marker);
        Instant now = Instant.parse("2026-12-29T12:00:00Z");
        Instant cutoff = now.minusSeconds(86400);

        UUID batchId = UUID.randomUUID();
        Path batchDir = Files.createDirectory(artifactRoot.resolve(batchId.toString()));
        Path staleArtifact = writeTemp(batchDir, ".tmp-stale-artifact.epub", cutoff.minusSeconds(60));
        Path freshArtifact = writeTemp(batchDir, ".tmp-fresh-artifact.epub", cutoff.plusSeconds(60));
        Path nonMatchingArtifact = writeTemp(batchDir, "keep.epub", cutoff.minusSeconds(60));
        Path artifactDirectoryNamedTemp = Files.createDirectory(batchDir.resolve(".tmp-dir.epub"));
        Path staleMarker = writeTemp(runtime, "instance-token-stale.tmp", cutoff.minusSeconds(30));
        Path freshMarker = writeTemp(runtime, "instance-token-fresh.tmp", cutoff.plusSeconds(30));
        Path nonMatchingMarker = writeTemp(runtime, "other.tmp", cutoff.minusSeconds(30));
        Path outside = writeTemp(tempDir, ".tmp-outside.epub", cutoff.minusSeconds(60));
        Files.createSymbolicLink(batchDir.resolve(".tmp-link.epub"), outside);
        UUID symlinkBatchId = UUID.randomUUID();
        Path outsideDir = Files.createDirectory(tempDir.resolve("outside-batch"));
        writeTemp(outsideDir, ".tmp-outside-dir.epub", cutoff.minusSeconds(60));
        Files.createSymbolicLink(artifactRoot.resolve(symlinkBatchId.toString()), outsideDir);

        assertThat(store.countStaleTemporaryFiles(cutoff)).isEqualTo(2);
        List<TempFileCleanupCandidate> candidates = store.findStaleTemporaryFiles(cutoff, 10);
        assertThat(candidates).hasSize(2);
        assertThat(candidates)
            .extracting(TempFileCleanupCandidate::scope)
            .containsExactlyInAnyOrder(
                TempFileCleanupCandidate.Scope.ARTIFACT,
                TempFileCleanupCandidate.Scope.INSTANCE_MARKER);
        // 只读查询不得删除任何文件。
        assertThat(List.of(
            staleArtifact, freshArtifact, nonMatchingArtifact, artifactDirectoryNamedTemp,
            staleMarker, freshMarker, nonMatchingMarker, outside))
            .allMatch(Files::exists);
        assertThat(Files.exists(outsideDir.resolve(".tmp-outside-dir.epub"))).isTrue();

        for (TempFileCleanupCandidate candidate : candidates) {
            assertThat(candidate.toString())
                .doesNotContain(batchId.toString())
                .doesNotContain("stale-artifact")
                .doesNotContain("instance-token-stale")
                .doesNotContain(tempDir.toString());
        }

        // limit 按修改时间升序截断并保持确定性排序。
        assertThat(store.findStaleTemporaryFiles(cutoff, 1))
            .containsExactly(candidates.stream()
                .filter(candidate -> candidate.scope() == TempFileCleanupCandidate.Scope.ARTIFACT)
                .findFirst()
                .orElseThrow());
    }

    @Test
    void deletesOnlyRevalidatedStaleRegularFilesAndIsIdempotentForMissingFiles() throws IOException {
        Path artifactRoot = Files.createDirectory(tempDir.resolve("epubs"));
        Path runtime = Files.createDirectory(tempDir.resolve("runtime"));
        Path marker = runtime.resolve("instance-token");
        Files.writeString(marker, "token\n");
        FilesystemTempFileCleanupStore store = newStore(artifactRoot, marker);
        Instant now = Instant.parse("2026-12-29T12:00:00Z");
        Instant cutoff = now.minusSeconds(86400);

        UUID batchId = UUID.randomUUID();
        Path batchDir = Files.createDirectory(artifactRoot.resolve(batchId.toString()));
        Path staleArtifact = writeTemp(batchDir, ".tmp-stale-artifact.epub", cutoff.minusSeconds(60));
        Path freshArtifact = writeTemp(batchDir, ".tmp-fresh-artifact.epub", cutoff.plusSeconds(60));
        Path staleMarker = writeTemp(runtime, "instance-token-stale.tmp", cutoff.minusSeconds(60));
        Path outside = writeTemp(tempDir, ".tmp-outside.epub", cutoff.minusSeconds(60));
        Files.createSymbolicLink(batchDir.resolve(".tmp-link.epub"), outside);
        Path directory = Files.createDirectory(batchDir.resolve(".tmp-dir.epub"));

        List<TempFileCleanupCandidate> candidates = store.findStaleTemporaryFiles(cutoff, 10);
        assertThat(candidates).hasSize(2);
        TempFileCleanupCandidate artifactCandidate = candidates.stream()
            .filter(candidate -> candidate.scope() == TempFileCleanupCandidate.Scope.ARTIFACT)
            .findFirst()
            .orElseThrow();
        TempFileCleanupCandidate markerCandidate = candidates.stream()
            .filter(candidate -> candidate.scope() == TempFileCleanupCandidate.Scope.INSTANCE_MARKER)
            .findFirst()
            .orElseThrow();

        // 候选 ID 与内部相对位置不匹配或试图越界时拒绝删除。
        TempFileCleanupCandidate tamperedId = new TempFileCleanupCandidate(
            UUID.randomUUID(), artifactCandidate.scope(), artifactCandidate.relativeLocation());
        assertThat(store.deleteStaleTemporaryFile(tamperedId, cutoff)).isFalse();
        assertThat(Files.exists(staleArtifact)).isTrue();
        TempFileCleanupCandidate traversal = new TempFileCleanupCandidate(
            artifactCandidate.candidateId(), artifactCandidate.scope(), "../outside.epub");
        assertThat(store.deleteStaleTemporaryFile(traversal, cutoff)).isFalse();
        assertThat(Files.exists(outside)).isTrue();

        // 文件在扫描后变新或变为符号链接时重新校验并拒绝删除。
        Files.setLastModifiedTime(staleArtifact, FileTime.from(cutoff.plusSeconds(10)));
        assertThat(store.deleteStaleTemporaryFile(artifactCandidate, cutoff)).isFalse();
        assertThat(Files.exists(staleArtifact)).isTrue();
        Files.setLastModifiedTime(staleArtifact, FileTime.from(cutoff.minusSeconds(60)));

        assertThat(store.deleteStaleTemporaryFile(artifactCandidate, cutoff)).isTrue();
        assertThat(Files.exists(staleArtifact)).isFalse();
        // 已不存在视为幂等成功。
        assertThat(store.deleteStaleTemporaryFile(artifactCandidate, cutoff)).isTrue();

        assertThat(store.deleteStaleTemporaryFile(markerCandidate, cutoff)).isTrue();
        assertThat(Files.exists(staleMarker)).isFalse();

        // 符号链接、目录、非匹配文件与新鲜文件受保护。
        assertThat(Files.exists(freshArtifact)).isTrue();
        assertThat(Files.exists(outside)).isTrue();
        assertThat(Files.isDirectory(directory)).isTrue();
        assertThat(Files.exists(marker)).isTrue();
        assertThat(store.countStaleTemporaryFiles(cutoff)).isZero();
    }

    private static Path writeTemp(Path directory, String name, Instant modifiedAt)
        throws IOException {
        Path file = directory.resolve(name);
        Files.writeString(file, "temporary");
        Files.setLastModifiedTime(file, FileTime.from(modifiedAt));
        return file;
    }

    private static FilesystemTempFileCleanupStore newStore(Path artifactRoot, Path marker) {
        DeliveryProperties deliveryProperties = new DeliveryProperties();
        deliveryProperties.setArtifactDirectory(artifactRoot.toString());
        DeliverySafetyProperties safetyProperties = new DeliverySafetyProperties();
        safetyProperties.setInstanceMarkerFile(marker.toString());
        return new FilesystemTempFileCleanupStore(deliveryProperties, safetyProperties);
    }
}
