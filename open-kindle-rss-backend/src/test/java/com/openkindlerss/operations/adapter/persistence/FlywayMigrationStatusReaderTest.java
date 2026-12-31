package com.openkindlerss.operations.adapter.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.openkindlerss.operations.application.MigrationStatusSummary;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationInfoService;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

/**
 * Flyway 迁移状态读取适配器单元测试。
 */
class FlywayMigrationStatusReaderTest {

    @Test
    void summarizesCurrentVersionAppliedAndPendingCounts() {
        Flyway flyway = mock(Flyway.class);
        MigrationInfoService infoService = mock(MigrationInfoService.class);
        MigrationInfo current = migration("11");
        MigrationInfo previous = migration("10");
        MigrationInfo next = migration("12");

        when(flyway.info()).thenReturn(infoService);
        when(infoService.applied()).thenReturn(new MigrationInfo[] {previous, current});
        when(infoService.pending()).thenReturn(new MigrationInfo[0]);
        when(infoService.current()).thenReturn(current);

        MigrationStatusSummary upToDate = reader(flyway).readStatus();
        assertThat(upToDate).isEqualTo(
            new MigrationStatusSummary(true, "11", 2, 0, true));

        when(infoService.pending()).thenReturn(new MigrationInfo[] {next});
        MigrationStatusSummary pending = reader(flyway).readStatus();
        assertThat(pending).isEqualTo(
            new MigrationStatusSummary(true, "11", 2, 1, false));
    }

    @Test
    void missingFlywayOrFailureDegradesToUnavailableAndNotUpToDate() {
        Flyway failing = mock(Flyway.class);
        when(failing.info()).thenThrow(new IllegalStateException(
            "jdbc:postgresql://db.internal secret migration detail"));

        MigrationStatusSummary summary = reader(failing).readStatus();

        assertThat(summary).isEqualTo(
            new MigrationStatusSummary(false, null, 0, 0, false));
        assertThat(summary.toString())
            .doesNotContain("jdbc:postgresql")
            .doesNotContain("secret")
            .doesNotContain("db.internal");

        assertThat(reader(null).readStatus())
            .isEqualTo(new MigrationStatusSummary(false, null, 0, 0, false));
    }

    @SuppressWarnings("unchecked")
    private static FlywayMigrationStatusReader reader(Flyway flyway) {
        ObjectProvider<Flyway> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(flyway);
        return new FlywayMigrationStatusReader(provider);
    }

    private static MigrationInfo migration(String version) {
        MigrationInfo info = mock(MigrationInfo.class);
        when(info.getVersion()).thenReturn(MigrationVersion.fromVersion(version));
        return info;
    }
}
