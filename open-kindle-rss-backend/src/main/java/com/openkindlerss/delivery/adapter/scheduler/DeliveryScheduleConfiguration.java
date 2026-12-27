package com.openkindlerss.delivery.adapter.scheduler;

import com.openkindlerss.config.DeliveryAutomationProperties;

import java.time.Instant;
import java.util.Date;

import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 自动投递计划 Quartz 作业与触发器注册。
 *
 * <p>仅当显式配置 {@code delivery.automation.enabled=true} 时登记持久化任务；关闭时不登记，
 * 手动投递端点与已存在批次不受影响。触发器按固定间隔扫描到期计划游标；Quartz misfire 使用
 * {@code NEXT_WITH_REMAINING_COUNT}，由下一次触发继续按持久游标补处理原计划窗口，不会跳过或
 * 把窗口改成当前日。
 *
 * @author zhangjie
 */
@Configuration
@ConditionalOnProperty(
    prefix = "delivery.automation", name = "enabled", havingValue = "true")
public class DeliveryScheduleConfiguration {

    public static final String JOB_NAME = "delivery-plan-job";
    public static final String JOB_GROUP = "delivery";
    public static final String TRIGGER_NAME = "delivery-plan-trigger";

    /**
     * 持久化自动投递计划作业详情，重启后由 Quartz JDBC JobStore 恢复。
     */
    @Bean
    JobDetail deliveryPlanJobDetail() {
        return JobBuilder.newJob(DeliveryPlanJob.class)
            .withIdentity(JOB_NAME, JOB_GROUP)
            .withDescription("按持久化计划窗口游标自动登记、构建并可选发送投递批次")
            .storeDurably()
            .build();
    }

    /**
     * 固定间隔触发自动投递计划作业；首次触发延后初始延迟，避免启动洪峰。
     */
    @Bean
    Trigger deliveryPlanTrigger(
        JobDetail deliveryPlanJobDetail, DeliveryAutomationProperties properties) {
        Instant start = Instant.now().plus(properties.getInitialDelay());
        return TriggerBuilder.newTrigger()
            .forJob(deliveryPlanJobDetail)
            .withIdentity(TRIGGER_NAME, JOB_GROUP)
            .startAt(Date.from(start))
            .withSchedule(SimpleScheduleBuilder.simpleSchedule()
                .withIntervalInMilliseconds(properties.getScheduleInterval().toMillis())
                .repeatForever()
                .withMisfireHandlingInstructionNextWithRemainingCount())
            .build();
    }
}
