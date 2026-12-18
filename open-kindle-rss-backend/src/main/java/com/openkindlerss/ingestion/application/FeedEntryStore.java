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
     * 保存结果。
     *
     * @param inserted 本次新插入的条目数
     * @param updated  命中去重键并更新的条目数
     */
    record SaveResult(int inserted, int updated) {
    }
}
