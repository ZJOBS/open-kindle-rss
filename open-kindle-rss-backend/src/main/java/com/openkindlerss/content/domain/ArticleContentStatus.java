package com.openkindlerss.content.domain;

/**
 * 条目正文处理状态。
 *
 * <p>状态与 {@code app.article_content.status} 的 CHECK 约束一致；过滤规则不改变本状态。
 *
 * @author zhangjie
 */
public enum ArticleContentStatus {
    /** 待抓取。 */
    PENDING,
    /** 已领取租约并正在抓取/提取。 */
    FETCHING,
    /** 已保存可读正文。 */
    READY,
    /** 已确认无法提取、无原文链接或达到最大尝试次数。 */
    UNAVAILABLE,
    /** 临时失败，等待退避后重试。 */
    RETRY_WAIT
}
