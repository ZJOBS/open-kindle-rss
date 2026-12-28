package com.openkindlerss.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;

import org.junit.jupiter.api.Test;

/**
 * 恢复作业配置启动范围校验单元测试。
 */
class OperationsRecoveryPropertiesTest {

    @Test
    void defaultsAndBoundariesPassValidation() {
        OperationsRecoveryProperties defaults = new OperationsRecoveryProperties();
        assertThatCode(defaults::validate).doesNotThrowAnyException();
        assertThat(defaults.isEnabled()).isTrue();
        assertThat(defaults.getScheduleInterval()).isEqualTo(Duration.ofMinutes(5));
        assertThat(defaults.getInitialDelay()).isEqualTo(Duration.ofSeconds(30));
        assertThat(defaults.getBatchSize()).isEqualTo(100);

        OperationsRecoveryProperties lower = new OperationsRecoveryProperties();
        lower.setScheduleInterval(Duration.ofSeconds(10));
        lower.setInitialDelay(Duration.ZERO);
        lower.setBatchSize(1);
        assertThatCode(lower::validate).doesNotThrowAnyException();

        OperationsRecoveryProperties upper = new OperationsRecoveryProperties();
        upper.setScheduleInterval(Duration.ofHours(24));
        upper.setInitialDelay(Duration.ofHours(1));
        upper.setBatchSize(1000);
        assertThatCode(upper::validate).doesNotThrowAnyException();
    }

    @Test
    void invalidIntervalsAndInitialDelaysAreRejected() {
        OperationsRecoveryProperties tooShort = new OperationsRecoveryProperties();
        tooShort.setScheduleInterval(Duration.ofSeconds(9));
        assertThatThrownBy(tooShort::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("schedule-interval");

        OperationsRecoveryProperties tooLong = new OperationsRecoveryProperties();
        tooLong.setScheduleInterval(Duration.ofHours(24).plusMillis(1));
        assertThatThrownBy(tooLong::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("schedule-interval");

        OperationsRecoveryProperties nullInterval = new OperationsRecoveryProperties();
        nullInterval.setScheduleInterval(null);
        assertThatThrownBy(nullInterval::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("schedule-interval");

        OperationsRecoveryProperties negativeDelay = new OperationsRecoveryProperties();
        negativeDelay.setInitialDelay(Duration.ofMillis(-1));
        assertThatThrownBy(negativeDelay::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("initial-delay");

        OperationsRecoveryProperties tooLongDelay = new OperationsRecoveryProperties();
        tooLongDelay.setInitialDelay(Duration.ofHours(1).plusMillis(1));
        assertThatThrownBy(tooLongDelay::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("initial-delay");

        OperationsRecoveryProperties nullDelay = new OperationsRecoveryProperties();
        nullDelay.setInitialDelay(null);
        assertThatThrownBy(nullDelay::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("initial-delay");
    }

    @Test
    void invalidBatchSizesAreRejected() {
        OperationsRecoveryProperties zero = new OperationsRecoveryProperties();
        zero.setBatchSize(0);
        assertThatThrownBy(zero::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("batch-size");

        OperationsRecoveryProperties oversized = new OperationsRecoveryProperties();
        oversized.setBatchSize(1001);
        assertThatThrownBy(oversized::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("batch-size");
    }
}
