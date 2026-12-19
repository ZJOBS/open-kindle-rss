package com.openkindlerss.content.adapter.scheduler;

import com.openkindlerss.config.ContentFetchProperties;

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
 * 正文抓取 Quartz 作业与触发器注册。
 *
 * <p>由 {@code content.fetch.enabled} 控制是否登记自动任务；关闭时仍可调用手动重试端点。
 * 触发器按固定间隔运行，单次任务内部按 {@code content.fetch.batch-size} 限制领取数量。
 *
 * @author zhangjie
 */
@Configuration
@ConditionalOnProperty(
    prefix = "content.fetch", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ContentScheduleConfiguration {

    public static final String JOB_NAME = "article-fetch-job";
    public static final String JOB_GROUP = "content";
    public static final String TRIGGER_NAME = "article-fetch-trigger";

    /**
     * 持久化正文抓取作业详情，重启后由 Quartz JDBC JobStore 恢复。
     */
    @Bean
    JobDetail articleFetchJobDetail() {
        return JobBuilder.newJob(ArticleFetchJob.class)
            .withIdentity(JOB_NAME, JOB_GROUP)
            .withDescription("按租约抓取并净化待处理条目的正文")
            .storeDurably()
            .build();
    }

    /**
     * 固定间隔触发正文抓取作业；首次触发延后初始延迟，避免启动洪峰。
     */
    @Bean
    Trigger articleFetchTrigger(
        JobDetail articleFetchJobDetail, ContentFetchProperties properties) {
        Instant start = Instant.now().plus(properties.getInitialDelay());
        return TriggerBuilder.newTrigger()
            .forJob(articleFetchJobDetail)
            .withIdentity(TRIGGER_NAME, JOB_GROUP)
            .startAt(Date.from(start))
            .withSchedule(SimpleScheduleBuilder.simpleSchedule()
                .withIntervalInMilliseconds(properties.getScheduleInterval().toMillis())
                .repeatForever()
                .withMisfireHandlingInstructionNextWithRemainingCount())
            .build();
    }
}
