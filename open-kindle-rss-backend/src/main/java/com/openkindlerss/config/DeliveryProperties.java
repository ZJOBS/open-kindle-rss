package com.openkindlerss.config;

import jakarta.annotation.PostConstruct;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 投递计划、批次快照与 EPUB 生成上限配置，对应 {@code application.yaml} 中的 {@code delivery.*}。
 *
 * <p>默认值为本项目候选配置；所有范围在启动时校验。原版每批最大篇数与容量限制（V-08）
 * 仍待实机验证后调整。
 *
 * @author zhangjie
 */
@ConfigurationProperties(prefix = "delivery")
public class DeliveryProperties {

    /** 单个投递窗口最多生成的条目数。 */
    private int maxItems = 20;

    /** 单次预览/快照最多扫描的窗口候选条目数，防止极端积压下无界读取。 */
    private int maxCandidates = 500;

    /** 单个 EPUB 产物的最大字节数估算/校验上限。 */
    private long maxEpubBytes = 26_214_400L;

    /** 批次列表默认分页大小。 */
    private int batchPageSizeDefault = 20;

    /** 批次列表允许的最大分页大小。 */
    private int batchPageSizeMax = 100;

    /** 批次快照构建租约有效期；过期 BUILDING 批次可被后续任务回收。 */
    private Duration buildLeaseDuration = Duration.ofMinutes(2);

    /** SMTP 发送租约有效期；过期 SENDING 批次核对为 UNCERTAIN，不自动重发。 */
    private Duration sendLeaseDuration = Duration.ofMinutes(2);

    /** EPUB 产物持久化目录；存储位置由服务端生成相对路径，不通过 API 暴露。 */
    private String artifactDirectory = "data/epubs";

    @PostConstruct
    void validate() {
        if (maxItems < 1 || maxItems > 100) {
            throw new IllegalArgumentException("delivery.max-items must be between 1 and 100");
        }
        if (maxCandidates < 1 || maxCandidates > 5000) {
            throw new IllegalArgumentException("delivery.max-candidates must be between 1 and 5000");
        }
        if (maxCandidates < maxItems) {
            throw new IllegalArgumentException("delivery.max-candidates must be at least delivery.max-items");
        }
        if (maxEpubBytes < 1024 || maxEpubBytes > 104_857_600L) {
            throw new IllegalArgumentException(
                "delivery.max-epub-bytes must be between 1024 and 104857600");
        }
        if (batchPageSizeDefault < 1 || batchPageSizeDefault > 100) {
            throw new IllegalArgumentException(
                "delivery.batch-page-size-default must be between 1 and 100");
        }
        if (batchPageSizeMax < 1 || batchPageSizeMax > 100) {
            throw new IllegalArgumentException(
                "delivery.batch-page-size-max must be between 1 and 100");
        }
        if (batchPageSizeDefault > batchPageSizeMax) {
            throw new IllegalArgumentException(
                "delivery.batch-page-size-default must not exceed delivery.batch-page-size-max");
        }
        if (buildLeaseDuration == null
            || buildLeaseDuration.compareTo(Duration.ofSeconds(10)) < 0
            || buildLeaseDuration.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException(
                "delivery.build-lease-duration must be between 10s and 1h");
        }
        if (sendLeaseDuration == null
            || sendLeaseDuration.compareTo(Duration.ofSeconds(10)) < 0
            || sendLeaseDuration.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException(
                "delivery.send-lease-duration must be between 10s and 1h");
        }
        if (artifactDirectory == null || artifactDirectory.isBlank()) {
            throw new IllegalArgumentException(
                "delivery.artifact-directory must not be blank");
        }
    }

    public int getMaxItems() {
        return maxItems;
    }

    public void setMaxItems(int maxItems) {
        this.maxItems = maxItems;
    }

    public int getMaxCandidates() {
        return maxCandidates;
    }

    public void setMaxCandidates(int maxCandidates) {
        this.maxCandidates = maxCandidates;
    }

    public long getMaxEpubBytes() {
        return maxEpubBytes;
    }

    public void setMaxEpubBytes(long maxEpubBytes) {
        this.maxEpubBytes = maxEpubBytes;
    }

    public int getBatchPageSizeDefault() {
        return batchPageSizeDefault;
    }

    public void setBatchPageSizeDefault(int batchPageSizeDefault) {
        this.batchPageSizeDefault = batchPageSizeDefault;
    }

    public int getBatchPageSizeMax() {
        return batchPageSizeMax;
    }

    public void setBatchPageSizeMax(int batchPageSizeMax) {
        this.batchPageSizeMax = batchPageSizeMax;
    }

    public Duration getBuildLeaseDuration() {
        return buildLeaseDuration;
    }

    public void setBuildLeaseDuration(Duration buildLeaseDuration) {
        this.buildLeaseDuration = buildLeaseDuration;
    }

    public Duration getSendLeaseDuration() {
        return sendLeaseDuration;
    }

    public void setSendLeaseDuration(Duration sendLeaseDuration) {
        this.sendLeaseDuration = sendLeaseDuration;
    }

    public String getArtifactDirectory() {
        return artifactDirectory;
    }

    public void setArtifactDirectory(String artifactDirectory) {
        this.artifactDirectory = artifactDirectory;
    }
}
