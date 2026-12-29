package com.openkindlerss.delivery.application;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.DeliveryAutomationProperties;
import com.openkindlerss.delivery.domain.DeliveryBatch;
import com.openkindlerss.delivery.domain.DeliveryPlan;
import com.openkindlerss.delivery.domain.DeliveryScheduleOutcome;
import com.openkindlerss.delivery.domain.DeliveryScheduleRun;
import com.openkindlerss.delivery.domain.DeliveryWindow;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 自动投递计划编排应用服务。
 *
 * <p>由 Quartz {@code DeliveryPlanJob} 调用，本身不直接抓取外网、生成 EPUB 或发送邮件：
 * <ol>
 *   <li>按计划持久化的下一待处理窗口游标查找到期计划；misfire 或关机补跑时仍按游标中的
 *       原计划窗口逐窗口处理，不把窗口改成当前日。</li>
 *   <li>每个窗口在同一事务内创建或命中既有自动批次、写入显式处理记录并推进游标；空窗口也记录
 *       {@code WINDOW_EMPTY} 后推进，避免静默丢失窗口决策。</li>
 *   <li>按有界批次自动构建 {@code PLANNED}/过期 {@code BUILDING} 批次；自动发送仅在显式
 *       配置 {@code delivery.automation.auto-send-enabled=true} 时对 {@code SCHEDULED/READY}
 *       批次尝试，结果交由既有发送状态机处理，不重发 {@code SENT}/{@code FAILED}/{@code UNCERTAIN}。</li>
 * </ol>
 *
 * <p>默认配置关闭自动计划与自动发送，且持久安全门控默认暂停；门控暂停时整轮自动调度（窗口扫描、
 * 自动构建与自动发送）均跳过，手动端点不受影响。只有显式恢复门控后才执行自动调度。所有用户数据
 * 访问通过用户 ID 隔离，日志不输出完整邮箱、正文、artifact 路径或 SMTP 凭据。
 *
 * @author zhangjie
 */
@Service
public class DeliveryAutomationService {

    private static final Logger log = LoggerFactory.getLogger(DeliveryAutomationService.class);

    // 日志仅输出限额与异常类名，不输出收件邮箱、正文或 artifact 路径。

