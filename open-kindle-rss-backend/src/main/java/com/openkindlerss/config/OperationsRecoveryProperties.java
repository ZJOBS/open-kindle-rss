package com.openkindlerss.config;

import jakarta.annotation.PostConstruct;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 恢复作业配置，对应 {@code operations.recovery.*}。
 *
 * <p>恢复作业只做保守核对与报告：过期 {@code SENDING} 转为 {@code UNCERTAIN} 且不自动重发；
 * 轮询/正文/构建过期租约只统计报告，由既有领取查询按租约回收。默认启用固定间隔扫描，测试
 * 环境可通过 {@code operations.recovery.enabled=false} 关闭后台 Quartz 作业。
 *
 * @author zhangjie
 */
@ConfigurationProperties(prefix = "operations.recovery")
public class OperationsRecoveryProperties {

    /** 是否注册 Quartz 周期性恢复作业；关闭时启动恢复报告仍执行。 */
    private boolean enabled = true;

    /** 周期性恢复作业扫描间隔。 */
    private Duration scheduleInterval = Duration.ofMinutes(5);

    /** 应用启动后首次周期性恢复作业延迟。 */
    private Duration initialDelay = Duration.ofSeconds(30);

    /** 单次恢复扫描最多核对的过期发送批次数量。 */
    private int batchSize = 100;

    @PostConstruct
    void validate() {
        if (scheduleInterval == null
            || scheduleInterval.compareTo(Duration.ofSeconds(10)) < 0
            || scheduleInterval.compareTo(Duration.ofHours(24)) > 0) {
            throw new IllegalArgumentException(
                "operations.recovery.schedule-interval must be between 10s and 24h");
        }
        if (initialDelay == null
            || initialDelay.isNegative()
            || initialDelay.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException(
                "operations.recovery.initial-delay must be between 0 and 1h");
        }
        if (batchSize < 1 || batchSize > 1000) {
            throw new IllegalArgumentException(
                "operations.recovery.batch-size must be between 1 and 1000");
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
}
