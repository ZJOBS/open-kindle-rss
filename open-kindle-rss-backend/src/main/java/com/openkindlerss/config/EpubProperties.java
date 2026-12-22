package com.openkindlerss.config;

import jakarta.annotation.PostConstruct;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * EPUB 3 生成的单章与 ZIP 结构限制配置，对应 {@code application.yaml} 中的 {@code epub.*}。
 *
 * <p>总输出大小上限沿用 {@code delivery.max-epub-bytes}，单批条目数上限沿用
 * {@code delivery.max-items}，避免出现两套不一致的容量边界。默认值为本项目候选配置，
 * 待目标 Kindle 设备与邮箱限制实测后调整。
 *
 * @author zhangjie
 */
@ConfigurationProperties(prefix = "epub")
public class EpubProperties {

    /** 单个章节 XHTML 文件允许的最大字符数；超过时按内容块拆分为多个章节文件。 */
    private int maxChapterChars = 200_000;

    /** 单个 EPUB ZIP 允许的最大条目数（含 mimetype、OPF、导航、样式、封面与章节文件）。 */
    private int maxZipEntries = 500;

    @PostConstruct
    void validate() {
        if (maxChapterChars < 4_096 || maxChapterChars > 1_000_000) {
            throw new IllegalArgumentException(
                "epub.max-chapter-chars must be between 4096 and 1000000");
        }
        if (maxZipEntries < 20 || maxZipEntries > 10_000) {
            throw new IllegalArgumentException(
                "epub.max-zip-entries must be between 20 and 10000");
        }
    }

    public int getMaxChapterChars() {
        return maxChapterChars;
    }

    public void setMaxChapterChars(int maxChapterChars) {
        this.maxChapterChars = maxChapterChars;
    }

    public int getMaxZipEntries() {
        return maxZipEntries;
    }

    public void setMaxZipEntries(int maxZipEntries) {
        this.maxZipEntries = maxZipEntries;
    }
}
