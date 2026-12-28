package com.openkindlerss.operations.adapter.scheduler;

import static org.assertj.core.api.Assertions.assertThat;

import com.openkindlerss.config.OperationsRecoveryProperties;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.quartz.JobDetail;
import org.quartz.SimpleTrigger;
import org.quartz.Trigger;
import org.quartz.TriggerKey;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * 周期性恢复 Quartz 注册条件单元测试。
 *
 * <p>验证默认启用时注册固定间隔的 {@code recovery-job}，显式关闭时不创建作业与触发器；
 * 真实 quartz schema 持久化与运行行为由集成测试验证。
 */
class RecoveryScheduleConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withUserConfiguration(RecoveryScheduleConfiguration.class);

    @Test
    void enabledByDefaultRegistersDurableJobAndFixedIntervalTrigger() {
        runner.withBean(OperationsRecoveryProperties.class, OperationsRecoveryProperties::new)
            .run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(JobDetail.class);
            assertThat(context).hasSingleBean(Trigger.class);

            JobDetail job = context.getBean(JobDetail.class);
            assertThat(job.getKey().getName()).isEqualTo(RecoveryScheduleConfiguration.JOB_NAME);
            assertThat(job.getKey().getGroup()).isEqualTo(RecoveryScheduleConfiguration.JOB_GROUP);
            assertThat(job.getJobClass()).isEqualTo(RecoveryJob.class);
            assertThat(job.isDurable()).isTrue();

            Trigger trigger = context.getBean(Trigger.class);
            assertThat(trigger.getKey()).isEqualTo(TriggerKey.triggerKey(
                RecoveryScheduleConfiguration.TRIGGER_NAME,
                RecoveryScheduleConfiguration.JOB_GROUP));
            assertThat(trigger.getJobKey()).isEqualTo(job.getKey());
            assertThat(trigger).isInstanceOf(SimpleTrigger.class);
            SimpleTrigger simple = (SimpleTrigger) trigger;
            assertThat(simple.getRepeatInterval()).isEqualTo(300_000L);
            assertThat(simple.getRepeatCount()).isEqualTo(-1);
            assertThat(simple.getMisfireInstruction())
                .isEqualTo(SimpleTrigger.MISFIRE_INSTRUCTION_RESCHEDULE_NEXT_WITH_REMAINING_COUNT);
        });
    }

    @Test
    void disabledRegistersNoJobOrTrigger() {
        runner.withBean(OperationsRecoveryProperties.class, OperationsRecoveryProperties::new)
            .withPropertyValues("operations.recovery.enabled=false")
            .run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(JobDetail.class);
            assertThat(context).doesNotHaveBean(Trigger.class);
        });
    }

    @Test
    void configuredIntervalAndDelayAreApplied() {
        runner
            .withBean(
                OperationsRecoveryProperties.class,
                () -> {
                    OperationsRecoveryProperties properties = new OperationsRecoveryProperties();
                    properties.setScheduleInterval(Duration.ofMinutes(2));
                    properties.setInitialDelay(Duration.ofSeconds(15));
                    return properties;
                })
            .run(context -> {
                assertThat(context).hasNotFailed();
                SimpleTrigger trigger = context.getBean(SimpleTrigger.class);
                assertThat(trigger.getRepeatInterval()).isEqualTo(120_000L);
                assertThat(trigger.getStartTime()).isNotNull();
            });
    }
}
