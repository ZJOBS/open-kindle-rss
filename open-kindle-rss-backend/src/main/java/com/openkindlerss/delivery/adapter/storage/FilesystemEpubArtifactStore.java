package com.openkindlerss.delivery.adapter.storage;

import com.openkindlerss.config.DeliveryProperties;
import com.openkindlerss.delivery.application.EpubArtifactStore;

import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;

/**
 * 基于受控目录的文件系统 EPUB artifact 存储适配器。
 *
 * <p>写入路径为 {@code <batchId>/<随机尝试>.epub}，先写同目录临时文件再原子移动；每次构建尝试使用
 * 独立文件名，租约丢失或完成失败时只清理本次写入的文件，不会误删新持有者的产物。
 * 读取/删除前校验相对路径不得为绝对路径、包含反斜杠或越出配置根目录。
 *
 * @author zhangjie
 */
@Component
public class FilesystemEpubArtifactStore implements EpubArtifactStore {

    private final Path root;

    public FilesystemEpubArtifactStore(DeliveryProperties properties) {
        this.root = Paths.get(properties.getArtifactDirectory()).toAbsolutePath().normalize();
    }

    @Override
    public String store(UUID batchId, byte[] bytes) throws IOException {
        if (batchId == null) {
            throw new IllegalArgumentException("batchId must not be null");
        }
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("artifact bytes must not be empty");
        }
        Path directory = root.resolve(batchId.toString()).normalize();
        if (!directory.startsWith(root) || directory.equals(root)) {
            throw new IOException("Invalid artifact target directory");
        }
        Files.createDirectories(directory);
        Path target = directory.resolve(
            UUID.randomUUID().toString().replace("-", "") + ".epub").normalize();
        if (!target.startsWith(root)) {
            throw new IOException("Invalid artifact target path");
        }
        Path temporary = Files.createTempFile(directory, ".tmp-", ".epub");
        try {
            Files.write(
                temporary,
                bytes,
                StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, target);
            }
        } catch (IOException exception) {
            Files.deleteIfExists(temporary);
            throw exception;
        }
        return root.relativize(target).toString().replace(File.separatorChar, '/');
    }

    @Override
    public Optional<byte[]> read(String relativeLocation, long maxBytes) {
        if (maxBytes <= 0) {
            return Optional.empty();
        }
        Path path = resolveInsideRoot(relativeLocation);
        if (path == null) {
            return Optional.empty();
        }
        try {
            if (Files.isSymbolicLink(path)
                || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                return Optional.empty();
            }
            long size = Files.size(path);
            if (size <= 0 || size > maxBytes) {
                return Optional.empty();
            }
            byte[] bytes = Files.readAllBytes(path);
            if (bytes.length == 0 || bytes.length > maxBytes) {
                return Optional.empty();
            }
            return Optional.of(bytes);
        } catch (IOException | SecurityException exception) {
            return Optional.empty();
        }
    }

    @Override
    public boolean delete(String relativeLocation) {
        Path path = resolveInsideRoot(relativeLocation);
        if (path == null) {
            return false;
        }
        try {
            if (Files.isSymbolicLink(path)) {
                return false;
            }
            return Files.deleteIfExists(path);
        } catch (IOException | SecurityException exception) {
            return false;
        }
    }

    @Override
    public boolean deleteIfPresent(String relativeLocation) {
        Path path = resolveInsideRoot(relativeLocation);
        if (path == null) {
            return false;
        }
        try {
            if (Files.isSymbolicLink(path)) {
                return false;
            }
            if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
                return true;
            }
            if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                return false;
            }
            return Files.deleteIfExists(path);
        } catch (IOException | SecurityException exception) {
            return false;
        }
    }

    @Override
    public boolean isDeletable(String relativeLocation) {
        Path path = resolveInsideRoot(relativeLocation);
        if (path == null) {
            return false;
        }
        try {
            if (Files.isSymbolicLink(path)) {
                return false;
            }
            if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
                return true;
            }
            return Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS);
        } catch (SecurityException exception) {
            return false;
        }
    }

    private Path resolveInsideRoot(String relativeLocation) {
        if (relativeLocation == null || relativeLocation.isBlank()
            || relativeLocation.indexOf('\0') >= 0 || relativeLocation.contains("\\")) {
            return null;
        }
        try {
            Path relative = Paths.get(relativeLocation);
            if (relative.isAbsolute()) {
                return null;
            }
            Path resolved = root.resolve(relative).normalize();
            if (!resolved.startsWith(root) || resolved.equals(root)) {
                return null;
            }
            return resolved;
        } catch (InvalidPathException exception) {
            return null;
        }
    }
}
