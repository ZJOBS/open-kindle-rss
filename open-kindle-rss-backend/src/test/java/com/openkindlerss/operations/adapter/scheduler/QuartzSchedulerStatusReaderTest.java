package com.openkindlerss.operations.adapter.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.openkindlerss.operations.application.SchedulerStatus;

import java.time.Instant;
import java.util.Date;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.Trigger;
import org.quartz.TriggerKey;

/**
 * Quartz 调度器状态读取适配器单元测试（mock 调度器，不启动真实 Quartz）。
 */
class QuartzSchedulerStatusReaderTest {

    @Test
    void summarizesRunningStateJobTriggerCountsAndEarliestNextFire() throws Exception {
        Scheduler scheduler = mock(Scheduler.class);
        when(scheduler.isStarted()).thenReturn(true);
        when(scheduler.isShutdown()).thenReturn(false);
        when(scheduler.isInStandbyMode()).thenReturn(false);
        when(scheduler.getJobKeys(any())).thenReturn(Set.of(
            new JobKey("recovery-job", "operations"),
            new JobKey("cleanup-job", "operations")));
        TriggerKey firstKey = new TriggerKey("recovery-trigger", "operations");
        TriggerKey secondKey = new TriggerKey("cleanup-trigger", "operations");
        when(scheduler.getTriggerKeys(any())).thenReturn(Set.of(firstKey, secondKey));
        Trigger first = mock(Trigger.class);
        Trigger second = mock(Trigger.class);
        Instant earliest = Instant.parse("2026-12-28T12:00:00Z");
        when(first.getNextFireTime()).thenReturn(Date.from(earliest.plusSeconds(120)));
        when(second.getNextFireTime()).thenReturn(Date.from(earliest));
        when(scheduler.getTrigger(firstKey)).thenReturn(first);
        when(scheduler.getTrigger(secondKey)).thenReturn(second);

        SchedulerStatus status = new QuartzSchedulerStatusReader(scheduler).readStatus();

        assertThat(status).isEqualTo(new SchedulerStatus(true, 2, 2, earliest));
    }

    @Test
    void standbyOrFailureDegradesSafelyWithoutLeakingMessage() throws Exception {
        Scheduler standby = mock(Scheduler.class);
        when(standby.isStarted()).thenReturn(true);
        when(standby.isShutdown()).thenReturn(false);
        when(standby.isInStandbyMode()).thenReturn(true);
        when(standby.getJobKeys(any())).thenReturn(Set.of());
        when(standby.getTriggerKeys(any())).thenReturn(Set.of());

        assertThat(new QuartzSchedulerStatusReader(standby).readStatus())
            .isEqualTo(new SchedulerStatus(false, 0, 0, null));

        Scheduler failing = mock(Scheduler.class);
        when(failing.isStarted()).thenThrow(new SchedulerException("sensitive internal detail"));
        assertThat(new QuartzSchedulerStatusReader(failing).readStatus())
            .isEqualTo(new SchedulerStatus(false, 0, 0, null));

        assertThat(new QuartzSchedulerStatusReader(null).readStatus())
            .isEqualTo(new SchedulerStatus(false, 0, 0, null));
    }
}
