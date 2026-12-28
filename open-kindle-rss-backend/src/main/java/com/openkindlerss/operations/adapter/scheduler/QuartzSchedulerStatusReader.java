package com.openkindlerss.operations.adapter.scheduler;

import com.openkindlerss.operations.application.SchedulerStatus;
import com.openkindlerss.operations.application.SchedulerStatusReader;

import java.time.Instant;
import java.util.Date;
import java.util.Set;

import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.Trigger;
import org.quartz.TriggerKey;
import org.quartz.impl.matchers.GroupMatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Quartz 调度器状态读取适配器。
 *
 * <p>仅查询运行时状态、已注册作业/触发器数量与最早下一触发时间；查询异常被隔离并降级为
 * {@code running=false} 与零计数，日志只记录异常类名，不输出作业数据或配置值。
 *
 * @author zhangjie
 */
@Component
public class QuartzSchedulerStatusReader implements SchedulerStatusReader {

    private static final Logger log = LoggerFactory.getLogger(QuartzSchedulerStatusReader.class);

    private final Scheduler scheduler;

    public QuartzSchedulerStatusReader(Scheduler scheduler) {
        this.scheduler = scheduler;
    }

    @Override
    public SchedulerStatus readStatus() {
        boolean running;
        try {
            running = scheduler != null
                && scheduler.isStarted()
                && !scheduler.isShutdown()
                && !scheduler.isInStandbyMode();
        } catch (SchedulerException | RuntimeException exception) {
            log.warn(
                "Scheduler status read failed stage=running errorType={}",
                exception.getClass().getName());
            return new SchedulerStatus(false, 0, 0, null);
        }
        if (scheduler == null) {
            return new SchedulerStatus(false, 0, 0, null);
        }
        try {
            Set<org.quartz.JobKey> jobKeys = scheduler.getJobKeys(GroupMatcher.anyJobGroup());
            Set<TriggerKey> triggerKeys = scheduler.getTriggerKeys(GroupMatcher.anyTriggerGroup());
            Instant earliestNextFireAt = null;
            for (TriggerKey triggerKey : triggerKeys) {
                Trigger trigger = scheduler.getTrigger(triggerKey);
                if (trigger == null) {
                    continue;
                }
                Date nextFireTime = trigger.getNextFireTime();
                if (nextFireTime == null) {
                    continue;
                }
                Instant candidate = nextFireTime.toInstant();
                if (earliestNextFireAt == null || candidate.isBefore(earliestNextFireAt)) {
                    earliestNextFireAt = candidate;
                }
            }
            return new SchedulerStatus(
                running,
                jobKeys == null ? 0 : jobKeys.size(),
                triggerKeys == null ? 0 : triggerKeys.size(),
                earliestNextFireAt);
        } catch (SchedulerException | RuntimeException exception) {
            log.warn(
                "Scheduler status read failed stage=counts errorType={}",
                exception.getClass().getName());
            return new SchedulerStatus(running, 0, 0, null);
        }
    }
}
