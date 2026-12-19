package com.openkindlerss.config;

import jakarta.annotation.PostConstruct;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 正文抓取与提取调度配置，对应 {@code application.yaml} 中的 {@code content.fetch.*}。
 *
 * <p>默认值为本项目候选配置；正文网络抓取的 URL、SSRF、重定向、超时和响应体上限
 * 与 Feed 抓取共享 {@code feed-fetch.*}，避免出现两套不一致的安全边界。
 *
 * @author zhangjie
 */
@ConfigurationProperties(prefix = "content.fetch")
public class ContentFetchProperties {

    /** 是否启用 Quartz 自动正文抓取任务；手动重试端点不受此开关影响。 */
    private boolean enabled = true;

    /** Quartz 自动正文抓取任务运行间隔。 */
    private Duration scheduleInterval = Duration.ofMinutes(1);

    /** 应用启动后首次自动正文抓取延迟。 */
    private Duration initialDelay = Duration.ofSeconds(30);

    /** 单次自动任务最多领取的正文数量。 */
    private int batchSize = 5;

    /** 单篇正文抓取租约有效期。 */
    private Duration leaseDuration = Duration.ofMinutes(2);

    /** 单篇正文最大尝试次数，达到后进入 UNAVAILABLE。 */
    private int maxAttempts = 3;

    /** 首次可重试失败后的基础退避时长。 */
    private Duration retryBase = Duration.ofMinutes(5);

    /** 指数退避的最大时长。 */
    private Duration retryMax = Duration.ofHours(1);

    /** 退避抖动比例（0 表示无抖动，±jitterRatio）。 */
    private double jitterRatio = 0.2;

    /** 提取纯文本的最小字符数；低于该值视为 ARTICLE_EXTRACT_EMPTY。 */
    private int minTextLength = 200;

    /** 解析后 DOM 元素节点数上限，超过时标记 ARTICLE_TOO_LARGE。 */
    private int maxDomNodes = 50_000;

    /** 单个正文净化 HTML 的最大字符数，超过时标记 ARTICLE_TOO_LARGE。 */
    private int maxSanitizedChars = 500_000;

    /** 单个正文纯文本的最大字符数，超过时截断后再保存。 */
    private int maxPlainTextChars = 500_000;

    @PostConstruct
    void validate() {
        if (scheduleInterval == null
            || scheduleInterval.compareTo(Duration.ofSeconds(10)) < 0
            || scheduleInterval.compareTo(Duration.ofHours(24)) > 0) {
            throw new IllegalArgumentException("content.fetch.schedule-interval must be between 10s and 24h");
        }
        if (initialDelay == null
            || initialDelay.isNegative()
            || initialDelay.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException("content.fetch.initial-delay must be between 0 and 1h");
        }
        if (batchSize < 1 || batchSize > 100) {
            throw new IllegalArgumentException("content.fetch.batch-size must be between 1 and 100");
        }
        if (leaseDuration == null
            || leaseDuration.compareTo(Duration.ofSeconds(10)) < 0
            || leaseDuration.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException("content.fetch.lease-duration must be between 10s and 1h");
        }
        if (maxAttempts < 1 || maxAttempts > 10) {
            throw new IllegalArgumentException("content.fetch.max-attempts must be between 1 and 10");
        }
        if (retryBase == null || retryBase.compareTo(Duration.ofSeconds(1)) < 0) {
            throw new IllegalArgumentException("content.fetch.retry-base must be at least 1s");
        }
        if (retryMax == null || retryMax.compareTo(retryBase) < 0) {
            throw new IllegalArgumentException("content.fetch.retry-max must be at least content.fetch.retry-base");
        }
        if (Double.isNaN(jitterRatio) || jitterRatio < 0 || jitterRatio > 0.5) {
            throw new IllegalArgumentException("content.fetch.jitter-ratio must be between 0 and 0.5");
        }
        if (minTextLength < 1 || minTextLength > 100_000) {
            throw new IllegalArgumentException("content.fetch.min-text-length must be between 1 and 100000");
        }
        if (maxDomNodes < 100 || maxDomNodes > 1_000_000) {
            throw new IllegalArgumentException(
                "content.fetch.max-dom-nodes must be between 100 and 1000000");
        }
        if (maxSanitizedChars < 1_000 || maxSanitizedChars > 5_000_000) {
            throw new IllegalArgumentException(
                "content.fetch.max-sanitized-chars must be between 1000 and 5000000");
        }
        if (maxPlainTextChars < 1_000 || maxPlainTextChars > 5_000_000) {
            throw new IllegalArgumentException(
                "content.fetch.max-plain-text-chars must be between 1000 and 5000000");
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Duration getScheduleInterval() {
        return scheduleInterval;
    }

    public void setScheduleInterval(Duration scheduleInterval) {
        this.scheduleInterval = scheduleInterval;
    }

    public Duration getInitialDelay() {
        return initialDelay;
    }

    public void setInitialDelay(Duration initialDelay) {
        this.initialDelay = initialDelay;
    }

    public int getBatchSize() {
        return batchSize;
    }

    public void setBatchSize(int batchSize) {
        this.batchSize = batchSize;
    }

    public Duration getLeaseDuration() {
        return leaseDuration;
    }

    public void setLeaseDuration(Duration leaseDuration) {
        this.leaseDuration = leaseDuration;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(int maxAttempts) {
        this.maxAttempts = maxAttempts;
    }

    public Duration getRetryBase() {
        return retryBase;
    }

    public void setRetryBase(Duration retryBase) {
        this.retryBase = retryBase;
    }

    public Duration getRetryMax() {
        return retryMax;
    }

    public void setRetryMax(Duration retryMax) {
        this.retryMax = retryMax;
    }

    public double getJitterRatio() {
        return jitterRatio;
    }

    public void setJitterRatio(double jitterRatio) {
        this.jitterRatio = jitterRatio;
    }

    public int getMinTextLength() {
        return minTextLength;
    }

    public void setMinTextLength(int minTextLength) {
        this.minTextLength = minTextLength;
    }

    public int getMaxDomNodes() {
        return maxDomNodes;
    }

    public void setMaxDomNodes(int maxDomNodes) {
        this.maxDomNodes = maxDomNodes;
    }

    public int getMaxSanitizedChars() {
        return maxSanitizedChars;
    }

    public void setMaxSanitizedChars(int maxSanitizedChars) {
        this.maxSanitizedChars = maxSanitizedChars;
    }

    public int getMaxPlainTextChars() {
        return maxPlainTextChars;
    }

    public void setMaxPlainTextChars(int maxPlainTextChars) {
        this.maxPlainTextChars = maxPlainTextChars;
    }
}
