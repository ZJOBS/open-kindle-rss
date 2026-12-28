package com.openkindlerss.operations.adapter.storage;

import com.openkindlerss.config.DeliveryProperties;
import com.openkindlerss.operations.application.StorageStatusReader;
import com.openkindlerss.operations.application.StorageStatusSummary;
import com.openkindlerss.operations.application.StorageVolumeStatus;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 基于 {@link FileStore} 的存储卷容量读取适配器。
 *
 * <p>只返回可用/总字节数与可读标志，不返回路径。目标目录尚不存在时沿父目录向上寻找最近
 * 存在路径以读取其所在卷，不创建目录、不修改任何文件；路径或权限异常被隔离并返回不可用。
 *
 * @author zhangjie
 */
@Component
public class FileStoreStorageStatusReader implements StorageStatusReader {

    private static final Logger log = LoggerFactory.getLogger(FileStoreStorageStatusReader.class);

    private final DeliveryProperties deliveryProperties;

    public FileStoreStorageStatusReader(DeliveryProperties deliveryProperties) {
        this.deliveryProperties = deliveryProperties;
    }

    @Override
    public StorageStatusSummary readStatus() {
        StorageVolumeStatus artifactVolume = inspect(
            parsePath(deliveryProperties.getArtifactDirectory()));
        StorageVolumeStatus temporaryVolume = inspect(
            parsePath(System.getProperty("java.io.tmpdir")));
        return new StorageStatusSummary(artifactVolume, temporaryVolume);
    }

    private StorageVolumeStatus inspect(Path path) {
        if (path == null) {
            return unavailable();
        }
        try {
            Path existing = path.toAbsolutePath().normalize();
            while (existing != null && !Files.exists(existing, LinkOption.NOFOLLOW_LINKS)) {
                existing = existing.getParent();
            }
            if (existing == null) {
                return unavailable();
            }
            FileStore fileStore = Files.getFileStore(existing);
            long total = fileStore.getTotalSpace();
            long usable = fileStore.getUsableSpace();
            if (total <= 0) {
                return unavailable();
            }
            return new StorageVolumeStatus(
                true,
                Math.max(0L, usable),
                Math.max(usable, total));
        } catch (IOException | RuntimeException exception) {
            log.warn(
                "Storage volume status read failed errorType={}",
                exception.getClass().getName());
            return unavailable();
        }
    }

    private static StorageVolumeStatus unavailable() {
        return new StorageVolumeStatus(false, 0L, 0L);
    }

    /**
     * 解析受控目录路径，隔离空白或非法路径配置而不泄露路径值。
     */
    private static Path parsePath(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Path.of(value);
        } catch (RuntimeException exception) {
            return null;
        }
    }
}
