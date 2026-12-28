package com.openkindlerss.delivery;

import static org.assertj.core.api.Assertions.assertThat;

import com.openkindlerss.delivery.adapter.scheduler.DeliveryScheduleConfiguration;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
 * 显式启用自动投递时的 Quartz JDBC 持久化调度集成测试。
 *
 * <p>使用独立嵌入式 PostgreSQL 实例，避免默认关闭自动投递的其他集成测试上下文互相影响。
 */
@SpringBootTest
class DeliveryQuartzSchedulingIntegrationTest {

    private static final EmbeddedPostgres POSTGRES = startPostgres();
    private static final Path MARKER_FILE = createMarkerFile();
    private static final Path ARTIFACT_DIRECTORY = createArtifactDirectory();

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

    private static Path createArtifactDirectory() {
        try {
            return Files.createTempDirectory("open-kindle-rss-delivery-quartz-test-epubs-");
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add(
            "spring.datasource.url",
            () -> POSTGRES.getJdbcUrl("postgres", "postgres"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "");
        registry.add("delivery.artifact-directory", () -> ARTIFACT_DIRECTORY.toString());
        registry.add("delivery.safety.instance-marker-file", () -> MARKER_FILE.toString());
        registry.add("polling.enabled", () -> "false");
        registry.add("content.fetch.enabled", () -> "false");
        registry.add("delivery.automation.enabled", () -> "true");
        registry.add("delivery.automation.auto-send-enabled", () -> "false");
        registry.add("delivery.automation.schedule-interval", () -> "1h");
        registry.add("delivery.automation.initial-delay", () -> "1h");
    }

    @Autowired
    private Scheduler scheduler;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void registersDurableDeliveryPlanJobAndTriggerInQuartzSchema() throws Exception {
        JobKey jobKey = JobKey.jobKey(
            DeliveryScheduleConfiguration.JOB_NAME, DeliveryScheduleConfiguration.JOB_GROUP);
        TriggerKey triggerKey = TriggerKey.triggerKey(
            DeliveryScheduleConfiguration.TRIGGER_NAME, DeliveryScheduleConfiguration.JOB_GROUP);

        assertThat(scheduler.checkExists(jobKey)).isTrue();
        assertThat(scheduler.checkExists(triggerKey)).isTrue();

        Map<String, Object> jobRow = jdbcTemplate.queryForMap(
            "SELECT job_class_name, is_durable FROM quartz.qrtz_job_details "
                + "WHERE job_name = ? AND job_group = ?",
            DeliveryScheduleConfiguration.JOB_NAME,
            DeliveryScheduleConfiguration.JOB_GROUP);
        assertThat(jobRow)
            .containsEntry(
                "job_class_name",
                "com.openkindlerss.delivery.adapter.scheduler.DeliveryPlanJob")
            .containsEntry("is_durable", true);

        Map<String, Object> triggerRow = jdbcTemplate.queryForMap(
            "SELECT trigger_state, trigger_type FROM quartz.qrtz_triggers "
                + "WHERE trigger_name = ? AND trigger_group = ?",
            DeliveryScheduleConfiguration.TRIGGER_NAME,
            DeliveryScheduleConfiguration.JOB_GROUP);
        assertThat(triggerRow.get("trigger_state")).isIn("WAITING", "NORMAL");
        assertThat(triggerRow.get("trigger_type")).isEqualTo("SIMPLE");

        Map<String, Object> simpleRow = jdbcTemplate.queryForMap(
            "SELECT repeat_count, repeat_interval FROM quartz.qrtz_simple_triggers "
                + "WHERE trigger_name = ? AND trigger_group = ?",
            DeliveryScheduleConfiguration.TRIGGER_NAME,
            DeliveryScheduleConfiguration.JOB_GROUP);
        assertThat(((Number) simpleRow.get("repeat_count")).longValue()).isEqualTo(-1L);
        assertThat(((Number) simpleRow.get("repeat_interval")).longValue())
            .isEqualTo(3_600_000L);
    }
}
