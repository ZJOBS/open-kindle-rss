package com.openkindlerss.operations.application;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.OperationsCleanupProperties;
import com.openkindlerss.content.application.ArticleContentStore;
import com.openkindlerss.delivery.application.ArtifactCleanupCandidate;
import com.openkindlerss.delivery.application.DeliveryBatchStore;
import com.openkindlerss.delivery.application.EpubArtifactStore;
import com.openkindlerss.delivery.application.TempFileCleanupCandidate;
import com.openkindlerss.delivery.application.TempFileCleanupStore;
import com.openkindlerss.identity.application.LoginTokenStore;
import com.openkindlerss.identity.application.SessionStore;
import com.openkindlerss.ingestion.application.FeedEntryStore;
import com.openkindlerss.ingestion.application.PollRunStore;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 数据、EPUB artifact 与受控临时文件保留期清理应用服务。
 *
 * <p>各类别按独立保留期计算截止时间。dry-run 只统计并列出候选 UUID，不修改任何数据；
 * apply 必须先经过调用方显式确认（受保护 API 要求 {@code confirmApply=true}），逐项通过
 * 各模块 application 端口重新校验保护条件后执行，单项异常被隔离并计入失败数。清理顺序为
 * 登录令牌、会话、已完成轮询记录、正文载荷、Feed 条目、终态 EPUB artifact、受控目录遗留写入
 * 临时文件；默认不清理收藏、任何投递批次快照引用的条目、进行中正文，以及未完成或
 * {@code UNCERTAIN} 批次引用的正文/产物。临时文件仅匹配受控目录内本应用创建的命名模式，
 * 不跟随符号链接、不删除目录或非匹配文件。日志与审计只记录计数、内部 UUID 与运行元数据，
 * 不记录邮箱、令牌、正文或存储路径。
 *
 * @author zhangjie
 */
@Service
public class OperationsCleanupService {

    private static final Logger log = LoggerFactory.getLogger(OperationsCleanupService.class);

    private final LoginTokenStore loginTokens;
    private final SessionStore sessions;
    private final PollRunStore pollRuns;
    private final ArticleContentStore contents;
    private final FeedEntryStore entries;
    private final DeliveryBatchStore batches;
    private final EpubArtifactStore artifacts;
    private final TempFileCleanupStore tempFiles;
    private final CleanupAuditStore auditStore;
    private final OperationsCleanupProperties properties;
    private final Clock clock;

