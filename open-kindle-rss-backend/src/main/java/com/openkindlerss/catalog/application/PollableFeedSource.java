package com.openkindlerss.catalog.application;

import java.time.Instant;
import java.util.UUID;

/**
 * 轮询所需的 Feed 源快照（应用层 DTO）。
 *
 * @param id            源主键
 * @param feedUrl       规范化 Feed 地址
 * @param status        源状态（ACTIVE/DISABLED/INVALID）
 * @param etag          上次响应 ETag，可空
 * @param lastModified  上次响应 Last-Modified，可空
 * @param failureCount  当前连续失败次数
 * @param nextPollAt    下次计划轮询时间，可空
 * @author zhangjie
 */
public record PollableFeedSource(
    UUID id,
    String feedUrl,
    String status,
    String etag,
    String lastModified,
    int failureCount,
    Instant nextPollAt) {
}
