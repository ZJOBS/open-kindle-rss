package com.openkindlerss.delivery.application;

import com.openkindlerss.delivery.domain.DeliveryAttemptStatus;
import com.openkindlerss.delivery.domain.DeliveryBatch;
import com.openkindlerss.delivery.domain.DeliveryBatchItem;
import com.openkindlerss.delivery.domain.DeliveryBatchStatus;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 投递批次持久化端口；所有用户侧读取、取消必须以用户 ID 为边界。
 *
 * <p>批次创建通过数据库部分唯一索引与 {@code ON CONFLICT DO NOTHING} 实现幂等；
 * 租约领取使用 {@code FOR UPDATE SKIP LOCKED} 与条件更新，状态回写必须校验当前租约持有者。
 *
 * @author zhangjie
 */
public interface DeliveryBatchStore {

    /**
     * 按批次 ID 与用户 ID 查询批次；不存在或属于其他用户时返回空。
     */
    Optional<DeliveryBatch> findOwned(UUID batchId, UUID userId);

    /**
     * 按手动批次幂等键查询当前用户已有批次。
     */
    Optional<DeliveryBatch> findManualByRequest(UUID userId, UUID requestId);

    /**
     * 按自动批次唯一键查询当前用户、窗口与计划版本对应的已有批次。
     */
    Optional<DeliveryBatch> findScheduled(
        UUID userId, Instant windowStart, Instant windowEnd, int planVersion);

    /**
     * 按创建时间升序列出最多 {@code limit} 个状态为 {@code READY} 且触发类型为
     * {@code SCHEDULED} 的批次，供显式启用自动发送时按批次边界领取。
     */
    List<DeliveryBatch> findReadyScheduledForAutoSend(int limit);

    /**
     * 按 {@code (created_at DESC, id DESC)} 列出当前用户批次，可选游标之前的数据。
     */
    List<DeliveryBatchSummary> listByUser(
        UUID userId, Instant beforeCreatedAt, UUID beforeId, int limit);

    /**
     * 按 ordinal 升序读取批次快照条目；调用方须先确认批次归属。
     */
    List<DeliveryBatchItem> listItems(UUID batchId);

    /**
     * 按 attemptNo 升序读取批次投递尝试；当前阶段通常为空。
     */
    List<com.openkindlerss.delivery.domain.DeliveryAttempt> listAttempts(UUID batchId);

    /**
     * 原子创建手动批次及条目快照；命中 {@code (user_id, trigger_request_id)} 时返回既有批次且不写条目。
     */
    DeliveryBatchCreateOutcome createManual(DeliveryBatch batch, List<DeliveryBatchItem> items);

    /**
     * 原子创建自动批次及条目快照；命中 {@code (user_id, window_start, window_end, plan_version)} 时
     * 返回既有批次且不写条目。
     */
    DeliveryBatchCreateOutcome createScheduled(DeliveryBatch batch, List<DeliveryBatchItem> items);

    /**
     * 原子取消当前用户批次：已取消按幂等返回，不可取消返回对应分类。
     */
    DeliveryBatchCancelOutcome cancelOwned(UUID batchId, UUID userId, Instant now);

    /**
     * 领取一个 {@code PLANNED} 或租约过期的 {@code BUILDING} 批次，转为 {@code BUILDING} 并写入租约。
     */
    Optional<DeliveryBatch> claimNextBuildable(String owner, Instant now, Duration leaseDuration);

    /**
     * 仅当该批次归属当前用户且处于 {@code PLANNED} 时将批次转为 {@code BUILDING} 并写入构建租约；
     * 用于显式重发新建批次后的同步构建，不改变既有全局领取逻辑。
     */
    Optional<DeliveryBatch> claimOwnedBuildable(
        UUID batchId, UUID userId, String owner, Instant now, Duration leaseDuration);

    /**
     * 仅当持有有效构建租约时延长租约到期时间。
     */
    boolean renewLease(UUID batchId, String owner, Instant now, Instant leaseUntil);

    /**
     * 仅当持有构建租约时将批次转为 {@code READY} 并记录 EPUB 元数据。
     */
    boolean markReady(
        UUID batchId,
        String owner,
        Instant now,
        String epubFilename,
        byte[] epubSha256,
        long epubSizeBytes,
        String epubGeneratorVersion,
        String epubTemplateVersion,
        String artifactLocation);

    /**
     * 仅当持有构建租约时将批次转为 {@code FAILED} 并记录稳定错误码。
     */
    boolean markFailed(UUID batchId, String owner, Instant now, String errorCode);

    /**
     * 原子领取当前用户的 {@code READY} 批次发送：登记新的 {@code SENDING} 投递尝试并写入发送租约，
     * 同时记录收件地址哈希；批次不存在、不属于当前用户或状态不是 {@code READY} 时返回空。
     */
    Optional<DeliveryBatchSendClaim> claimReadyForSend(
        UUID batchId,
        UUID userId,
        String owner,
        Instant now,
        Duration leaseDuration,
        byte[] recipientHash);

    /**
     * 核对 {@code SENDING} 批次租约：有效期内返回 {@code STILL_ACTIVE}；已过期或缺失时保守将当前
     * {@code SENDING} 尝试记为 {@code UNKNOWN}、批次转为 {@code UNCERTAIN} 并清除租约。
     */
    DeliveryBatchSendReconcileOutcome reconcileStaleSending(
        UUID batchId, UUID userId, Instant now);

    /**
     * 按租约到期时间升序查找最多 {@code limit} 个状态为 {@code SENDING} 且租约过期或缺失的批次，
     * 供恢复作业逐个保守核对为 {@code UNCERTAIN}，不自动重发。
     */
    List<StaleSendingBatch> findStaleSending(Instant now, int limit);

    /**
     * 统计当前用户各状态投递批次数量；未出现的状态按 0 补齐。
     */
    Map<DeliveryBatchStatus, Integer> countByUser(UUID userId);

    /**
     * 统计全实例各状态投递批次数量；用于安全门控审计快照，未出现的状态按 0 补齐。
     */
    Map<DeliveryBatchStatus, Integer> countAllByStatus();

    /**
     * 统计当前 {@code BUILDING} 且构建租约已过期或缺失的批次数；仅报告，由构建领取查询回收。
     */
    int countStaleBuildLeases(Instant now);

    /**
     * 以当前发送租约持有者条件回写投递结果：尝试转为 {@code ACCEPTED}/{@code REJECTED}/{@code UNKNOWN}，
     * 批次相应转为 {@code SENT}/{@code FAILED}/{@code UNCERTAIN} 并清除租约；状态或持有者不匹配时返回 false。
     */
    boolean finishSend(
        UUID batchId,
        UUID attemptId,
        String owner,
        Instant now,
        DeliveryAttemptStatus resultStatus,
        String smtpMessageId,
        String errorCode,
        String sanitizedDetail);

    /**
     * 统计可清理 artifact 的终态批次数：仅限 SENT/PARTIAL/FAILED/CANCELLED、尚未清理且
     * 完成/就绪/创建时间早于截止时间，不包含 UNCERTAIN 或未完成状态。
     */
    int countArtifactCleanupEligible(Instant cutoff);

    /**
     * 按最早完成/就绪/创建时间优先列出最多 {@code limit} 个可清理 artifact 的批次内部候选项。
     */
    List<ArtifactCleanupCandidate> findArtifactCleanupEligible(Instant cutoff, int limit);

    /**
     * 在artifact 文件成功删除或本来不存在后，条件清除批次 artifact 位置并记录清理时间。
     */
    boolean markArtifactPurged(UUID batchId, Instant cutoff, Instant now);
}
