package com.openkindlerss.delivery.application;

import com.openkindlerss.delivery.domain.DeliveryItemContentSource;
import com.openkindlerss.library.application.WindowEntryCandidate;

/**
 * 批次快照与预览共用的内容选择结果，保证“优先 READY 净化 HTML，否则安全摘要”的语义一致。
 *
 * @param source  内容来源
 * @param content 写入快照或用于估算的文本；FULL_TEXT 时为净化 HTML，SUMMARY 时为空安全处理的摘要
 * @author zhangjie
 */
public record DeliverySelectedContent(DeliveryItemContentSource source, String content) {

    /**
     * 从窗口候选条目选择内容：仅当 {@code article_content.status=READY} 且净化 HTML 非空白时使用正文，
     * 否则使用条目的安全摘要，不读取非 READY 正文字段或原始抓取 HTML。
     */
    public static DeliverySelectedContent from(WindowEntryCandidate candidate) {
        String sanitizedHtml = candidate.sanitizedHtml();
        if (sanitizedHtml != null && !sanitizedHtml.isBlank()) {
            return new DeliverySelectedContent(DeliveryItemContentSource.FULL_TEXT, sanitizedHtml);
        }
        String summary = candidate.entry().summary();
        return new DeliverySelectedContent(
            DeliveryItemContentSource.SUMMARY, summary == null ? "" : summary);
    }
}
