package com.openkindlerss.delivery.adapter.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openkindlerss.config.DeliveryProperties;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 受控 EPUB artifact 文件系统存储适配器单元测试。
 */
class FilesystemEpubArtifactStoreTest {

    @TempDir
    Path tempDir;

    @Test
    void storesAtomicallyReadsAndDeletesWithinConfiguredRoot() throws IOException {
        Path root = tempDir.resolve("epubs");
        FilesystemEpubArtifactStore store = new FilesystemEpubArtifactStore(properties(root));
        UUID batchId = UUID.randomUUID();
        byte[] bytes = "epub-bytes".getBytes(StandardCharsets.UTF_8);

        String firstLocation = store.store(batchId, bytes);
        String secondLocation = store.store(batchId, bytes);

        assertThat(firstLocation).startsWith(batchId + "/").endsWith(".epub");
        assertThat(secondLocation).isNotEqualTo(firstLocation);
        assertThat(store.read(firstLocation, 1024)).contains(bytes);
        assertThat(store.read(secondLocation, 1024)).contains(bytes);
        try (Stream<Path> files = Files.list(root.resolve(batchId.toString()))) {
            assertThat(files.map(path -> path.getFileName().toString()))
                .noneMatch(name -> name.startsWith(".tmp-"));
        }

        assertThat(store.delete(firstLocation)).isTrue();
        assertThat(store.read(firstLocation, 1024)).isEmpty();
        assertThat(store.read(secondLocation, 1024)).contains(bytes);
        assertThat(store.delete(firstLocation)).isFalse();
        assertThat(store.read(secondLocation, 1024)).contains(bytes);
    }

    @Test
    void rejectsUnsafePathsMissingFilesAndOversizedReads() throws IOException {
        Path root = tempDir.resolve("epubs");
        FilesystemEpubArtifactStore store = new FilesystemEpubArtifactStore(properties(root));
        UUID batchId = UUID.randomUUID();
        byte[] bytes = "0123456789".getBytes(StandardCharsets.UTF_8);
        String location = store.store(batchId, bytes);

        assertThat(store.read(location, bytes.length)).contains(bytes);
        assertThat(store.read(location, bytes.length - 1)).isEmpty();
        assertThat(store.read(location, 0)).isEmpty();
        assertThat(store.read(null, 1024)).isEmpty();
        assertThat(store.read(" ", 1024)).isEmpty();
        assertThat(store.read(location + "/../other.epub", 1024)).isEmpty();
        assertThat(store.read("../outside.epub", 1024)).isEmpty();
        assertThat(store.read("/etc/passwd", 1024)).isEmpty();
        assertThat(store.read("batch\\file.epub", 1024)).isEmpty();
        assertThat(store.read(batchId + "/missing.epub", 1024)).isEmpty();
        assertThat(store.delete("../outside.epub")).isFalse();
        assertThat(store.delete(location + "/../other.epub")).isFalse();
        assertThat(store.delete(null)).isFalse();

        Path outside = tempDir.resolve("outside.epub");
        Files.write(outside, bytes);
        Files.createDirectories(root);
        Path symlink = root.resolve("link.epub");
        Files.createSymbolicLink(symlink, outside);
        assertThat(store.read("link.epub", 1024)).isEmpty();
        assertThat(store.delete("link.epub")).isFalse();
        assertThat(Files.exists(outside)).isTrue();

        assertThatThrownBy(() -> store.store(null, bytes))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.store(batchId, new byte[0]))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.store(batchId, null))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(store.read("link.epub", 1024)).isEqualTo(Optional.empty());
    }

    @Test
    void deleteIfPresentIsIdempotentForRegularFilesAndRejectsUnsafeTargets() throws IOException {
        Path root = tempDir.resolve("epubs");
        FilesystemEpubArtifactStore store = new FilesystemEpubArtifactStore(properties(root));
        UUID batchId = UUID.randomUUID();
        String location = store.store(batchId, "epub-bytes".getBytes(StandardCharsets.UTF_8));

        assertThat(store.deleteIfPresent(location)).isTrue();
        assertThat(Files.exists(root.resolve(location))).isFalse();
        assertThat(store.deleteIfPresent(location)).isTrue();
        assertThat(store.deleteIfPresent(null)).isFalse();
        assertThat(store.deleteIfPresent(" ")).isFalse();
        assertThat(store.deleteIfPresent("../outside.epub")).isFalse();
        assertThat(store.deleteIfPresent(location + "/../../../outside.epub")).isFalse();
        assertThat(store.deleteIfPresent(location + "/../other.epub")).isTrue();
        assertThat(store.deleteIfPresent("batch\\file.epub")).isFalse();

        Path outside = tempDir.resolve("outside.epub");
        Files.write(outside, new byte[] {1, 2, 3});
        Files.createDirectories(root);
        Path symlink = root.resolve("link.epub");
        Files.createSymbolicLink(symlink, outside);
        assertThat(store.deleteIfPresent("link.epub")).isFalse();
        assertThat(Files.exists(outside)).isTrue();

        Path directory = root.resolve("not-a-file.epub");
        Files.createDirectories(directory);
        assertThat(store.deleteIfPresent("not-a-file.epub")).isFalse();
        assertThat(Files.exists(directory)).isTrue();
    }

    @Test
    void isDeletablePreflightsRegularAndMissingFilesWithoutDeletingOrAcceptingUnsafeTargets()
        throws IOException {
        Path root = tempDir.resolve("epubs");
        FilesystemEpubArtifactStore store = new FilesystemEpubArtifactStore(properties(root));
        UUID batchId = UUID.randomUUID();
        String location = store.store(batchId, "epub-bytes".getBytes(StandardCharsets.UTF_8));

        assertThat(store.isDeletable(location)).isTrue();
        assertThat(Files.exists(root.resolve(location))).isTrue();
        assertThat(store.isDeletable(batchId + "/missing.epub")).isTrue();
        assertThat(store.isDeletable(null)).isFalse();
        assertThat(store.isDeletable(" ")).isFalse();
        assertThat(store.isDeletable("../outside.epub")).isFalse();
        assertThat(store.isDeletable(location + "/../../../outside.epub")).isFalse();
        assertThat(store.isDeletable("batch\\file.epub")).isFalse();

        Path outside = tempDir.resolve("outside.epub");
        Files.write(outside, new byte[] {1, 2, 3});
        Path symlink = root.resolve("link.epub");
        Files.createSymbolicLink(symlink, outside);
        assertThat(store.isDeletable("link.epub")).isFalse();
        assertThat(Files.exists(outside)).isTrue();

        Path directory = root.resolve("not-a-file.epub");
        Files.createDirectories(directory);
        assertThat(store.isDeletable("not-a-file.epub")).isFalse();
        assertThat(Files.isDirectory(directory)).isTrue();
    }

    private static DeliveryProperties properties(Path root) {
        DeliveryProperties properties = new DeliveryProperties();
        properties.setArtifactDirectory(root.toString());
        return properties;
    }
}
