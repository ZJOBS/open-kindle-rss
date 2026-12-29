package com.openkindlerss.config;

import jakarta.annotation.PostConstruct;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 自动投递计划调度与自动发送配置，对应 {@code application.yaml} 中的
 * {@code delivery.automation.*}。
 *
 * <p>默认值为本项目候选配置：自动计划调度与自动发送均默认关闭，避免首次部署或恢复后
 * 自动产生真实邮件副作用；所有范围在启动时校验。{@code auto-send-enabled=true} 仅在
 * {@code enabled=true} 时允许，防止配置开关处于无效状态造成误解。
 *
 * @author zhangjie
 */
@ConfigurationProperties(prefix = "delivery.automation")
public class DeliveryAutomationProperties {

    /** 是否启用 Quartz 自动投递计划任务；关闭时手动批次/发送端点不受影响。 */
    private boolean enabled = false;

    /** Quartz 自动投递计划任务扫描间隔。 */
    private Duration scheduleInterval = Duration.ofMinutes(1);

    /** 应用启动后首次自动投递计划扫描延迟。 */
    private Duration initialDelay = Duration.ofSeconds(30);

    /** 单次扫描最多处理的到期计划（每用户最多推进一个待处理窗口，避免积压洪峰）。 */
    private int planBatchSize = 20;

    /** 单次扫描最多构建的批次数量。 */
    private int buildBatchSize = 10;

    /** 单次扫描最多尝试自动发送的 SCHEDULED 就绪批次数量。 */
    private int sendBatchSize = 5;

    /**
     * 单个计划允许自动追赶的最大到期积压窗口数；超过后挂起该计划并等待人工确认释放。
     * 默认 3，使 2 天关机补跑（最多 3 个待处理窗口）仍可自动完成，超过则转人工确认。
     */
    private int maxBacklogWindows = 3;

    /** 是否自动发送 SCHEDULED 且 READY 的批次；默认关闭，要求 enabled=true。 */
    private boolean autoSendEnabled = false;

    @PostConstruct
    void validate() {
        if (scheduleInterval == null
            || scheduleInterval.compareTo(Duration.ofSeconds(10)) < 0
            || scheduleInterval.compareTo(Duration.ofHours(24)) > 0) {
            throw new IllegalArgumentException(
                "delivery.automation.schedule-interval must be between 10s and 24h");
        }
        if (initialDelay == null
            || initialDelay.isNegative()
            || initialDelay.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException(
                "delivery.automation.initial-delay must be between 0 and 1h");
        }
        if (planBatchSize < 1 || planBatchSize > 500) {
            throw new IllegalArgumentException(
                "delivery.automation.plan-batch-size must be between 1 and 500");
        }
        if (buildBatchSize < 1 || buildBatchSize > 100) {
            throw new IllegalArgumentException(
                "delivery.automation.build-batch-size must be between 1 and 100");
        }
        if (sendBatchSize < 1 || sendBatchSize > 100) {
            throw new IllegalArgumentException(
                "delivery.automation.send-batch-size must be between 1 and 100");
        }
        if (maxBacklogWindows < 1 || maxBacklogWindows > 365) {
            throw new IllegalArgumentException(
                "delivery.automation.max-backlog-windows must be between 1 and 365");
        }
        if (autoSendEnabled && !enabled) {
            throw new IllegalArgumentException(
                "delivery.automation.auto-send-enabled requires delivery.automation.enabled=true");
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

    public int getPlanBatchSize() {
        return planBatchSize;
    }

    public void setPlanBatchSize(int planBatchSize) {
        this.planBatchSize = planBatchSize;
    }

    public int getBuildBatchSize() {
        return buildBatchSize;
    }

    public void setBuildBatchSize(int buildBatchSize) {
        this.buildBatchSize = buildBatchSize;
    }

    public int getSendBatchSize() {
        return sendBatchSize;
    }

    public void setSendBatchSize(int sendBatchSize) {
        this.sendBatchSize = sendBatchSize;
    }

    public int getMaxBacklogWindows() {
        return maxBacklogWindows;
    }

    public void setMaxBacklogWindows(int maxBacklogWindows) {
        this.maxBacklogWindows = maxBacklogWindows;
    }

    public boolean isAutoSendEnabled() {
        return autoSendEnabled;
    }

    public void setAutoSendEnabled(boolean autoSendEnabled) {
        this.autoSendEnabled = autoSendEnabled;
    }
}
