package com.openkindlerss.delivery.application;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.DeliveryAutomationProperties;
import com.openkindlerss.delivery.domain.DeliveryBacklogRelease;
import com.openkindlerss.delivery.domain.DeliveryPlan;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 自动投递跨窗口积压人工释放应用服务。
 *
 * <p>自动调度在单个计划到期未处理窗口数超过 {@code delivery.automation.max-backlog-windows}
 * 时挂起该计划并保留原窗口游标；本服务提供当前用户只读积压摘要，以及显式确认后的释放：
 * 在事务内锁定计划行，记录释放水位与当时积压窗口数、审计操作者并清除挂起标记，使自动调度仍按
 * 原计划窗口逐窗口补处理。释放不绕过实例级安全门控，不自动发送或重发任何批次，也不暴露邮箱、
 * 正文或存储路径。
 *
 * @author zhangjie
 */
@Service
public class DeliveryBacklogService {

    private static final Logger log = LoggerFactory.getLogger(DeliveryBacklogService.class);

    private final DeliveryPlanStore plans;
    private final DeliveryBacklogReleaseStore releases;
    private final DeliveryAutomationProperties properties;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public DeliveryBacklogService(
        DeliveryPlanStore plans,
        DeliveryBacklogReleaseStore releases,
        DeliveryAutomationProperties properties,
        PlatformTransactionManager transactionManager,
        Clock clock) {
        this.plans = plans;
        this.releases = releases;
        this.properties = properties;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /**
     * 读取当前用户的投递计划积压摘要；不修改任何状态。
     */
    public DeliveryBacklogStatus statusForUser(UUID userId) {
        if (userId == null) {
            throw new IllegalArgumentException("userId must not be null");
        }
        Instant now = clock.instant();
        Optional<DeliveryPlan> maybePlan = plans.findByUserId(userId);
        if (maybePlan.isEmpty()) {
            return emptyStatus(now);
        }
        DeliveryPlan plan = maybePlan.get();
        int pending = pendingCount(plan, now);
        boolean held = isHeld(plan, pending, now);
        Instant lastReleasedAt = releases.findLatestByUserId(userId)
            .map(DeliveryBacklogRelease::releasedAt)
            .orElse(null);
        return toStatus(plan, now, pending, held, lastReleasedAt);
    }

    /**
     * 已认证用户显式确认已核查积压后释放当前用户的计划积压；未确认返回 409。
     *
     * <p>计划不存在返回 404；计划未启用、无待处理窗口或积压未达到阈值/仍被既有释放水位覆盖时
     * 幂等返回当前摘要且不追加审计记录。实际释放时写入释放水位、清除挂起状态并追加审计。
     */
    public DeliveryBacklogStatus releaseForUser(UUID actorUserId, boolean confirmBacklogReviewed) {
        if (actorUserId == null) {
            throw new IllegalArgumentException("actorUserId must not be null");
        }
        if (!confirmBacklogReviewed) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "DELIVERY_BACKLOG_CONFIRMATION_REQUIRED",
                "释放积压前必须显式确认已人工核查积压窗口与待处理批次");
        }
        Instant now = clock.instant();
        return transactionTemplate.execute(status -> {
            DeliveryPlan plan = plans.lockByUserId(actorUserId)
                .orElseThrow(() -> new ApiException(
                    HttpStatus.NOT_FOUND,
                    "DELIVERY_PLAN_NOT_FOUND",
                    "尚未配置自动投递计划"));
            int pending = pendingCount(plan, now);
            if (!isHeld(plan, pending, now)) {
                Instant lastReleasedAt = releases.findLatestByUserId(actorUserId)
                    .map(DeliveryBacklogRelease::releasedAt)
                    .orElse(null);
                return toStatus(plan, now, pending, false, lastReleasedAt);
            }
            if (!plans.releaseBacklog(actorUserId, now)) {
                throw new IllegalStateException("Delivery plan backlog state changed while locked");
            }
            releases.insert(new DeliveryBacklogRelease(
                UUID.randomUUID(),
                actorUserId,
                plan.planVersion(),
                now,
                pending,
                actorUserId,
                now));
            log.info(
                "Delivery backlog released userId={} planVersion={} pendingWindows={} "
                    + "releasedThrough={} actorUserId={}",
                actorUserId,
                plan.planVersion(),
                pending,
                now,
                actorUserId);
            return new DeliveryBacklogStatus(
                now,
                true,
                true,
                plan.nextWindowStart(),
                plan.nextWindowEnd(),
                properties.getMaxBacklogWindows(),
                pending,
                false,
                null,
                now,
                now);
        });
    }

    private DeliveryBacklogStatus emptyStatus(Instant now) {
        return new DeliveryBacklogStatus(
            now,
            false,
            false,
            null,
            null,
            properties.getMaxBacklogWindows(),
            0,
            false,
            null,
            null,
            null);
    }

    private DeliveryBacklogStatus toStatus(
        DeliveryPlan plan, Instant observedAt, int pending, boolean held, Instant lastReleasedAt) {
        return new DeliveryBacklogStatus(
            observedAt,
            true,
            plan.enabled(),
            plan.nextWindowStart(),
            plan.nextWindowEnd(),
            properties.getMaxBacklogWindows(),
            pending,
            held,
            plan.backlogHoldSince(),
            plan.backlogReleasedThrough(),
            lastReleasedAt);
    }

    private int pendingCount(DeliveryPlan plan, Instant now) {
        if (!plan.enabled() || plan.nextWindowEnd() == null) {
            return 0;
        }
        long count = plan.windowPolicy().countDueWindows(
            plan.nextWindowEnd(), plan.localTime(), ZoneId.of(plan.timezone()), now);
        return (int) Math.min(Integer.MAX_VALUE, count);
    }

    private boolean isHeld(DeliveryPlan plan, int pending, Instant now) {
        if (!plan.enabled() || plan.nextWindowEnd() == null) {
            return false;
        }
        if (plan.backlogHoldSince() != null) {
            return true;
        }
        if (plan.nextWindowEnd().isAfter(now)) {
            return false;
        }
        if (pending <= properties.getMaxBacklogWindows()) {
            return false;
        }
        return plan.backlogReleasedThrough() == null
            || plan.nextWindowEnd().isAfter(plan.backlogReleasedThrough());
    }
}
