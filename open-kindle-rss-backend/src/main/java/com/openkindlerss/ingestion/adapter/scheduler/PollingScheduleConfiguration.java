package com.openkindlerss.ingestion.adapter.scheduler;

import com.openkindlerss.config.PollingProperties;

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
 * 轮询 Quartz 作业与触发器注册。
 *
 * <p>由 {@code polling.enabled} 控制是否登记自动任务；关闭时仍可调用手动刷新端点。
 * 触发器按固定间隔运行，单次任务内部按 {@code polling.batch-size} 限制领取数量。
 *
 * @author zhangjie
 */
@Configuration
@ConditionalOnProperty(prefix = "polling", name = "enabled", havingValue = "true", matchIfMissing = true)
public class PollingScheduleConfiguration {

    public static final String JOB_NAME = "source-poll-job";
    public static final String JOB_GROUP = "ingestion";
    public static final String TRIGGER_NAME = "source-poll-trigger";

    /**
     * 持久化轮询作业详情，重启后由 Quartz JDBC JobStore 恢复。
     */
    @Bean
    JobDetail sourcePollJobDetail() {
        return JobBuilder.newJob(SourcePollJob.class)
            .withIdentity(JOB_NAME, JOB_GROUP)
            .withDescription("按租约轮询到期 Feed 源并幂等写入条目")
            .storeDurably()
            .build();
    }

    /**
     * 固定间隔触发轮询作业；首次触发延后初始延迟，避免启动洪峰。
     */
    @Bean
    Trigger sourcePollTrigger(JobDetail sourcePollJobDetail, PollingProperties properties) {
        Instant start = Instant.now().plus(properties.getInitialDelay());
        return TriggerBuilder.newTrigger()
            .forJob(sourcePollJobDetail)
            .withIdentity(TRIGGER_NAME, JOB_GROUP)
            .startAt(Date.from(start))
            .withSchedule(SimpleScheduleBuilder.simpleSchedule()
                .withIntervalInMilliseconds(properties.getScheduleInterval().toMillis())
                .repeatForever()
                .withMisfireHandlingInstructionNextWithRemainingCount())
            .build();
    }
}
