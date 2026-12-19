package com.openkindlerss.content.application;

import java.util.UUID;

/**
 * 已领取正文抓取租约的条目。
 *
 * @param entryId      条目主键
 * @param canonicalUrl 原文链接，可空
 * @param entryTitle   条目标题，用于诊断和兜底
 * @param attemptCount 本次领取后的尝试次数
 * @author zhangjie
 */
public record ArticleFetchTarget(
    UUID entryId,
    String canonicalUrl,
    String entryTitle,
    int attemptCount) {
}
