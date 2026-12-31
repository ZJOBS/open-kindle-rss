package com.openkindlerss.config;

import jakarta.annotation.PostConstruct;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 最近备份时间可见性配置，对应 {@code operations.backup.*}。
 *
 * <p>应用不执行备份，仅只读解析外部备份流程在成功备份后写入的 UTC 时间戳状态文件，用于在
 * 运维状态摘要中展示最近备份时间与是否过期。状态文件路径与最大备份间隔默认值为本项目候选
 * 配置，不代表原版语义。
 *
 * @author zhangjie
 */
@ConfigurationProperties(prefix = "operations.backup")
public class OperationsBackupProperties {

    /** 备份状态文件路径；相对路径基于进程工作目录，应用绝不创建或修改该文件。 */
    private String statusFile = "data/runtime/last-backup-at";

    /** 最近备份允许的最大间隔，超过即视为过期；默认 7 天，范围 1h–365d。 */
    private Duration maxAge = Duration.ofDays(7);

    @PostConstruct
    void validate() {
        if (statusFile == null
            || statusFile.isBlank()
            || statusFile.length() > 1024
            || statusFile.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(
                "operations.backup.status-file must be a non-blank path up to 1024 chars");
        }
        if (maxAge == null
            || maxAge.compareTo(Duration.ofHours(1)) < 0
            || maxAge.compareTo(Duration.ofDays(365)) > 0) {
            throw new IllegalArgumentException(
                "operations.backup.max-age must be between 1h and 365d");
        }
    }

    public String getStatusFile() {
        return statusFile;
    }

    public void setStatusFile(String statusFile) {
        this.statusFile = statusFile;
    }

    public Duration getMaxAge() {
        return maxAge;
    }

    public void setMaxAge(Duration maxAge) {
        this.maxAge = maxAge;
    }
}
