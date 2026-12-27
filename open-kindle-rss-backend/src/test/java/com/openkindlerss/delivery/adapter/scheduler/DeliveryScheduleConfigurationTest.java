package com.openkindlerss.delivery.adapter.scheduler;

import static org.assertj.core.api.Assertions.assertThat;

import com.openkindlerss.config.DeliveryAutomationProperties;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.quartz.JobDetail;
import org.quartz.SimpleTrigger;
import org.quartz.Trigger;
import org.quartz.TriggerKey;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * 自动投递计划 Quartz 注册条件单元测试。
 *
 * <p>验证默认关闭时不创建任何持久化作业/触发器 Bean，显式启用时才注册固定间隔的
 * {@code delivery-plan-job}；真实 quartz schema 持久化由集成测试在独立 PostgreSQL 实例上验证。
 */
class DeliveryScheduleConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withUserConfiguration(DeliveryScheduleConfiguration.class);

    @Test
    void disabledByDefaultRegistersNoJobOrTrigger() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(JobDetail.class);
            assertThat(context).doesNotHaveBean(Trigger.class);
        });
        runner.withPropertyValues("delivery.automation.enabled=false").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(JobDetail.class);
            assertThat(context).doesNotHaveBean(Trigger.class);
        });
    }

    @Test
    void enabledRegistersDurableJobAndFixedIntervalTrigger() {
        runner
            .withPropertyValues("delivery.automation.enabled=true")
            .withBean(
                DeliveryAutomationProperties.class,
                () -> {
                    DeliveryAutomationProperties properties = new DeliveryAutomationProperties();
                    properties.setEnabled(true);
                    properties.setScheduleInterval(Duration.ofMinutes(5));
                    properties.setInitialDelay(Duration.ofSeconds(15));
                    return properties;
                })
            .run(context -> {
                assertThat(context).hasNotFailed();
                assertThat(context).hasSingleBean(JobDetail.class);
                assertThat(context).hasSingleBean(Trigger.class);

                JobDetail job = context.getBean(JobDetail.class);
                assertThat(job.getKey().getName()).isEqualTo(DeliveryScheduleConfiguration.JOB_NAME);
                assertThat(job.getKey().getGroup()).isEqualTo(DeliveryScheduleConfiguration.JOB_GROUP);
                assertThat(job.getJobClass()).isEqualTo(DeliveryPlanJob.class);
                assertThat(job.isDurable()).isTrue();
                assertThat(job.getJobDataMap()).isEmpty();

                Trigger trigger = context.getBean(Trigger.class);
                assertThat(trigger.getKey()).isEqualTo(TriggerKey.triggerKey(
                    DeliveryScheduleConfiguration.TRIGGER_NAME,
                    DeliveryScheduleConfiguration.JOB_GROUP));
                assertThat(trigger.getJobKey()).isEqualTo(job.getKey());
                assertThat(trigger).isInstanceOf(SimpleTrigger.class);
                SimpleTrigger simple = (SimpleTrigger) trigger;
                assertThat(simple.getRepeatInterval()).isEqualTo(300_000L);
                assertThat(simple.getRepeatCount()).isEqualTo(-1);
                assertThat(simple.getMisfireInstruction())
                    .isEqualTo(SimpleTrigger.MISFIRE_INSTRUCTION_RESCHEDULE_NEXT_WITH_REMAINING_COUNT);
            });
    }
}
