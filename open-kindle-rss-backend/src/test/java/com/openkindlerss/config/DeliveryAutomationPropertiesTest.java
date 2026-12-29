package com.openkindlerss.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;

import org.junit.jupiter.api.Test;

/**
 * 自动投递计划调度配置启动范围校验单元测试。
 */
class DeliveryAutomationPropertiesTest {

    @Test
    void defaultsAndBoundariesPassValidationAndAutoSendIsOffByDefault() {
        DeliveryAutomationProperties defaults = new DeliveryAutomationProperties();
        assertThatCode(defaults::validate).doesNotThrowAnyException();
        assertThat(defaults.isEnabled()).isFalse();
        assertThat(defaults.isAutoSendEnabled()).isFalse();
        assertThat(defaults.getScheduleInterval()).isEqualTo(Duration.ofMinutes(1));
        assertThat(defaults.getInitialDelay()).isEqualTo(Duration.ofSeconds(30));
        assertThat(defaults.getPlanBatchSize()).isEqualTo(20);
        assertThat(defaults.getBuildBatchSize()).isEqualTo(10);
        assertThat(defaults.getSendBatchSize()).isEqualTo(5);
        assertThat(defaults.getMaxBacklogWindows()).isEqualTo(3);

        DeliveryAutomationProperties lower = new DeliveryAutomationProperties();
        lower.setScheduleInterval(Duration.ofSeconds(10));
        lower.setInitialDelay(Duration.ZERO);
        lower.setPlanBatchSize(1);
        lower.setBuildBatchSize(1);
        lower.setSendBatchSize(1);
        lower.setMaxBacklogWindows(1);
        assertThatCode(lower::validate).doesNotThrowAnyException();

        DeliveryAutomationProperties upper = new DeliveryAutomationProperties();
        upper.setEnabled(true);
        upper.setAutoSendEnabled(true);
        upper.setScheduleInterval(Duration.ofHours(24));
        upper.setInitialDelay(Duration.ofHours(1));
        upper.setPlanBatchSize(500);
        upper.setBuildBatchSize(100);
        upper.setSendBatchSize(100);
        upper.setMaxBacklogWindows(365);
        assertThatCode(upper::validate).doesNotThrowAnyException();
    }

    @Test
    void invalidMaxBacklogWindowsAreRejected() {
        DeliveryAutomationProperties zero = new DeliveryAutomationProperties();
        zero.setMaxBacklogWindows(0);
        assertThatThrownBy(zero::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("max-backlog-windows");

        DeliveryAutomationProperties oversized = new DeliveryAutomationProperties();
        oversized.setMaxBacklogWindows(366);
        assertThatThrownBy(oversized::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("max-backlog-windows");
    }

    @Test
    void invalidScheduleIntervalsAndInitialDelaysAreRejected() {
        DeliveryAutomationProperties tooShort = new DeliveryAutomationProperties();
        tooShort.setScheduleInterval(Duration.ofSeconds(9));
        assertThatThrownBy(tooShort::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("schedule-interval");

        DeliveryAutomationProperties tooLong = new DeliveryAutomationProperties();
        tooLong.setScheduleInterval(Duration.ofHours(24).plusMillis(1));
        assertThatThrownBy(tooLong::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("schedule-interval");

        DeliveryAutomationProperties nullInterval = new DeliveryAutomationProperties();
        nullInterval.setScheduleInterval(null);
        assertThatThrownBy(nullInterval::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("schedule-interval");

        DeliveryAutomationProperties negativeDelay = new DeliveryAutomationProperties();
        negativeDelay.setInitialDelay(Duration.ofMillis(-1));
        assertThatThrownBy(negativeDelay::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("initial-delay");

        DeliveryAutomationProperties tooLongDelay = new DeliveryAutomationProperties();
        tooLongDelay.setInitialDelay(Duration.ofHours(1).plusMillis(1));
        assertThatThrownBy(tooLongDelay::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("initial-delay");

        DeliveryAutomationProperties nullDelay = new DeliveryAutomationProperties();
        nullDelay.setInitialDelay(null);
        assertThatThrownBy(nullDelay::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("initial-delay");
    }

    @Test
    void invalidBatchSizesAreRejected() {
        DeliveryAutomationProperties zeroPlan = new DeliveryAutomationProperties();
        zeroPlan.setPlanBatchSize(0);
        assertThatThrownBy(zeroPlan::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("plan-batch-size");

        DeliveryAutomationProperties oversizedPlan = new DeliveryAutomationProperties();
        oversizedPlan.setPlanBatchSize(501);
        assertThatThrownBy(oversizedPlan::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("plan-batch-size");

        DeliveryAutomationProperties zeroBuild = new DeliveryAutomationProperties();
        zeroBuild.setBuildBatchSize(0);
        assertThatThrownBy(zeroBuild::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("build-batch-size");

        DeliveryAutomationProperties oversizedBuild = new DeliveryAutomationProperties();
        oversizedBuild.setBuildBatchSize(101);
        assertThatThrownBy(oversizedBuild::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("build-batch-size");

        DeliveryAutomationProperties zeroSend = new DeliveryAutomationProperties();
        zeroSend.setSendBatchSize(0);
        assertThatThrownBy(zeroSend::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("send-batch-size");

        DeliveryAutomationProperties oversizedSend = new DeliveryAutomationProperties();
        oversizedSend.setSendBatchSize(101);
        assertThatThrownBy(oversizedSend::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("send-batch-size");
    }

    @Test
    void autoSendRequiresAutomationEnabled() {
        DeliveryAutomationProperties invalid = new DeliveryAutomationProperties();
        invalid.setEnabled(false);
        invalid.setAutoSendEnabled(true);
        assertThatThrownBy(invalid::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("auto-send-enabled");
    }
}
