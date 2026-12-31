package com.openkindlerss.operations.adapter.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.openkindlerss.operations.application.HealthStatusSummary;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthEndpoint;

/**
 * Actuator 健康状态码读取适配器单元测试。
 */
class ActuatorHealthStatusReaderTest {

    @Test
    void extractsOnlyStatusCodesWithoutHealthDetails() {
        HealthEndpoint endpoint = mock(HealthEndpoint.class);
        when(endpoint.healthForPath("liveness")).thenReturn(Health.up().build());
        when(endpoint.healthForPath("readiness")).thenReturn(
            Health.outOfService().build());

        HealthStatusSummary summary = reader(endpoint).readStatus();

        assertThat(summary).isEqualTo(
            new HealthStatusSummary("UP", "OUT_OF_SERVICE"));
        assertThat(summary.toString()).doesNotContain("detail");
        // 不读取聚合健康，避免仅查看诊断摘要就触发外部 SMTP 健康检查。
        verify(endpoint, never()).health();
    }

    @Test
    void missingEndpointOrFailureDegradesToUnknownWithoutLeakingMessage() {
        HealthEndpoint failing = mock(HealthEndpoint.class);
        when(failing.healthForPath("liveness")).thenThrow(new IllegalStateException(
            "secret health failure detail"));

        HealthStatusSummary summary = reader(failing).readStatus();

        assertThat(summary).isEqualTo(
            new HealthStatusSummary("UNKNOWN", "UNKNOWN"));
        assertThat(summary.toString()).doesNotContain("secret").doesNotContain("failure");
        assertThat(reader(null).readStatus())
            .isEqualTo(new HealthStatusSummary("UNKNOWN", "UNKNOWN"));
    }

    @SuppressWarnings("unchecked")
    private static ActuatorHealthStatusReader reader(HealthEndpoint endpoint) {
        ObjectProvider<HealthEndpoint> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(endpoint);
        return new ActuatorHealthStatusReader(provider);
    }
}
