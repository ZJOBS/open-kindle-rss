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
     * 保存成功提取的净化正文与通过校验的正文图片，并更新条目的内容哈希。
     * 同一事务内替换该条目既有图片。
     */
    void markReady(
        UUID entryId,
        String ownerId,
        String sanitizedHtml,
        String plainText,
        String extractorName,
        String processorVersion,
        byte[] contentHash,
        Instant fetchedAt,
        List<ArticleImage> images);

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

    /**
     * 统计实例级正文各状态数量与过期抓取租约数量；只读、不修改数据。
     */
    ArticleContentStatusSummary statusSummary(Instant now);

    /**
     * 统计在截止时间前更新、已完成提取且未被收藏或被未完成/UNCERTAIN 批次引用的正文记录数量。
     */
    int countCleanupEligible(Instant cutoff);

    /**
     * 按最早更新时间优先列出最多 {@code limit} 个满足保护条件的正文所属条目主键。
     */
    List<UUID> findCleanupEligibleEntryIds(Instant cutoff, int limit);

    /**
     * 在事务内重新校验保护条件，清空单条可清理正文的净化 HTML/纯文本并标记为保留期清理不可用。
     *
     * @return 正文已清理返回 {@code true}；不再满足条件或不存在返回 {@code false}
     */
    boolean purgeCleanupEligible(UUID entryId, Instant cutoff, Instant now);
}
