package com.openkindlerss.config;

import jakarta.annotation.PostConstruct;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Feed 轮询调度、租约与失败退避配置，对应 {@code application.yaml} 中的 {@code polling.*}。
 *
 * <p>默认值为本项目候选配置；所有范围在启动时校验，避免错误配置导致过频轮询或永久占用租约。
 *
 * @author zhangjie
 */
@ConfigurationProperties(prefix = "polling")
public class PollingProperties {

    /** 是否启用 Quartz 自动轮询任务；手动刷新端点不受此开关影响。 */
    private boolean enabled = true;

    /** Quartz 自动轮询任务运行间隔。 */
    private Duration scheduleInterval = Duration.ofMinutes(5);

    /** 应用启动后首次自动轮询延迟。 */
    private Duration initialDelay = Duration.ofSeconds(30);

    /** 单次自动任务最多领取的源数量。 */
    private int batchSize = 10;

    /** 单个源轮询租约有效期。 */
    private Duration leaseDuration = Duration.ofMinutes(2);

    /** 首次失败后的基础退避时长。 */
    private Duration retryBase = Duration.ofMinutes(5);

    /** 指数退避的最大时长。 */
    private Duration retryMax = Duration.ofHours(6);

    /** 退避抖动比例（0 表示无抖动，±jitterRatio）。 */
    private double jitterRatio = 0.2;

    @PostConstruct
    void validate() {
        if (scheduleInterval == null
            || scheduleInterval.compareTo(Duration.ofSeconds(10)) < 0
            || scheduleInterval.compareTo(Duration.ofHours(24)) > 0) {
            throw new IllegalArgumentException("polling.schedule-interval must be between 10s and 24h");
        }
        if (initialDelay == null
            || initialDelay.isNegative()
            || initialDelay.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException("polling.initial-delay must be between 0 and 1h");
        }
        if (batchSize < 1 || batchSize > 500) {
            throw new IllegalArgumentException("polling.batch-size must be between 1 and 500");
        }
        if (leaseDuration == null
            || leaseDuration.compareTo(Duration.ofSeconds(10)) < 0
            || leaseDuration.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException("polling.lease-duration must be between 10s and 1h");
        }
        if (retryBase == null || retryBase.compareTo(Duration.ofSeconds(1)) < 0) {
            throw new IllegalArgumentException("polling.retry-base must be at least 1s");
        }
        if (retryMax == null || retryMax.compareTo(retryBase) < 0) {
            throw new IllegalArgumentException("polling.retry-max must be at least polling.retry-base");
        }
        if (Double.isNaN(jitterRatio) || jitterRatio < 0 || jitterRatio > 0.5) {
            throw new IllegalArgumentException("polling.jitter-ratio must be between 0 and 0.5");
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
}
