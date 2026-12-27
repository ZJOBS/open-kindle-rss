package com.openkindlerss.content.application;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * 返回给 API 的条目正文状态与净化内容。
 *
 * <p>只有 READY 状态才返回净化 HTML 和纯文本；其他状态返回摘要状态、错误码和重试信息。
 *
 * @param status           正文状态
 * @param sanitizedHtml    净化后的正文 HTML，仅 READY 时非空
 * @param plainText        正文纯文本，仅 READY 时非空
 * @param extractorName    提取器名称，可空
 * @param processorVersion 处理管线版本，可空
 * @param fetchedAt        最近一次成功抓取时间，可空
 * @param attemptCount     已尝试次数
 * @param nextAttemptAt    下次自动重试时间，可空
 * @param lastErrorCode    最近错误码，可空
 * @param retryable        当前状态是否允许再次请求重试
 * @author zhangjie
 */
@Schema(description = "条目正文状态与净化内容；仅 READY 状态返回净化 HTML 与纯文本")
public record ArticleContentView(
    @Schema(description = "正文状态，例如 PENDING、FETCHING、READY、FAILED") String status,
    @Schema(description = "净化后的正文 HTML，仅 READY 时非空") String sanitizedHtml,
    @Schema(description = "正文纯文本，仅 READY 时非空") String plainText,
    @Schema(description = "提取器名称，可为空") String extractorName,
    @Schema(description = "处理管线版本，可为空") String processorVersion,
    @Schema(description = "最近一次成功抓取时间，可为空") Instant fetchedAt,
    @Schema(description = "已尝试次数") int attemptCount,
    @Schema(description = "下次自动重试时间，可为空") Instant nextAttemptAt,
    @Schema(description = "最近错误码，可为空") String lastErrorCode,
    @Schema(description = "当前状态是否允许再次请求重试") boolean retryable) {
}
