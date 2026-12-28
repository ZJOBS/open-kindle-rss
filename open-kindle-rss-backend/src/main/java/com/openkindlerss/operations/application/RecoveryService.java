package com.openkindlerss.operations.application;

import com.openkindlerss.catalog.application.FeedSourcePollStore;
import com.openkindlerss.config.OperationsRecoveryProperties;
import com.openkindlerss.content.application.ArticleContentStore;
import com.openkindlerss.delivery.application.DeliveryBatchSendReconcileOutcome;
import com.openkindlerss.delivery.application.DeliveryBatchStore;
import com.openkindlerss.delivery.application.StaleSendingBatch;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 恢复作业应用服务。
 *
 * <p>扫描并报告过期租约，保守核对过期/缺失租约的 {@code SENDING} 发送批次：通过既有
 * {@link DeliveryBatchStore#reconcileStaleSending} 将当前 {@code SENDING} 尝试记为
 * {@code UNKNOWN}、批次转为 {@code UNCERTAIN} 并清租约，绝不自动重发或假定邮件已发送。
 * 轮询、正文抓取与 EPUB 构建的过期租约只统计报告，仍由各自领取查询按租约回收，避免恢复作业
 * 与正在续租/完成的工作竞争。单次扫描最多核对配置上限的发送批次，单个批次异常被隔离。
 *
 * @author zhangjie
 */
@Service
public class RecoveryService {

    private static final Logger log = LoggerFactory.getLogger(RecoveryService.class);

    private final DeliveryBatchStore batches;
    private final FeedSourcePollStore feedSources;
    private final ArticleContentStore contents;
    private final OperationsRecoveryProperties properties;
    private final Clock clock;

    public RecoveryService(
        DeliveryBatchStore batches,
        FeedSourcePollStore feedSources,
        ArticleContentStore contents,
        OperationsRecoveryProperties properties,
        Clock clock) {
        this.batches = batches;
        this.feedSources = feedSources;
        this.contents = contents;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 使用当前时钟运行一次恢复扫描。
     */
    public RecoveryReport runDue() {
        return run(clock.instant());
    }

    /**
     * 在指定时刻运行一次恢复扫描；供 Quartz 作业、启动恢复与确定性测试调用。
     */
    public RecoveryReport run(Instant now) {
        if (now == null) {
            throw new IllegalArgumentException("now must not be null");
        }
        int failures = 0;
        int stalePoll = 0;
        int staleContent = 0;
        int staleBuild = 0;
        int reconciled = 0;
        int staleSending = 0;
        try {
            stalePoll = feedSources.countStalePollingLeases(now);
        } catch (RuntimeException exception) {
            failures++;
            log.warn(
                "Recovery poll lease scan failed errorType={}",
                exception.getClass().getName());
        }
        try {
            staleContent = contents.countStaleFetchingLeases(now);
        } catch (RuntimeException exception) {
            failures++;
            log.warn(
                "Recovery content lease scan failed errorType={}",
                exception.getClass().getName());
        }
        try {
            staleBuild = batches.countStaleBuildLeases(now);
        } catch (RuntimeException exception) {
            failures++;
            log.warn(
                "Recovery build lease scan failed errorType={}",
                exception.getClass().getName());
        }

        List<StaleSendingBatch> candidates;
        try {
            candidates = batches.findStaleSending(now, properties.getBatchSize());
        } catch (RuntimeException exception) {
            failures++;
            log.warn(
                "Recovery sending lease scan failed errorType={}",
                exception.getClass().getName());
            candidates = List.of();
        }
        staleSending = candidates.size();
        for (StaleSendingBatch candidate : candidates) {
            try {
                DeliveryBatchSendReconcileOutcome outcome =
                    batches.reconcileStaleSending(candidate.batchId(), candidate.userId(), now);
                if (outcome.status() == DeliveryBatchSendReconcileOutcome.Status.RECONCILED) {
                    reconciled++;
                }
            } catch (RuntimeException exception) {
                failures++;
                log.warn(
                    "Recovery stale sending reconcile failed batchId={} errorType={}",
                    candidate.batchId(),
                    exception.getClass().getName());
            }
        }

        RecoveryReport report = new RecoveryReport(
            now,
            stalePoll,
            staleContent,
            staleBuild,
            staleSending,
            reconciled,
            failures);
        if (stalePoll > 0 || staleContent > 0 || staleBuild > 0 || staleSending > 0
            || failures > 0) {
            log.info(
                "Recovery run finished stalePollLeases={} staleContentLeases={} "
                    + "staleBuildLeases={} staleSendingLeases={} reconciledSendingBatches={} "
                    + "failures={}",
                stalePoll,
                staleContent,
                staleBuild,
                staleSending,
                reconciled,
                failures);
        }
        return report;
    }
}