    private final DeliveryAutomationProperties properties;
    private final DeliveryPlanStore plans;
    private final DeliveryBatchStore batches;
    private final DeliveryScheduleRunStore scheduleRuns;
    private final DeliverySafetyService safetyService;
    private final DeliveryBatchService batchService;
    private final DeliveryBatchBuildService buildService;
    private final DeliveryBatchSendService sendService;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public DeliveryAutomationService(
        DeliveryAutomationProperties properties,
        DeliveryPlanStore plans,
        DeliveryBatchStore batches,
        DeliveryScheduleRunStore scheduleRuns,
        DeliverySafetyService safetyService,
        DeliveryBatchService batchService,
        DeliveryBatchBuildService buildService,
        DeliveryBatchSendService sendService,
        PlatformTransactionManager transactionManager,
        Clock clock) {
        this.properties = properties;
        this.plans = plans;
        this.batches = batches;
        this.scheduleRuns = scheduleRuns;
        this.safetyService = safetyService;
        this.batchService = batchService;
        this.buildService = buildService;
        this.sendService = sendService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /**
     * 使用当前时钟运行一次自动调度；自动计划开关关闭时直接返回空结果。
     */
    public DeliveryAutomationRunResult runDue() {
        return run(clock.instant());
    }

    /**
     * 在指定时刻运行一次自动调度；供 Quartz 作业与确定性测试调用。
     *
     * @param now 本次调度扫描时刻（UTC）
     */
    public DeliveryAutomationRunResult run(Instant now) {
        if (now == null) {
            throw new IllegalArgumentException("now must not be null");
        }
        if (!properties.isEnabled()) {
            return DeliveryAutomationRunResult.none();
        }
        try {
            if (safetyService.isAutomationPaused()) {
                log.info(
                    "Delivery automation skipped reason={} paused={}",
                    "AUTO_DELIVERY_PAUSED",
                    true);
                return DeliveryAutomationRunResult.none();
            }
        } catch (RuntimeException exception) {
            log.warn(
                "Delivery automation safety gate check failed errorType={}",
                exception.getClass().getName());
            return new DeliveryAutomationRunResult(0, 0, 0, 0, 0, 0, 0, 1);
        }
        int initialized = 0;
        int processed = 0;
        int created = 0;
        int existing = 0;
        int empty = 0;
        int held = 0;
        int failures = 0;

        List<DeliveryPlan> duePlans;
        try {
            duePlans = plans.findDueSchedules(now, properties.getPlanBatchSize());
        } catch (RuntimeException exception) {
            failures++;
            log.warn(
                "Delivery automation schedule scan failed errorType={}",
                exception.getClass().getName());
            return new DeliveryAutomationRunResult(
                0, 0, 0, 0, 0, 0, 0, 0, failures);
        }

        for (DeliveryPlan candidate : duePlans) {
            try {
                PlanStep step = transactionTemplate.execute(
                    status -> processPlanWindow(candidate.userId(), now));
                if (step == null || step.kind() == PlanStepKind.SKIPPED) {
                    continue;
                }
                if (step.kind() == PlanStepKind.INITIALIZED) {
                    initialized++;
                    log.info(
                        "Delivery schedule initialized userId={} planVersion={} nextWindowStart={} "
                            + "nextWindowEnd={} initializedAt={}",
                        candidate.userId(),
                        step.planVersion(),
                        step.windowStart(),
                        step.windowEnd(),
                        now);
                    continue;
                }
                if (step.kind() == PlanStepKind.HELD) {
                    held++;
                    log.info(
                        "Delivery schedule backlog held userId={} planVersion={} windowStart={} "
                            + "windowEnd={} pendingWindows={} maxBacklogWindows={} "
                            + "decision=BACKLOG_HOLD",
                        candidate.userId(),
                        step.planVersion(),
                        step.windowStart(),
                        step.windowEnd(),
                        step.pendingWindows(),
                        properties.getMaxBacklogWindows());
                    continue;
                }
                processed++;
                switch (step.outcome()) {
                    case BATCH_CREATED -> created++;
                    case BATCH_EXISTING -> existing++;
                    case WINDOW_EMPTY -> empty++;
                }
                long lateSeconds = Math.max(0, Duration.between(step.windowEnd(), now).getSeconds());
                boolean recoveredAfterDelay =
                    Duration.between(step.windowEnd(), now)
                        .compareTo(properties.getScheduleInterval()) > 0;
                log.info(
                    "Delivery schedule window processed userId={} planVersion={} windowStart={} "
                        + "windowEnd={} scheduledFor={} actualStart={} lateSeconds={} "
                        + "misfireRecovery={} decision={} outcome={} batchId={}",
                    candidate.userId(),
                    step.planVersion(),
                    step.windowStart(),
                    step.windowEnd(),
                    step.windowEnd(),
                    now,
                    lateSeconds,
                    recoveredAfterDelay,
                    "PRESERVE_PLANNED_WINDOW",
                    step.outcome(),
                    step.batchId());
            } catch (RuntimeException exception) {
                failures++;
                log.warn(
                    "Delivery schedule window processing failed userId={} errorType={}",
                    candidate.userId(),
                    exception.getClass().getName());
            }
        }

        int buildAttempts = buildPass(now);
        int sendAttempts = 0;
        if (properties.isAutoSendEnabled()) {
            sendAttempts = autoSendPass();
        }

        DeliveryAutomationRunResult result = new DeliveryAutomationRunResult(
            initialized,
            processed,
            created,
            existing,
            empty,
            buildAttempts,
            sendAttempts,
            held,
            failures);
        if (initialized > 0 || processed > 0 || held > 0 || buildAttempts > 0 || sendAttempts > 0
            || failures > 0) {
            log.info(
                "Delivery automation run finished initialized={} processedWindows={} created={} "
                    + "existing={} empty={} heldBacklogPlans={} buildAttempts={} "
                    + "autoSendAttempts={} failures={}",
                initialized,
                processed,
                created,
                existing,
                empty,
                held,
                buildAttempts,
                sendAttempts,
                failures);
        }
        return result;
    }

    private PlanStep processPlanWindow(UUID userId, Instant now) {
        Optional<DeliveryPlan> maybePlan = plans.lockByUserId(userId);
        if (maybePlan.isEmpty() || !maybePlan.get().enabled()) {
            return PlanStep.skipped();
        }
        DeliveryPlan plan = maybePlan.get();
        ZoneId zone = ZoneId.of(plan.timezone());
        if (plan.nextWindowEnd() == null) {
            DeliveryWindow next = plan.windowPolicy()
                .nextWindowAt(now, plan.localTime(), zone);
            if (!plans.initializeSchedule(userId, next.start(), next.end())) {
                return PlanStep.skipped();
            }
            return PlanStep.initialized(plan.planVersion(), next.start(), next.end());
        }
        if (plan.nextWindowEnd().isAfter(now)) {
            return PlanStep.skipped();
        }
        Instant windowStart = plan.nextWindowStart();
        Instant windowEnd = plan.nextWindowEnd();
        if (windowStart == null) {
            throw new IllegalStateException("Delivery plan schedule cursor is incomplete");
        }
        long pendingWindows = plan.windowPolicy().countDueWindows(
            windowEnd, plan.localTime(), zone, now);
        boolean coveredByRelease = plan.backlogReleasedThrough() != null
            && !windowEnd.isAfter(plan.backlogReleasedThrough());
        if (plan.backlogHoldSince() != null) {
            // 已处于积压挂起的计划由 findDueSchedules 排除；并发下锁定后仍为挂起则跳过，不重复计数/写日志。
            return PlanStep.skipped();
        }
        if (pendingWindows > properties.getMaxBacklogWindows() && !coveredByRelease) {
            // 超过阈值时保留原窗口游标不推进、不创建批次，等待人工确认释放后继续逐窗口补处理。
            if (!plans.markBacklogHold(userId, now)) {
                return PlanStep.skipped();
            }
            return PlanStep.held(
                plan.planVersion(), windowStart, windowEnd, pendingWindows);
        }

        Optional<DeliveryBatchCreateOutcome> maybeOutcome =
            batchService.createScheduledForWindow(userId, windowStart, windowEnd);
        DeliveryScheduleOutcome outcome;
        UUID batchId = null;
        if (maybeOutcome.isEmpty()) {
            outcome = DeliveryScheduleOutcome.WINDOW_EMPTY;
        } else {
            DeliveryBatch batch = maybeOutcome.get().batch();
            batchId = batch.id();
            outcome = maybeOutcome.get().created()
                ? DeliveryScheduleOutcome.BATCH_CREATED
                : DeliveryScheduleOutcome.BATCH_EXISTING;
        }
        scheduleRuns.insert(new DeliveryScheduleRun(
            UUID.randomUUID(),
            userId,
            plan.planVersion(),
            windowStart,
            windowEnd,
            outcome,
            batchId,
            now));
        DeliveryWindow next = plan.windowPolicy().nextWindowAt(windowEnd, plan.localTime(), zone);
        if (!plans.advanceSchedule(
            userId, plan.planVersion(), windowEnd, next.start(), next.end())) {
            throw new IllegalStateException(
                "Delivery plan schedule cursor changed while window was processed");
        }
        return new PlanStep(
            PlanStepKind.WINDOW,
            plan.planVersion(),
            windowStart,
            windowEnd,
            outcome,
            batchId,
            pendingWindows);
    }

    private int buildPass(Instant now) {
        String owner = "delivery-automation-build-" + UUID.randomUUID();
        int attempts = 0;
        for (int index = 0; index < properties.getBuildBatchSize(); index++) {
            try {
                Optional<DeliveryBatch> built = buildService.buildNext(owner, now);
                if (built.isEmpty()) {
                    break;
                }
                attempts++;
            } catch (RuntimeException exception) {
                log.warn(
                    "Delivery automation build step failed errorType={}",
                    exception.getClass().getName());
                break;
            }
        }
        return attempts;
    }

    private int autoSendPass() {
        int attempts = 0;
        List<DeliveryBatch> readyBatches = batches.findReadyScheduledForAutoSend(
            properties.getSendBatchSize());
        for (DeliveryBatch batch : readyBatches) {
            Optional<DeliveryPlan> plan = plans.findByUserId(batch.userId());
            if (plan.isEmpty() || !plan.get().enabled()) {
                log.info(
                    "Delivery auto-send skipped batchId={} decision={}",
                    batch.id(),
                    "PLAN_DISABLED_OR_MISSING");
                continue;
            }
            try {
                sendService.send(batch.userId(), batch.id(), false);
                attempts++;
            } catch (ApiException exception) {
                // 批次在列表与发送之间被取消或状态变化时跳过，不自动重试终态批次。
                log.info(
                    "Delivery auto-send skipped batchId={} code={}",
                    batch.id(),
                    exception.getCode());
            } catch (RuntimeException exception) {
                log.warn(
                    "Delivery auto-send failed batchId={} errorType={}",
                    batch.id(),
                    exception.getClass().getName());
            }
        }
        return attempts;
    }

    private enum PlanStepKind {
        SKIPPED,
        INITIALIZED,
        HELD,
        WINDOW
    }

    private record PlanStep(
        PlanStepKind kind,
        int planVersion,
        Instant windowStart,
        Instant windowEnd,
        DeliveryScheduleOutcome outcome,
        UUID batchId,
        long pendingWindows) {

        private static PlanStep skipped() {
            return new PlanStep(PlanStepKind.SKIPPED, 0, null, null, null, null, 0);
        }

        private static PlanStep initialized(
            int planVersion, Instant windowStart, Instant windowEnd) {
            return new PlanStep(
                PlanStepKind.INITIALIZED, planVersion, windowStart, windowEnd, null, null, 0);
        }

        private static PlanStep held(
            int planVersion, Instant windowStart, Instant windowEnd, long pendingWindows) {
            return new PlanStep(
                PlanStepKind.HELD,
                planVersion,
                windowStart,
                windowEnd,
                null,
                null,
                pendingWindows);
        }
    }
}
