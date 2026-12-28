package com.openkindlerss.operations;

import static org.assertj.core.api.Assertions.assertThat;

import com.openkindlerss.operations.adapter.scheduler.CleanupScheduleConfiguration;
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
 * 显式启用清理 dry-run 时的 Quartz JDBC 持久化调度集成测试。
 *
 * <p>使用独立嵌入式 PostgreSQL 实例，验证启用后注册持久化的 {@code cleanup-job} 与固定间隔
 * 触发器；作业仅调用 dry-run 统计，破坏性清理仍须由受保护 API 人工确认触发。
 */
@SpringBootTest
class CleanupQuartzSchedulingIntegrationTest {

    private static final EmbeddedPostgres POSTGRES = startPostgres();
    private static final Path MARKER_FILE = createMarkerFile();

    private static Path createMarkerFile() {
        try {
            return Files.createTempDirectory("open-kindle-rss-cleanup-quartz-runtime-")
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

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add(
            "spring.datasource.url",
            () -> POSTGRES.getJdbcUrl("postgres", "postgres"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "");
        registry.add("delivery.safety.instance-marker-file", () -> MARKER_FILE.toString());
        registry.add("polling.enabled", () -> "false");
        registry.add("content.fetch.enabled", () -> "false");
        registry.add("operations.recovery.enabled", () -> "false");
        registry.add("operations.cleanup.enabled", () -> "true");
        registry.add("operations.cleanup.schedule-interval", () -> "6h");
        registry.add("operations.cleanup.initial-delay", () -> "1h");
    }

    @Autowired
    private Scheduler scheduler;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void registersDurableCleanupDryRunJobAndTriggerInQuartzSchema() throws Exception {
        JobKey jobKey = JobKey.jobKey(
            CleanupScheduleConfiguration.JOB_NAME, CleanupScheduleConfiguration.JOB_GROUP);
        TriggerKey triggerKey = TriggerKey.triggerKey(
            CleanupScheduleConfiguration.TRIGGER_NAME, CleanupScheduleConfiguration.JOB_GROUP);

        assertThat(scheduler.checkExists(jobKey)).isTrue();
        assertThat(scheduler.checkExists(triggerKey)).isTrue();

        Map<String, Object> jobRow = jdbcTemplate.queryForMap(
            "SELECT job_class_name, is_durable FROM quartz.qrtz_job_details "
                + "WHERE job_name = ? AND job_group = ?",
            CleanupScheduleConfiguration.JOB_NAME,
            CleanupScheduleConfiguration.JOB_GROUP);
        assertThat(jobRow)
            .containsEntry(
                "job_class_name",
                "com.openkindlerss.operations.adapter.scheduler.CleanupJob")
            .containsEntry("is_durable", true);

        Map<String, Object> triggerRow = jdbcTemplate.queryForMap(
            "SELECT trigger_state, trigger_type FROM quartz.qrtz_triggers "
                + "WHERE trigger_name = ? AND trigger_group = ?",
            CleanupScheduleConfiguration.TRIGGER_NAME,
            CleanupScheduleConfiguration.JOB_GROUP);
        assertThat(triggerRow.get("trigger_state")).isIn("WAITING", "NORMAL");
        assertThat(triggerRow.get("trigger_type")).isEqualTo("SIMPLE");

        Map<String, Object> simpleRow = jdbcTemplate.queryForMap(
            "SELECT repeat_count, repeat_interval FROM quartz.qrtz_simple_triggers "
                + "WHERE trigger_name = ? AND trigger_group = ?",
            CleanupScheduleConfiguration.TRIGGER_NAME,
            CleanupScheduleConfiguration.JOB_GROUP);
        assertThat(((Number) simpleRow.get("repeat_count")).longValue()).isEqualTo(-1L);
        assertThat(((Number) simpleRow.get("repeat_interval")).longValue())
            .isEqualTo(21_600_000L);
    }
}
