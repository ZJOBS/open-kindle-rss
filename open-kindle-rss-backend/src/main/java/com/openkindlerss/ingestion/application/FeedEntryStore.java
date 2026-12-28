package com.openkindlerss.ingestion.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Feed 条目持久化端口。
 *
 * @author zhangjie
 */
public interface FeedEntryStore {

    /**
     * 幂等保存条目：同一源下已存在的 dedupe_key 只更新最近可见时间与可变元数据。
     *
     * @param sourceId 源主键
     * @param entries  规范化条目
     * @param now      本次轮询完成时间
     */
    SaveResult saveEntries(UUID sourceId, List<FeedEntryDraft> entries, Instant now);

    /**
     * 统计在截止时间前首次发现、且未被收藏、未被任何投递批次快照引用、没有未完成正文的条目数。
     */
    int countCleanupEligible(Instant cutoff);

    /**
     * 按最早首次发现时间优先列出最多 {@code limit} 个满足清理保护条件的条目主键。
     */
    List<UUID> findCleanupEligibleIds(Instant cutoff, int limit);

    /**
     * 在事务内重新校验保护条件并删除单条可清理条目及其正文记录。
     *
     * @return 条目已删除返回 {@code true}；不再满足条件或不存在返回 {@code false}
     */
    boolean deleteCleanupEligible(UUID entryId, Instant cutoff);

    /**
     * 保存结果。
     *
     * @param inserted 本次新插入的条目数
     * @param updated  命中去重键并更新的条目数
     */
    record SaveResult(int inserted, int updated) {
    }
}
