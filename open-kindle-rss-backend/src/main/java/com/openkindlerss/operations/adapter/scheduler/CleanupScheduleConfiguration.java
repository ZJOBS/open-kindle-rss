package com.openkindlerss.operations.adapter.scheduler;

import com.openkindlerss.config.OperationsCleanupProperties;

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
 * 周期清理 dry-run Quartz 作业与触发器注册。
 *
 * <p>仅当 {@code operations.cleanup.enabled=true} 时注册，默认关闭。即使启用，该作业也只执行
 * dry-run 统计并写入审计记录，不删除任何数据；显式清理仍通过受保护运维 API 人工确认触发。
 * misfire 使用 {@code NEXT_WITH_REMAINING_COUNT}，由下一次触发继续统计。
 *
 * @author zhangjie
 */
@Configuration
@ConditionalOnProperty(
    prefix = "operations.cleanup", name = "enabled", havingValue = "true")
public class CleanupScheduleConfiguration {

    public static final String JOB_NAME = "cleanup-job";
    public static final String JOB_GROUP = "operations";
    public static final String TRIGGER_NAME = "cleanup-trigger";

    /**
     * 持久化清理 dry-run 作业详情，重启后由 Quartz JDBC JobStore 恢复。
     */
    @Bean
    JobDetail cleanupJobDetail() {
        return JobBuilder.newJob(CleanupJob.class)
            .withIdentity(JOB_NAME, JOB_GROUP)
            .withDescription("按保留期统计并审计可清理候选（仅 dry-run，不删除数据）")
            .storeDurably()
            .build();
    }

    /**
     * 固定间隔触发清理 dry-run 作业；首次触发延后初始延迟。
     */
    @Bean
    Trigger cleanupTrigger(
        JobDetail cleanupJobDetail, OperationsCleanupProperties properties) {
        Instant start = Instant.now().plus(properties.getInitialDelay());
        return TriggerBuilder.newTrigger()
            .forJob(cleanupJobDetail)
            .withIdentity(TRIGGER_NAME, JOB_GROUP)
            .startAt(Date.from(start))
            .withSchedule(SimpleScheduleBuilder.simpleSchedule()
                .withIntervalInMilliseconds(properties.getScheduleInterval().toMillis())
                .repeatForever()
                .withMisfireHandlingInstructionNextWithRemainingCount())
            .build();
    }
}
