package com.openkindlerss.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;

import org.junit.jupiter.api.Test;

/**
 * 数据与 EPUB artifact 保留期清理配置校验单元测试。
 */
class OperationsCleanupPropertiesTest {

    @Test
    void defaultsAndBoundariesPassValidation() {
        OperationsCleanupProperties defaults = new OperationsCleanupProperties();
        assertThatCode(defaults::validate).doesNotThrowAnyException();
        assertThat(defaults.isEnabled()).isFalse();
        assertThat(defaults.getScheduleInterval()).isEqualTo(Duration.ofHours(24));
        assertThat(defaults.getInitialDelay()).isEqualTo(Duration.ofMinutes(1));
        assertThat(defaults.getBatchSize()).isEqualTo(100);
        assertThat(defaults.getRetention().getLoginTokens()).isEqualTo(Duration.ofDays(30));
        assertThat(defaults.getRetention().getSessions()).isEqualTo(Duration.ofDays(30));
        assertThat(defaults.getRetention().getPollRuns()).isEqualTo(Duration.ofDays(30));
        assertThat(defaults.getRetention().getArticleContents()).isEqualTo(Duration.ofDays(180));
        assertThat(defaults.getRetention().getFeedEntries()).isEqualTo(Duration.ofDays(365));
        assertThat(defaults.getRetention().getArtifacts()).isEqualTo(Duration.ofDays(90));
        assertThat(defaults.getRetention().getTempFiles()).isEqualTo(Duration.ofDays(1));

        OperationsCleanupProperties lower = new OperationsCleanupProperties();
        lower.setScheduleInterval(Duration.ofHours(1));
        lower.setInitialDelay(Duration.ZERO);
        lower.setBatchSize(1);
        lower.getRetention().setLoginTokens(Duration.ofHours(1));
        lower.getRetention().setSessions(Duration.ofHours(1));
        lower.getRetention().setPollRuns(Duration.ofHours(1));
        lower.getRetention().setArticleContents(Duration.ofHours(1));
        lower.getRetention().setFeedEntries(Duration.ofHours(1));
        lower.getRetention().setArtifacts(Duration.ofHours(1));
        lower.getRetention().setTempFiles(Duration.ofHours(1));
        assertThatCode(lower::validate).doesNotThrowAnyException();

        OperationsCleanupProperties upper = new OperationsCleanupProperties();
        upper.setScheduleInterval(Duration.ofDays(7));
        upper.setInitialDelay(Duration.ofHours(1));
        upper.setBatchSize(1000);
        upper.getRetention().setLoginTokens(Duration.ofDays(3650));
        upper.getRetention().setSessions(Duration.ofDays(3650));
        upper.getRetention().setPollRuns(Duration.ofDays(3650));
        upper.getRetention().setArticleContents(Duration.ofDays(3650));
        upper.getRetention().setFeedEntries(Duration.ofDays(3650));
        upper.getRetention().setArtifacts(Duration.ofDays(3650));
        upper.getRetention().setTempFiles(Duration.ofDays(3650));
        assertThatCode(upper::validate).doesNotThrowAnyException();
    }

    @Test
    void invalidScheduleAndBatchSizeAreRejected() {
        OperationsCleanupProperties tooShort = new OperationsCleanupProperties();
        tooShort.setScheduleInterval(Duration.ofMinutes(59));
        assertThatThrownBy(tooShort::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("schedule-interval");

        OperationsCleanupProperties tooLong = new OperationsCleanupProperties();
        tooLong.setScheduleInterval(Duration.ofDays(7).plusSeconds(1));
        assertThatThrownBy(tooLong::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("schedule-interval");

        OperationsCleanupProperties nullDelay = new OperationsCleanupProperties();
        nullDelay.setInitialDelay(null);
        assertThatThrownBy(nullDelay::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("initial-delay");

        OperationsCleanupProperties negativeDelay = new OperationsCleanupProperties();
        negativeDelay.setInitialDelay(Duration.ofMillis(-1));
        assertThatThrownBy(negativeDelay::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("initial-delay");

        OperationsCleanupProperties zeroBatch = new OperationsCleanupProperties();
        zeroBatch.setBatchSize(0);
        assertThatThrownBy(zeroBatch::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("batch-size");

        OperationsCleanupProperties oversizedBatch = new OperationsCleanupProperties();
        oversizedBatch.setBatchSize(1001);
        assertThatThrownBy(oversizedBatch::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("batch-size");
    }

    @Test
    void invalidRetentionDurationsAreRejected() {
        OperationsCleanupProperties properties = new OperationsCleanupProperties();
        properties.getRetention().setArticleContents(Duration.ofMinutes(59));
        assertThatThrownBy(properties::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("article-contents");

        OperationsCleanupProperties oversized = new OperationsCleanupProperties();
        oversized.getRetention().setArtifacts(Duration.ofDays(3650).plusSeconds(1));
        assertThatThrownBy(oversized::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("artifacts");

        OperationsCleanupProperties tooShortTempFiles = new OperationsCleanupProperties();
        tooShortTempFiles.getRetention().setTempFiles(Duration.ofMinutes(59));
        assertThatThrownBy(tooShortTempFiles::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("temp-files");

        OperationsCleanupProperties missingTempFiles = new OperationsCleanupProperties();
        missingTempFiles.getRetention().setTempFiles(null);
        assertThatThrownBy(missingTempFiles::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("temp-files");

        OperationsCleanupProperties missing = new OperationsCleanupProperties();
        missing.getRetention().setLoginTokens(null);
        assertThatThrownBy(missing::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("login-tokens");

        OperationsCleanupProperties nullRetention = new OperationsCleanupProperties();
        nullRetention.setRetention(null);
        assertThatThrownBy(nullRetention::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("retention");
    }
}
