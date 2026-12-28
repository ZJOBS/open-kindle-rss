package com.openkindlerss.operations.adapter.scheduler;

import com.openkindlerss.config.OperationsRecoveryProperties;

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
 * 周期恢复 Quartz 作业与触发器注册。
 *
 * <p>由 {@code operations.recovery.enabled} 控制（默认启用）；关闭时仍保留应用启动时的实例标记
 * 核对与一次恢复扫描报告，手动恢复扫描端点也不受影响。misfire 使用
 * {@code NEXT_WITH_REMAINING_COUNT}，由下一次触发继续扫描。
 *
 * @author zhangjie
 */
@Configuration
@ConditionalOnProperty(
    prefix = "operations.recovery", name = "enabled", havingValue = "true", matchIfMissing = true)
public class RecoveryScheduleConfiguration {

    public static final String JOB_NAME = "recovery-job";
    public static final String JOB_GROUP = "operations";
    public static final String TRIGGER_NAME = "recovery-trigger";

    /**
     * 持久化恢复作业详情，重启后由 Quartz JDBC JobStore 恢复。
     */
    @Bean
    JobDetail recoveryJobDetail() {
        return JobBuilder.newJob(RecoveryJob.class)
            .withIdentity(JOB_NAME, JOB_GROUP)
            .withDescription("扫描过期租约并保守核对过期发送批次为 UNCERTAIN")
            .storeDurably()
            .build();
    }

    /**
     * 固定间隔触发恢复作业；首次触发延后初始延迟，避免启动阶段与恢复扫描重复产生洪峰。
     */
    @Bean
    Trigger recoveryTrigger(
        JobDetail recoveryJobDetail, OperationsRecoveryProperties properties) {
        Instant start = Instant.now().plus(properties.getInitialDelay());
        return TriggerBuilder.newTrigger()
            .forJob(recoveryJobDetail)
            .withIdentity(TRIGGER_NAME, JOB_GROUP)
            .startAt(Date.from(start))
            .withSchedule(SimpleScheduleBuilder.simpleSchedule()
                .withIntervalInMilliseconds(properties.getScheduleInterval().toMillis())
                .repeatForever()
                .withMisfireHandlingInstructionNextWithRemainingCount())
            .build();
    }
}
