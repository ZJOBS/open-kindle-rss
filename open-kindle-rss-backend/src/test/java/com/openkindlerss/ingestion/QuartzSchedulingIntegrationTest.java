package com.openkindlerss.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import com.openkindlerss.delivery.adapter.scheduler.DeliveryScheduleConfiguration;
import com.openkindlerss.ingestion.adapter.scheduler.PollingScheduleConfiguration;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

import java.io.IOException;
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

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add(
            "spring.datasource.url",
            () -> POSTGRES.getJdbcUrl("postgres", "postgres"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "");
        registry.add("polling.enabled", () -> "true");
        registry.add("polling.initial-delay", () -> "1h");
        registry.add("polling.schedule-interval", () -> "1h");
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
    }
}
