package com.openkindlerss.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import com.openkindlerss.delivery.adapter.scheduler.DeliveryScheduleConfiguration;
import com.openkindlerss.ingestion.adapter.scheduler.PollingScheduleConfiguration;
import com.openkindlerss.operations.adapter.scheduler.CleanupScheduleConfiguration;
import com.openkindlerss.operations.adapter.scheduler.RecoveryScheduleConfiguration;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.TriggerKey;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Quartz JDBC 调度集成测试：验证启用自动轮询时作业/触发器写入独立 quartz schema 并可被读取。
 *
 * <p>使用独立嵌入式 PostgreSQL 实例以启用自动轮询，避免影响其他集成测试的
 * {@code polling.enabled=false} 约定。
 */
@SpringBootTest
class QuartzSchedulingIntegrationTest {

    private static final EmbeddedPostgres POSTGRES = startPostgres();
    private static final Path MARKER_FILE = createMarkerFile();

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add(
            "spring.datasource.url",
            () -> POSTGRES.getJdbcUrl("postgres", "postgres"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "");
        registry.add("delivery.safety.instance-marker-file", () -> MARKER_FILE.toString());
        registry.add("polling.enabled", () -> "true");
        registry.add("polling.initial-delay", () -> "1h");
        registry.add("polling.schedule-interval", () -> "1h");
    }

    private static Path createMarkerFile() {
        try {
            return Files.createTempDirectory("open-kindle-rss-quartz-runtime-")
                .resolve("instance-token");
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static EmbeddedPostgres startPostgres() {
        try {
            return EmbeddedPostgres.builder().setRegisterShutdownHook(true).start();
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    @Autowired
    private Scheduler scheduler;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void registersDurableJobAndTriggerInQuartzSchema() throws Exception {
        JobKey jobKey = JobKey.jobKey(
            PollingScheduleConfiguration.JOB_NAME, PollingScheduleConfiguration.JOB_GROUP);
        TriggerKey triggerKey = TriggerKey.triggerKey(
            PollingScheduleConfiguration.TRIGGER_NAME, PollingScheduleConfiguration.JOB_GROUP);

        assertThat(scheduler.checkExists(jobKey)).isTrue();
        assertThat(scheduler.checkExists(triggerKey)).isTrue();

        Map<String, Object> jobRow = jdbcTemplate.queryForMap(
            "SELECT job_class_name, is_durable FROM quartz.qrtz_job_details "
                + "WHERE job_name = ? AND job_group = ?",
            PollingScheduleConfiguration.JOB_NAME,
            PollingScheduleConfiguration.JOB_GROUP);
        assertThat(jobRow)
            .containsEntry("job_class_name",
                "com.openkindlerss.ingestion.adapter.scheduler.SourcePollJob")
            .containsEntry("is_durable", true);

        Map<String, Object> triggerRow = jdbcTemplate.queryForMap(
            "SELECT trigger_state, trigger_type FROM quartz.qrtz_triggers "
                + "WHERE trigger_name = ? AND trigger_group = ?",
            PollingScheduleConfiguration.TRIGGER_NAME,
            PollingScheduleConfiguration.JOB_GROUP);
        assertThat(triggerRow.get("trigger_state")).isIn("WAITING", "NORMAL");
        assertThat(triggerRow.get("trigger_type")).isEqualTo("SIMPLE");

        // 默认 delivery.automation.enabled=false 时不登记自动投递计划作业/触发器。
        JobKey deliveryJobKey = JobKey.jobKey(
            DeliveryScheduleConfiguration.JOB_NAME, DeliveryScheduleConfiguration.JOB_GROUP);
        TriggerKey deliveryTriggerKey = TriggerKey.triggerKey(
            DeliveryScheduleConfiguration.TRIGGER_NAME, DeliveryScheduleConfiguration.JOB_GROUP);
        assertThat(scheduler.checkExists(deliveryJobKey)).isFalse();
        assertThat(scheduler.checkExists(deliveryTriggerKey)).isFalse();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM quartz.qrtz_job_details WHERE job_name = ?",
            Integer.class,
            DeliveryScheduleConfiguration.JOB_NAME)).isZero();

        // 恢复作业默认登记为持久 Quartz 作业与固定间隔触发器，misfire 使用下一次继续扫描语义。
        JobKey recoveryJobKey = JobKey.jobKey(
            RecoveryScheduleConfiguration.JOB_NAME, RecoveryScheduleConfiguration.JOB_GROUP);
        TriggerKey recoveryTriggerKey = TriggerKey.triggerKey(
            RecoveryScheduleConfiguration.TRIGGER_NAME, RecoveryScheduleConfiguration.JOB_GROUP);
        assertThat(scheduler.checkExists(recoveryJobKey)).isTrue();
        assertThat(scheduler.checkExists(recoveryTriggerKey)).isTrue();
        Map<String, Object> recoveryJobRow = jdbcTemplate.queryForMap(
            "SELECT job_class_name, is_durable FROM quartz.qrtz_job_details "
                + "WHERE job_name = ? AND job_group = ?",
            RecoveryScheduleConfiguration.JOB_NAME,
            RecoveryScheduleConfiguration.JOB_GROUP);
        assertThat(recoveryJobRow)
            .containsEntry(
                "job_class_name",
                "com.openkindlerss.operations.adapter.scheduler.RecoveryJob")
            .containsEntry("is_durable", true);
        Map<String, Object> recoveryTriggerRow = jdbcTemplate.queryForMap(
            "SELECT trigger_state, trigger_type FROM quartz.qrtz_triggers "
                + "WHERE trigger_name = ? AND trigger_group = ?",
            RecoveryScheduleConfiguration.TRIGGER_NAME,
            RecoveryScheduleConfiguration.JOB_GROUP);
        assertThat(recoveryTriggerRow.get("trigger_state")).isIn("WAITING", "NORMAL");
        assertThat(recoveryTriggerRow.get("trigger_type")).isEqualTo("SIMPLE");
        Map<String, Object> recoverySimpleRow = jdbcTemplate.queryForMap(
            "SELECT repeat_count, repeat_interval FROM quartz.qrtz_simple_triggers "
                + "WHERE trigger_name = ? AND trigger_group = ?",
            RecoveryScheduleConfiguration.TRIGGER_NAME,
            RecoveryScheduleConfiguration.JOB_GROUP);
        assertThat(((Number) recoverySimpleRow.get("repeat_count")).longValue()).isEqualTo(-1L);
        assertThat(((Number) recoverySimpleRow.get("repeat_interval")).longValue())
            .isEqualTo(300_000L);

        // 清理 dry-run 作业默认关闭，不登记持久化作业或触发器。
        JobKey cleanupJobKey = JobKey.jobKey(
            CleanupScheduleConfiguration.JOB_NAME, CleanupScheduleConfiguration.JOB_GROUP);
        TriggerKey cleanupTriggerKey = TriggerKey.triggerKey(
            CleanupScheduleConfiguration.TRIGGER_NAME, CleanupScheduleConfiguration.JOB_GROUP);
        assertThat(scheduler.checkExists(cleanupJobKey)).isFalse();
        assertThat(scheduler.checkExists(cleanupTriggerKey)).isFalse();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM quartz.qrtz_job_details WHERE job_name = ?",
            Integer.class,
            CleanupScheduleConfiguration.JOB_NAME)).isZero();
    }
}
