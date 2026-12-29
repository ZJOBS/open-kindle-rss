package com.openkindlerss.config;

import jakarta.annotation.PostConstruct;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 数据与 EPUB artifact 清理配置，对应 {@code operations.cleanup.*}。
 *
 * <p>周期任务默认关闭；即使显式启用也只执行 dry-run 统计与审计，不删除数据。真正的删除/清理
 * 必须由已认证操作者先查看 dry-run 结果，再通过受保护 API 显式确认执行。各类数据保留期独立配置，
 * 默认值仅为本项目候选策略，不代表原版语义。
 *
 * @author zhangjie
 */
@ConfigurationProperties(prefix = "operations.cleanup")
public class OperationsCleanupProperties {

    /** 是否注册 Quartz 周期性清理 dry-run 审计作业；默认关闭，且该作业永不执行删除。 */
    private boolean enabled = false;

    /** 周期 dry-run 审计作业间隔，默认 24 小时。 */
    private Duration scheduleInterval = Duration.ofHours(24);

    /** 应用启动后首次周期 dry-run 审计延迟，默认 1 分钟。 */
    private Duration initialDelay = Duration.ofMinutes(1);

    /** 单次清理 dry-run/apply 每个类别最多列出/处理的候选数量。 */
    private int batchSize = 100;

    /** 各类数据的独立保留期。 */
    private Retention retention = new Retention();

    @PostConstruct
    void validate() {
        if (scheduleInterval == null
            || scheduleInterval.compareTo(Duration.ofHours(1)) < 0
            || scheduleInterval.compareTo(Duration.ofDays(7)) > 0) {
            throw new IllegalArgumentException(
                "operations.cleanup.schedule-interval must be between 1h and 7d");
        }
        if (initialDelay == null
            || initialDelay.isNegative()
            || initialDelay.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException(
                "operations.cleanup.initial-delay must be between 0 and 1h");
        }
        if (batchSize < 1 || batchSize > 1000) {
            throw new IllegalArgumentException(
                "operations.cleanup.batch-size must be between 1 and 1000");
        }
        if (retention == null) {
            throw new IllegalArgumentException("operations.cleanup.retention must not be null");
        }
        retention.validate();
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

    public Retention getRetention() {
        return retention;
    }

    public void setRetention(Retention retention) {
        this.retention = retention;
    }

    /**
     * 各类数据的独立保留期配置；每项范围 1h 至 3650d。
     */
    public static class Retention {

        /** 过期登录令牌保留期，默认 30 天。 */
        private Duration loginTokens = Duration.ofDays(30);

        /** 过期或已撤销会话保留期，默认 30 天。 */
        private Duration sessions = Duration.ofDays(30);

        /** 已完成轮询诊断记录保留期，默认 30 天。 */
        private Duration pollRuns = Duration.ofDays(30);

        /** 已取得正文内容的保留期，默认 180 天。 */
        private Duration articleContents = Duration.ofDays(180);

        /** 首次发现的 Feed 条目保留期，默认 365 天。 */
        private Duration feedEntries = Duration.ofDays(365);

        /** 终态投递批次 EPUB artifact 保留期，默认 90 天。 */
        private Duration artifacts = Duration.ofDays(90);

        /** 受控目录下遗留写入临时文件保留期，默认 1 天。 */
        private Duration tempFiles = Duration.ofDays(1);

        void validate() {
            validateDuration("login-tokens", loginTokens);
            validateDuration("sessions", sessions);
            validateDuration("poll-runs", pollRuns);
            validateDuration("article-contents", articleContents);
            validateDuration("feed-entries", feedEntries);
            validateDuration("artifacts", artifacts);
            validateDuration("temp-files", tempFiles);
        }

        private static void validateDuration(String name, Duration value) {
            if (value == null
                || value.compareTo(Duration.ofHours(1)) < 0
                || value.compareTo(Duration.ofDays(3650)) > 0) {
                throw new IllegalArgumentException(
                    "operations.cleanup.retention." + name + " must be between 1h and 3650d");
            }
        }

        public Duration getLoginTokens() {
            return loginTokens;
        }

        public void setLoginTokens(Duration loginTokens) {
            this.loginTokens = loginTokens;
        }

        public Duration getSessions() {
            return sessions;
        }

        public void setSessions(Duration sessions) {
            this.sessions = sessions;
        }

        public Duration getPollRuns() {
            return pollRuns;
        }

        public void setPollRuns(Duration pollRuns) {
            this.pollRuns = pollRuns;
        }

        public Duration getArticleContents() {
            return articleContents;
        }

        public void setArticleContents(Duration articleContents) {
            this.articleContents = articleContents;
        }

        public Duration getFeedEntries() {
            return feedEntries;
        }

        public void setFeedEntries(Duration feedEntries) {
            this.feedEntries = feedEntries;
        }

        public Duration getArtifacts() {
            return artifacts;
        }

        public void setArtifacts(Duration artifacts) {
            this.artifacts = artifacts;
        }

        public Duration getTempFiles() {
            return tempFiles;
        }

        public void setTempFiles(Duration tempFiles) {
            this.tempFiles = tempFiles;
        }
    }
}
