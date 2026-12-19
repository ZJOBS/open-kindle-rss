package com.openkindlerss.content.application;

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
public record ArticleContentView(
    String status,
    String sanitizedHtml,
    String plainText,
    String extractorName,
    String processorVersion,
    Instant fetchedAt,
    int attemptCount,
    Instant nextAttemptAt,
    String lastErrorCode,
    boolean retryable) {
}
