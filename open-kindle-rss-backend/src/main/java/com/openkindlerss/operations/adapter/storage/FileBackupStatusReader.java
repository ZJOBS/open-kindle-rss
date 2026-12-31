package com.openkindlerss.operations.adapter.storage;

import com.openkindlerss.config.OperationsBackupProperties;
import com.openkindlerss.operations.application.BackupStatusReader;
import com.openkindlerss.operations.application.BackupStatusSummary;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 基于受控备份状态文件的最近备份时间读取适配器。
 *
 * <p>状态文件应由外部备份流程在成功备份后以原子方式写入单行 UTC ISO-8601 时间戳
 * （例如 {@code 2026-12-31T00:00:00Z}），应用仅只读解析。为保证安全与确定性，仅接受受控路径中的
 * 普通非符号链接文件、UTF-8 内容不超过 64 字节且可解析为非未来时刻的单行时间戳；缺失、非法、
 * 不可读或晚于当前时刻均返回不可用且过期，不创建文件、不修改文件、不记录或返回路径。
 *
 * @author zhangjie
 */
@Component
public class FileBackupStatusReader implements BackupStatusReader {

    private static final Logger log = LoggerFactory.getLogger(FileBackupStatusReader.class);
    private static final int MAX_STATUS_BYTES = 64;

    private final OperationsBackupProperties properties;
    private final Clock clock;

    public FileBackupStatusReader(OperationsBackupProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public BackupStatusSummary readStatus() {
        long maxAgeSeconds = properties.getMaxAge().getSeconds();
        Path path = parsePath(properties.getStatusFile());
        if (path == null) {
            return unavailable(maxAgeSeconds);
        }
        Instant now = clock.instant();
        try {
            if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                return unavailable(maxAgeSeconds);
            }
            String text;
            try (InputStream input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
                byte[] bytes = input.readNBytes(MAX_STATUS_BYTES + 1);
                if (bytes.length == 0 || bytes.length > MAX_STATUS_BYTES) {
                    return unavailable(maxAgeSeconds);
                }
                text = new String(bytes, StandardCharsets.UTF_8).strip();
            }
            if (text.isEmpty() || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) {
                return unavailable(maxAgeSeconds);
            }
            Instant lastBackupAt = Instant.parse(text);
            if (lastBackupAt.isAfter(now)) {
                return unavailable(maxAgeSeconds);
            }
            long ageSeconds = Duration.between(lastBackupAt, now).getSeconds();
            boolean overdue = ageSeconds > maxAgeSeconds;
            return new BackupStatusSummary(
                true,
                lastBackupAt,
                ageSeconds,
                maxAgeSeconds,
                overdue);
        } catch (IOException | RuntimeException exception) {
            log.warn(
                "Backup status read failed errorType={}",
                exception.getClass().getName());
            return unavailable(maxAgeSeconds);
        }
    }

    private static Path parsePath(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Path.of(value).toAbsolutePath().normalize();
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private static BackupStatusSummary unavailable(long maxAgeSeconds) {
        return new BackupStatusSummary(false, null, null, maxAgeSeconds, true);
    }
}
