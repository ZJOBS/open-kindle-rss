package com.openkindlerss.catalog.application;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Feed 源轮询租约与状态持久化端口。
 *
 * <p>轮询状态与租约字段属于 catalog 模块的 {@code feed_source} 表；ingestion 模块通过本端口
 * 领取任务并回写结果，不直接操作 catalog 的表。
 *
 * @author zhangjie
 */
public interface FeedSourcePollStore {

    /**
     * 查找已到期且未被租用的 ACTIVE 源 ID，按下次轮询时间排序并限制数量。
     */
    List<UUID> findDueSourceIds(Instant now, int limit);

    /**
     * 读取源的轮询快照，不改变状态。
     */
    Optional<PollableFeedSource> findPollable(UUID id);

    /**
     * 原子领取轮询租约；已被其他 worker 租用或源不可用时返回空。
     *
     * @param force 为 true 时忽略 next_poll_at（手动刷新）
     */
    Optional<PollableFeedSource> claim(
        UUID id, String owner, Instant now, Duration lease, boolean force);

    /**
     * 回写成功或 304 结果并释放租约；只有当前租约持有者可以完成。
     */
    boolean markSuccess(
        UUID id,
        String owner,
        Instant now,
        Instant nextPollAt,
        String etag,
        String lastModified);

    /**
     * 回写失败结果并释放租约；永久错误将源标记为 INVALID，否则进入 RETRY_WAIT。
     */
    boolean markFailure(
        UUID id,
        String owner,
        Instant now,
        Instant nextPollAt,
        String errorCode,
        boolean invalid);

    /**
     * 统计当前 {@code POLLING} 且轮询租约已过期或缺失的源数量；仅用于恢复报告，由后续领取查询回收。
     */
    int countStalePollingLeases(Instant now);

    /**
     * 统计实例级共享 Feed 源状态、轮询状态、失败来源数与过期轮询租约数；只读、不修改数据。
     */
    FeedSourceStatusSummary statusSummary(Instant now);
}
