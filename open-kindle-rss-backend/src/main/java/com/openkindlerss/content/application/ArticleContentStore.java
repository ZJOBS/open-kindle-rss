package com.openkindlerss.content.application;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 条目正文持久化端口，映射 {@code app.article_content}。
 *
 * @author zhangjie
 */
public interface ArticleContentStore {

    /**
     * 为尚未创建正文记录的条目补建 PENDING 记录。
     *
     * @return 本次补建数量
     */
    int enqueueMissing(int limit, Instant now);

    /**
     * 原子领取到期的正文任务（含过期 FETCHING 租约恢复），并增加尝试次数。
     */
    List<ArticleFetchTarget> claimDue(
        String ownerId, Instant now, Duration leaseDuration, int limit);

    /**
     * 保存成功提取的净化正文，并更新条目的内容哈希。
     */
    void markReady(
        UUID entryId,
        String ownerId,
        String sanitizedHtml,
        String plainText,
        String extractorName,
        String processorVersion,
        byte[] contentHash,
        Instant fetchedAt);

    /**
     * 临时失败进入 RETRY_WAIT。
     */
    void markRetry(
        UUID entryId, String ownerId, String errorCode, Instant nextAttemptAt, Instant updatedAt);

    /**
     * 永久失败或无原文链接进入 UNAVAILABLE。
     */
    void markUnavailable(UUID entryId, String ownerId, String errorCode, Instant updatedAt);

    /**
     * 查询条目的正文记录。
     */
    Optional<ArticleContentRecord> findByEntryId(UUID entryId);

    /**
     * 手动重试：插入或重置为 PENDING 并清空旧正文结果与尝试次数。
     */
    void resetForRetry(UUID entryId, Instant now);

    /**
     * 统计当前 {@code FETCHING} 且抓取租约已过期或缺失的正文记录数量；仅用于恢复报告，
     * 由后续领取查询回收已过期租约。
     */
    int countStaleFetchingLeases(Instant now);
}
