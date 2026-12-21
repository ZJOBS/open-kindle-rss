package com.openkindlerss.library.application;

/**
 * 过滤规则预览使用的候选条目：元数据与可用正文纯文本。
 *
 * @param entry    当前用户订阅可见的条目元数据
 * @param bodyText 仅当正文状态为 READY 时的纯文本，否则为 null
 * @author zhangjie
 */
public record FilterCandidate(EntrySummary entry, String bodyText) {
}