    public OperationsCleanupService(
        LoginTokenStore loginTokens,
        SessionStore sessions,
        PollRunStore pollRuns,
        ArticleContentStore contents,
        FeedEntryStore entries,
        DeliveryBatchStore batches,
        EpubArtifactStore artifacts,
        TempFileCleanupStore tempFiles,
        CleanupAuditStore auditStore,
        OperationsCleanupProperties properties,
        Clock clock) {
        this.loginTokens = loginTokens;
        this.sessions = sessions;
        this.pollRuns = pollRuns;
        this.contents = contents;
        this.entries = entries;
        this.batches = batches;
        this.artifacts = artifacts;
        this.tempFiles = tempFiles;
        this.auditStore = auditStore;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 以已认证操作者身份执行一次清理 dry-run，仅统计并列出候选，不删除任何数据。
     */
    public CleanupRunReport dryRunManual(UUID actorUserId) {
        return run(CleanupMode.DRY_RUN, CleanupTrigger.MANUAL, actorUserId);
    }

    /**
     * 供周期作业执行 dry-run 审计，不删除任何数据。
     */
    public CleanupRunReport dryRunScheduled() {
        return run(CleanupMode.DRY_RUN, CleanupTrigger.SCHEDULED, null);
    }

    /**
     * 显式确认后执行清理；未提交确认时返回 409 且不产生任何修改。
     */
    public CleanupRunReport applyManual(UUID actorUserId, boolean confirmApply) {
        if (!confirmApply) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "CLEANUP_CONFIRMATION_REQUIRED",
                "执行清理必须显式提交 confirmApply=true");
        }
        return run(CleanupMode.APPLY, CleanupTrigger.MANUAL, actorUserId);
    }

    private CleanupRunReport run(
        CleanupMode mode, CleanupTrigger triggerType, UUID actorUserId) {
        if (triggerType == CleanupTrigger.MANUAL && actorUserId == null) {
            throw new IllegalArgumentException("manual cleanup requires actorUserId");
        }
        if (triggerType == CleanupTrigger.SCHEDULED && actorUserId != null) {
            throw new IllegalArgumentException("scheduled cleanup must not set actorUserId");
        }
        if (triggerType == CleanupTrigger.SCHEDULED && mode != CleanupMode.DRY_RUN) {
            throw new IllegalArgumentException("scheduled cleanup only supports dry-run");
        }
        Instant now = clock.instant();
        int batchSize = properties.getBatchSize();
        OperationsCleanupProperties.Retention retention = properties.getRetention();

        CategoryOutcome tokenOutcome = cleanupLoginTokens(
            mode, cutoff(now, retention.getLoginTokens()), batchSize);
        CategoryOutcome sessionOutcome = cleanupSessions(
            mode, cutoff(now, retention.getSessions()), batchSize);
        CategoryOutcome pollRunOutcome = cleanupPollRuns(
            mode, cutoff(now, retention.getPollRuns()), batchSize);
        CategoryOutcome contentOutcome = cleanupContents(
            mode, cutoff(now, retention.getArticleContents()), batchSize, now);
        CategoryOutcome entryOutcome = cleanupEntries(
            mode, cutoff(now, retention.getFeedEntries()), batchSize);
        CategoryOutcome artifactOutcome = cleanupArtifacts(
            mode, cutoff(now, retention.getArtifacts()), batchSize, now);
        CategoryOutcome tempFileOutcome = cleanupTempFiles(
            mode, cutoff(now, retention.getTempFiles()), batchSize);

        CleanupCategoryResult tokens = tokenOutcome.toResult();
        CleanupCategoryResult sessionResults = sessionOutcome.toResult();
        CleanupCategoryResult pollRunResults = pollRunOutcome.toResult();
        CleanupCategoryResult contentResults = contentOutcome.toResult();
        CleanupCategoryResult entryResults = entryOutcome.toResult();
        CleanupCategoryResult artifactResults = artifactOutcome.toResult();
        CleanupCategoryResult tempFileResults = tempFileOutcome.toResult();

        int failures = tokens.failedCount() + sessionResults.failedCount()
            + pollRunResults.failedCount() + contentResults.failedCount()
            + entryResults.failedCount() + artifactResults.failedCount()
            + tempFileResults.failedCount();
        int totalCandidates = tokens.candidateCount() + sessionResults.candidateCount()
            + pollRunResults.candidateCount() + contentResults.candidateCount()
            + entryResults.candidateCount() + artifactResults.candidateCount()
            + tempFileResults.candidateCount();
        int totalAffected = tokens.affectedCount() + sessionResults.affectedCount()
            + pollRunResults.affectedCount() + contentResults.affectedCount()
            + entryResults.affectedCount() + artifactResults.affectedCount()
            + tempFileResults.affectedCount();

        UUID runId = UUID.randomUUID();
        CleanupRunReport report = new CleanupRunReport(
            runId,
            mode,
            triggerType,
            now,
            batchSize,
            tokens,
            sessionResults,
            pollRunResults,
            contentResults,
            entryResults,
            artifactResults,
            tempFileResults,
            totalCandidates,
            totalAffected,
            failures);
        Instant finishedAt = clock.instant();
        auditStore.save(new CleanupAuditRecord(
            runId, mode, triggerType, actorUserId, batchSize, now, finishedAt, report));
        log.info(
            "Cleanup run finished runId={} mode={} triggerType={} totalCandidates={} "
                + "totalAffected={} failures={}",
            runId,
            mode,
            triggerType,
            totalCandidates,
            totalAffected,
            failures);
        return report;
    }

    private CategoryOutcome cleanupLoginTokens(
        CleanupMode mode, Instant cutoff, int batchSize) {
        CategoryOutcome outcome = new CategoryOutcome();
        try {
            outcome.candidateCount = loginTokens.countExpiredBefore(cutoff);
            List<UUID> ids = loginTokens.findExpiredIdsBefore(cutoff, batchSize);
            outcome.candidateIds.addAll(ids);
            if (mode == CleanupMode.APPLY) {
                for (UUID tokenId : ids) {
                    try {
                        outcome.affected += loginTokens.deleteExpiredByIds(
                            List.of(tokenId), cutoff);
                    } catch (RuntimeException exception) {
                        outcome.applyFailure(exception, "login_token");
                    }
                }
            }
        } catch (RuntimeException exception) {
            outcome.scanFailure(exception, "login_token");
        }
        return outcome;
    }

    private CategoryOutcome cleanupSessions(
        CleanupMode mode, Instant cutoff, int batchSize) {
        CategoryOutcome outcome = new CategoryOutcome();
        try {
            outcome.candidateCount = sessions.countExpiredOrRevokedBefore(cutoff);
            List<UUID> ids = sessions.findExpiredOrRevokedIdsBefore(cutoff, batchSize);
            outcome.candidateIds.addAll(ids);
            if (mode == CleanupMode.APPLY) {
                for (UUID sessionId : ids) {
                    try {
                        outcome.affected += sessions.deleteExpiredOrRevokedByIds(
                            List.of(sessionId), cutoff);
                    } catch (RuntimeException exception) {
                        outcome.applyFailure(exception, "user_session");
                    }
                }
            }
        } catch (RuntimeException exception) {
            outcome.scanFailure(exception, "user_session");
        }
        return outcome;
    }

    private CategoryOutcome cleanupPollRuns(
        CleanupMode mode, Instant cutoff, int batchSize) {
        CategoryOutcome outcome = new CategoryOutcome();
        try {
            outcome.candidateCount = pollRuns.countFinishedBefore(cutoff);
            List<UUID> ids = pollRuns.findFinishedIdsBefore(cutoff, batchSize);
            outcome.candidateIds.addAll(ids);
            if (mode == CleanupMode.APPLY) {
                for (UUID pollRunId : ids) {
                    try {
                        outcome.affected += pollRuns.deleteFinishedByIds(
                            List.of(pollRunId), cutoff);
                    } catch (RuntimeException exception) {
                        outcome.applyFailure(exception, "poll_run");
                    }
                }
            }
        } catch (RuntimeException exception) {
            outcome.scanFailure(exception, "poll_run");
        }
        return outcome;
    }

    private CategoryOutcome cleanupContents(
        CleanupMode mode, Instant cutoff, int batchSize, Instant now) {
        CategoryOutcome outcome = new CategoryOutcome();
        try {
            outcome.candidateCount = contents.countCleanupEligible(cutoff);
            List<UUID> entryIds = contents.findCleanupEligibleEntryIds(cutoff, batchSize);
            outcome.candidateIds.addAll(entryIds);
            if (mode == CleanupMode.APPLY) {
                for (UUID entryId : entryIds) {
                    try {
                        if (contents.purgeCleanupEligible(entryId, cutoff, now)) {
                            outcome.affected++;
                        }
                    } catch (RuntimeException exception) {
                        outcome.applyFailure(exception, "article_content");
                    }
                }
            }
        } catch (RuntimeException exception) {
            outcome.scanFailure(exception, "article_content");
        }
        return outcome;
    }

    private CategoryOutcome cleanupEntries(
        CleanupMode mode, Instant cutoff, int batchSize) {
        CategoryOutcome outcome = new CategoryOutcome();
        try {
            outcome.candidateCount = entries.countCleanupEligible(cutoff);
            List<UUID> ids = entries.findCleanupEligibleIds(cutoff, batchSize);
            outcome.candidateIds.addAll(ids);
            if (mode == CleanupMode.APPLY) {
                for (UUID entryId : ids) {
                    try {
                        if (entries.deleteCleanupEligible(entryId, cutoff)) {
                            outcome.affected++;
                        }
                    } catch (RuntimeException exception) {
                        outcome.applyFailure(exception, "feed_entry");
                    }
                }
            }
        } catch (RuntimeException exception) {
            outcome.scanFailure(exception, "feed_entry");
        }
        return outcome;
    }

    private CategoryOutcome cleanupArtifacts(
        CleanupMode mode, Instant cutoff, int batchSize, Instant now) {
        CategoryOutcome outcome = new CategoryOutcome();
        try {
            outcome.candidateCount = batches.countArtifactCleanupEligible(cutoff);
            List<ArtifactCleanupCandidate> candidates =
                batches.findArtifactCleanupEligible(cutoff, batchSize);
            candidates.forEach(candidate -> outcome.candidateIds.add(candidate.batchId()));
            if (mode == CleanupMode.APPLY) {
                for (ArtifactCleanupCandidate candidate : candidates) {
                    try {
                        if (!artifacts.deleteIfPresent(candidate.artifactLocation())) {
                            outcome.applyFailure(null, "artifact_delete");
                            continue;
                        }
                        if (batches.markArtifactPurged(candidate.batchId(), cutoff, now)) {
                            outcome.affected++;
                        } else {
                            outcome.applyFailure(null, "artifact_mark");
                        }
                    } catch (RuntimeException exception) {
                        outcome.applyFailure(exception, "artifact");
                    }
                }
            }
        } catch (RuntimeException exception) {
            outcome.scanFailure(exception, "artifact");
        }
        return outcome;
    }

    private CategoryOutcome cleanupTempFiles(
        CleanupMode mode, Instant cutoff, int batchSize) {
        CategoryOutcome outcome = new CategoryOutcome();
        try {
            outcome.candidateCount = tempFiles.countStaleTemporaryFiles(cutoff);
            List<TempFileCleanupCandidate> candidates =
                tempFiles.findStaleTemporaryFiles(cutoff, batchSize);
            candidates.forEach(candidate -> outcome.candidateIds.add(candidate.candidateId()));
            if (mode == CleanupMode.APPLY) {
                for (TempFileCleanupCandidate candidate : candidates) {
                    try {
                        if (tempFiles.deleteStaleTemporaryFile(candidate, cutoff)) {
                            outcome.affected++;
                        } else {
                            outcome.applyFailure(null, "temp_file");
                        }
                    } catch (RuntimeException exception) {
                        outcome.applyFailure(exception, "temp_file");
                    }
                }
            }
        } catch (RuntimeException exception) {
            outcome.scanFailure(exception, "temp_file");
        }
        return outcome;
    }

    private static Instant cutoff(Instant now, java.time.Duration retention) {
        return now.minus(retention).truncatedTo(ChronoUnit.MICROS);
    }

    private static final class CategoryOutcome {
        private int candidateCount;
        private final List<UUID> candidateIds = new ArrayList<>();
        private int affected;
        private int failed;

        private void scanFailure(RuntimeException exception, String category) {
            failed++;
            log.warn(
                "Cleanup scan failed category={} errorType={}",
                category,
                exception.getClass().getName());
        }

        private void applyFailure(RuntimeException exception, String category) {
            failed++;
            log.warn(
                "Cleanup item failed category={} errorType={}",
                category,
                exception == null ? "NONE" : exception.getClass().getName());
        }

        private CleanupCategoryResult toResult() {
            boolean truncated = candidateCount > candidateIds.size();
            return new CleanupCategoryResult(
                candidateCount, candidateIds, truncated, affected, failed);
        }
    }
}
