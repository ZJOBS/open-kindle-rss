package com.openkindlerss.operations.adapter.storage;

import static org.assertj.core.api.Assertions.assertThat;

import com.openkindlerss.config.OperationsBackupProperties;
import com.openkindlerss.operations.application.BackupStatusSummary;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 文件备份状态读取适配器单元测试。
 */
class FileBackupStatusReaderTest {

    private static final Instant NOW = Instant.parse("2026-12-31T12:00:00Z");

    @TempDir
    Path tempDir;

    @Test
    void readsRecentBackupAndMarksAgeWithoutExposingPath() throws Exception {
        Path statusFile = tempDir.resolve("last-backup-at");
        Files.writeString(statusFile, "2026-12-31T10:30:00Z\n", StandardCharsets.UTF_8);

        BackupStatusSummary summary = reader(statusFile, Duration.ofDays(7)).readStatus();

        assertThat(summary.available()).isTrue();
        assertThat(summary.lastBackupAt()).isEqualTo(Instant.parse("2026-12-31T10:30:00Z"));
        assertThat(summary.ageSeconds()).isEqualTo(5400L);
        assertThat(summary.maxAgeSeconds()).isEqualTo(604800L);
        assertThat(summary.overdue()).isFalse();
        assertThat(summary.toString())
            .doesNotContain(tempDir.toString())
            .doesNotContain("last-backup-at");
    }

    @Test
    void exactlyMaxAgeIsNotOverdueAndBeyondMaxAgeIsOverdue() throws Exception {
        Path statusFile = tempDir.resolve("exact");
        Files.writeString(statusFile, "2026-12-24T12:00:00Z", StandardCharsets.UTF_8);
        BackupStatusSummary exact = reader(statusFile, Duration.ofDays(7)).readStatus();
        assertThat(exact.available()).isTrue();
        assertThat(exact.ageSeconds()).isEqualTo(604800L);
        assertThat(exact.overdue()).isFalse();

        Files.writeString(statusFile, "2026-12-24T11:59:59Z", StandardCharsets.UTF_8);
        BackupStatusSummary beyond = reader(statusFile, Duration.ofDays(7)).readStatus();
        assertThat(beyond.available()).isTrue();
        assertThat(beyond.ageSeconds()).isEqualTo(604801L);
        assertThat(beyond.overdue()).isTrue();
    }

    @Test
    void missingInvalidFutureOversizedAndNonRegularFilesAreUnavailableAndOverdue()
        throws Exception {
        BackupStatusSummary missing = reader(tempDir.resolve("missing"), Duration.ofDays(7))
            .readStatus();
        assertUnavailable(missing);

        assertUnavailableFromText("not-a-timestamp", Duration.ofDays(7));
        assertUnavailableFromText("", Duration.ofDays(7));
        assertUnavailableFromText("2026-12-31T10:30:00Z\n2026-12-30T10:30:00Z", Duration.ofDays(7));
        assertUnavailableFromText("2027-01-01T00:00:00Z", Duration.ofDays(7));
        assertUnavailableFromText("x".repeat(65), Duration.ofDays(7));

        Path directory = tempDir.resolve("directory-status");
        Files.createDirectory(directory);
        assertUnavailable(reader(directory, Duration.ofDays(7)).readStatus());

        Path target = tempDir.resolve("real-status");
        Files.writeString(target, "2026-12-31T10:30:00Z", StandardCharsets.UTF_8);
        Path link = tempDir.resolve("symlink-status");
        Files.createSymbolicLink(link, target);
        assertUnavailable(reader(link, Duration.ofDays(7)).readStatus());
    }

    @Test
    void doesNotCreateStatusFileWhenMissing() {
        Path statusFile = tempDir.resolve("nested").resolve("last-backup-at");
        BackupStatusSummary summary = reader(statusFile, Duration.ofDays(7)).readStatus();

        assertUnavailable(summary);
        assertThat(Files.exists(statusFile)).isFalse();
        assertThat(Files.exists(statusFile.getParent())).isFalse();
    }

    private void assertUnavailableFromText(String text, Duration maxAge) throws Exception {
        Path statusFile = tempDir.resolve("invalid-" + Math.abs(text.hashCode()));
        Files.writeString(statusFile, text, StandardCharsets.UTF_8);
        assertUnavailable(reader(statusFile, maxAge).readStatus());
    }

    private static void assertUnavailable(BackupStatusSummary summary) {
        assertThat(summary.available()).isFalse();
        assertThat(summary.lastBackupAt()).isNull();
        assertThat(summary.ageSeconds()).isNull();
        assertThat(summary.maxAgeSeconds()).isEqualTo(604800L);
        assertThat(summary.overdue()).isTrue();
    }

    private static FileBackupStatusReader reader(Path statusFile, Duration maxAge) {
        OperationsBackupProperties properties = new OperationsBackupProperties();
        properties.setStatusFile(statusFile.toString());
        properties.setMaxAge(maxAge);
        return new FileBackupStatusReader(properties, Clock.fixed(NOW, ZoneOffset.UTC));
    }
}
