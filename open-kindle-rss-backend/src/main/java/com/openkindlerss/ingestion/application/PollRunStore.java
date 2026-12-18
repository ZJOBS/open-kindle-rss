package com.openkindlerss.ingestion.application;

import com.openkindlerss.ingestion.domain.PollRunStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * 轮询诊断记录持久化端口，映射 {@code app.poll_run}。
 *
 * @author zhangjie
 */
public interface PollRunStore {

    /**
     * 在抓取开始前插入一条占位失败记录，保证进程中断后仍能观察本次轮询。
     */
    UUID start(UUID feedSourceId, Instant startedAt);

    /**
     * 回写本次轮询的最终状态、统计与响应 validators。
     */
    void finish(
        UUID pollRunId,
        PollRunStatus status,
        Integer httpStatus,
        int entriesSeen,
        int entriesInserted,
        long durationMs,
        String errorCode,
        String responseEtag,
        String responseLastModified,
        Instant finishedAt);
}
