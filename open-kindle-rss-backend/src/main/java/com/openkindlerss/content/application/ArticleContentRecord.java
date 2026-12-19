package com.openkindlerss.content.application;

import com.openkindlerss.content.domain.ArticleContentStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * 已持久化的条目正文快照。
 *
 * @param feedEntryId      条目主键
 * @param status           正文状态
 * @param sanitizedHtml    净化后的正文 HTML，非 READY 时可能为空
 * @param plainText        正文纯文本，可空
 * @param extractorName    提取器名称，可空
 * @param processorVersion 处理管线版本，可空
 * @param fetchedAt        最近一次成功抓取时间，可空
 * @param attemptCount     已尝试次数
 * @param nextAttemptAt    下次重试时间，可空
 * @param lastErrorCode    最近错误码，可空
 * @param updatedAt        最近更新时间
 * @author zhangjie
 */
public record ArticleContentRecord(
    UUID feedEntryId,
    ArticleContentStatus status,
    String sanitizedHtml,
    String plainText,
    String extractorName,
    String processorVersion,
    Instant fetchedAt,
    int attemptCount,
    Instant nextAttemptAt,
    String lastErrorCode,
    Instant updatedAt) {
}
