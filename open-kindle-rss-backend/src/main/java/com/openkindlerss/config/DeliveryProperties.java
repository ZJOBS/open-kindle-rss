package com.openkindlerss.config;

import jakarta.annotation.PostConstruct;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 投递计划与 EPUB 生成上限配置，对应 {@code application.yaml} 中的 {@code delivery.*}。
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

    /** 单次预览最多扫描的窗口候选条目数，防止极端积压下无界读取。 */
    private int maxCandidates = 500;

    /** 单个 EPUB 产物的最大字节数估算/校验上限。 */
    private long maxEpubBytes = 26_214_400L;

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
}
