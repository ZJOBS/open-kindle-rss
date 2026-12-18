package com.openkindlerss.ingestion.application;

import java.time.Instant;
import java.util.UUID;

/**
 * 单次手动或自动轮询的结果摘要。
 *
 * @param pollRunId       轮询记录主键
 * @param feedSourceId    源主键
 * @param status          SUCCESS、NOT_MODIFIED 或 FAILED
 * @param httpStatus      远端 HTTP 状态码，可空
 * @param entriesSeen     本次解析到的条目数
 * @param entriesInserted 本次新插入的条目数
 * @param errorCode       失败错误码，可空
 * @param polledAt        本次完成时间（UTC）
 * @param etag            本次响应或沿用的 ETag，可空
 * @param lastModified    本次响应或沿用的 Last-Modified，可空
 * @author zhangjie
 */
public record PollOutcome(
    UUID pollRunId,
    UUID feedSourceId,
    String status,
    Integer httpStatus,
    int entriesSeen,
    int entriesInserted,
    String errorCode,
    Instant polledAt,
    String etag,
    String lastModified) {
}
