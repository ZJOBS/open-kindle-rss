package com.openkindlerss.operations.adapter.scheduler;

import static org.assertj.core.api.Assertions.assertThat;

import com.openkindlerss.config.OperationsCleanupProperties;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.quartz.JobDetail;
import org.quartz.SimpleTrigger;
import org.quartz.Trigger;
import org.quartz.TriggerKey;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * 周期清理 dry-run Quartz 注册条件单元测试。
 *
 * <p>验证默认关闭时不创建任何持久化作业/触发器 Bean，显式启用时才注册固定间隔的
 * {@code cleanup-job}；真实 quartz schema 持久化由集成测试在独立 PostgreSQL 实例上验证。
 */
class CleanupScheduleConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withUserConfiguration(CleanupScheduleConfiguration.class);

    @Test
    void disabledByDefaultRegistersNoJobOrTrigger() {
        runner.withBean(OperationsCleanupProperties.class, OperationsCleanupProperties::new)
            .run(context -> {
                assertThat(context).hasNotFailed();
                assertThat(context).doesNotHaveBean(JobDetail.class);
                assertThat(context).doesNotHaveBean(Trigger.class);
            });
        runner.withBean(OperationsCleanupProperties.class, OperationsCleanupProperties::new)
            .withPropertyValues("operations.cleanup.enabled=false")
            .run(context -> {
                assertThat(context).hasNotFailed();
                assertThat(context).doesNotHaveBean(JobDetail.class);
                assertThat(context).doesNotHaveBean(Trigger.class);
            });
    }

    @Test
    void enabledRegistersDurableDryRunJobAndFixedIntervalTrigger() {
        runner
            .withPropertyValues("operations.cleanup.enabled=true")
            .withBean(
                OperationsCleanupProperties.class,
                () -> {
                    OperationsCleanupProperties properties = new OperationsCleanupProperties();
                    properties.setEnabled(true);
                    properties.setScheduleInterval(Duration.ofHours(6));
                    properties.setInitialDelay(Duration.ofSeconds(15));
                    return properties;
                })
            .run(context -> {
                assertThat(context).hasNotFailed();
                assertThat(context).hasSingleBean(JobDetail.class);
                assertThat(context).hasSingleBean(Trigger.class);

                JobDetail job = context.getBean(JobDetail.class);
                assertThat(job.getKey().getName()).isEqualTo(CleanupScheduleConfiguration.JOB_NAME);
                assertThat(job.getKey().getGroup()).isEqualTo(CleanupScheduleConfiguration.JOB_GROUP);
                assertThat(job.getJobClass()).isEqualTo(CleanupJob.class);
                assertThat(job.isDurable()).isTrue();
                assertThat(job.getJobDataMap()).isEmpty();

                Trigger trigger = context.getBean(Trigger.class);
                assertThat(trigger.getKey()).isEqualTo(TriggerKey.triggerKey(
                    CleanupScheduleConfiguration.TRIGGER_NAME,
                    CleanupScheduleConfiguration.JOB_GROUP));
                assertThat(trigger.getJobKey()).isEqualTo(job.getKey());
                assertThat(trigger).isInstanceOf(SimpleTrigger.class);
                SimpleTrigger simple = (SimpleTrigger) trigger;
                assertThat(simple.getRepeatInterval()).isEqualTo(21_600_000L);
                assertThat(simple.getRepeatCount()).isEqualTo(-1);
                assertThat(simple.getMisfireInstruction())
                    .isEqualTo(SimpleTrigger.MISFIRE_INSTRUCTION_RESCHEDULE_NEXT_WITH_REMAINING_COUNT);
            });
    }
}
