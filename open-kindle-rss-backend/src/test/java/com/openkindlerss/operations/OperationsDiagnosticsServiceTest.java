package com.openkindlerss.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.openkindlerss.operations.application.ApplicationInfo;
import com.openkindlerss.operations.application.DatabaseStatusSummary;
import com.openkindlerss.operations.application.HealthStatusSummary;
import com.openkindlerss.operations.application.MigrationStatusSummary;
import com.openkindlerss.operations.application.OperationsDiagnostics;
import com.openkindlerss.operations.application.OperationsDiagnosticsService;
import com.openkindlerss.operations.application.OperationsStatusService;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;

/**
 * 脱敏运维诊断摘要服务异常隔离单元测试。
 */
class OperationsDiagnosticsServiceTest {

    @Test
    void readerOrStatusFailureDegradesIndependentlyWithoutLeakingExceptionMessage() {
        OperationsStatusService statusService = mock(OperationsStatusService.class);
        when(statusService.statusForUser(org.mockito.ArgumentMatchers.any()))
            .thenThrow(new IllegalStateException("jdbc:postgresql://secret and token"));
        Instant now = Instant.parse("2026-12-31T12:00:00Z");

        OperationsDiagnosticsService service = new OperationsDiagnosticsService(
            () -> {
                throw new IllegalStateException("secret application detail");
            },
            () -> {
                throw new IllegalStateException("secret database detail");
            },
            () -> {
                throw new IllegalStateException("secret migration detail");
            },
            () -> {
                throw new IllegalStateException("secret health detail");
            },
            statusService,
            Clock.fixed(now, ZoneOffset.UTC));

        OperationsDiagnostics diagnostics =
            service.diagnosticsForUser(UUID.fromString("00000000-0000-0000-0000-000000000001"));

        assertThat(diagnostics.observedAt()).isEqualTo(now);
        assertThat(diagnostics.application().name()).isEqualTo("unknown");
        assertThat(diagnostics.application().version()).isEqualTo("unknown");
        assertThat(diagnostics.database())
            .isEqualTo(new DatabaseStatusSummary(false, null, null));
        assertThat(diagnostics.migrations())
            .isEqualTo(new MigrationStatusSummary(false, null, 0, 0, false));
        assertThat(diagnostics.health())
            .isEqualTo(new HealthStatusSummary("UNKNOWN", "UNKNOWN"));
        assertThat(diagnostics.status()).isNull();
        assertThat(diagnostics.toString())
            .doesNotContain("secret")
            .doesNotContain("jdbc:postgresql")
            .doesNotContain("token");
    }
}
