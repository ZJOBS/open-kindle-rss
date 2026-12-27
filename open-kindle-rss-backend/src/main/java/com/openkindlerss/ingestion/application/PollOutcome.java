package com.openkindlerss.ingestion.application;

import io.swagger.v3.oas.annotations.media.Schema;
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
@Schema(description = "单次轮询结果摘要")
public record PollOutcome(
    @Schema(description = "轮询记录主键", format = "uuid") UUID pollRunId,
    @Schema(description = "来源主键", format = "uuid") UUID feedSourceId,
    @Schema(description = "轮询状态：SUCCESS、NOT_MODIFIED 或 FAILED", example = "SUCCESS") String status,
    @Schema(description = "远端 HTTP 状态码，可为空") Integer httpStatus,
    @Schema(description = "本次解析到的条目数") int entriesSeen,
    @Schema(description = "本次新插入的条目数") int entriesInserted,
    @Schema(description = "失败错误码，可为空") String errorCode,
    @Schema(description = "本次完成时间（UTC）") Instant polledAt,
    @Schema(description = "本次响应或沿用的 ETag，可为空") String etag,
    @Schema(description = "本次响应或沿用的 Last-Modified，可为空") String lastModified) {
}
