package com.openkindlerss.library.application;

import java.time.Instant;
import java.util.UUID;

/**
 * 投递窗口候选条目：元数据、可用正文纯文本与净化后的 HTML。
 *
 * <p>正文字段仅在 {@code article_content.status='READY'} 时返回，不回退到摘要或原始抓取 HTML；
 * 窗口归属时间使用 {@code COALESCE(published_at, first_seen_at)}（V-06 候选实现）。
 *
 * @param entry         条目元数据
 * @param bodyText      仅 READY 状态下的正文纯文本，否则为 null
 * @param sanitizedHtml 仅 READY 状态下的净化 HTML，否则为 null
 * @author zhangjie
 */
public record WindowEntryCandidate(
    EntrySummary entry,
    String bodyText,
    String sanitizedHtml) {
}
