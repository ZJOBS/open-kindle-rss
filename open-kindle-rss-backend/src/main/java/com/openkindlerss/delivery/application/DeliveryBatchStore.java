package com.openkindlerss.delivery.application;

import com.openkindlerss.delivery.domain.DeliveryBatch;
import com.openkindlerss.delivery.domain.DeliveryBatchItem;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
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
}
