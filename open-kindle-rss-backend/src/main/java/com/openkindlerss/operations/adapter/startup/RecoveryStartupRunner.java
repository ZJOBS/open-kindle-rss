package com.openkindlerss.operations.adapter.startup;

import com.openkindlerss.delivery.application.DeliverySafetyService;
import com.openkindlerss.operations.application.RecoveryReport;
import com.openkindlerss.operations.application.RecoveryService;

import java.time.Clock;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 应用启动恢复入口：先核对实例运行标记并处理疑似备份恢复暂停，再执行一次恢复扫描。
 *
 * <p>该入口在 Spring 上下文就绪后立即运行，不等待 Quartz 首次触发；即使
 * {@code operations.recovery.enabled=false} 也会执行一次启动恢复报告。恢复过程不抓取外网、
 * 不发送邮件、不自动重发 {@code UNCERTAIN} 批次；异常只记录类型并隔离，避免阻断就绪端点。
 *
 * @author zhangjie
 */
@Component
public class RecoveryStartupRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RecoveryStartupRunner.class);

    private final DeliverySafetyService safetyService;
    private final RecoveryService recoveryService;
    private final Clock clock;

    public RecoveryStartupRunner(
        DeliverySafetyService safetyService, RecoveryService recoveryService, Clock clock) {
        this.safetyService = safetyService;
        this.recoveryService = recoveryService;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        Instant now = clock.instant();
        try {
            DeliverySafetyService.InstanceMarkerOutcome markerOutcome =
                safetyService.verifyInstanceMarker();
            log.info(
                "Delivery safety startup check markerOutcome={} autoDeliveryPaused={}",
                markerOutcome,
                safetyService.isAutomationPaused());
        } catch (RuntimeException exception) {
            log.warn(
                "Delivery safety startup marker check failed errorType={}",
                exception.getClass().getName());
        }
        try {
            RecoveryReport report = recoveryService.run(now);
            log.info(
                "Recovery startup scan completed stalePollLeases={} staleContentLeases={} "
                    + "staleBuildLeases={} staleSendingLeases={} reconciledSendingBatches={} "
                    + "failures={}",
                report.stalePollLeases(),
                report.staleContentLeases(),
                report.staleBuildLeases(),
                report.staleSendingLeases(),
                report.reconciledSendingBatches(),
                report.failures());
        } catch (RuntimeException exception) {
            log.warn(
                "Recovery startup scan failed errorType={}",
                exception.getClass().getName());
        }
    }
}
