package com.openkindlerss.content.application;

import java.util.Optional;

/**
 * 正文图片受限抓取与安全重编码端口。
 *
 * <p>实现必须复用受限 HTTP 抓取策略（SSRF/重定向/超时/响应体限制），仅接受并重新编码
 * JPEG/PNG；任何不支持、超限或失败情况返回空，不抛出包含远端地址或响应内容的异常。
 *
 * @author zhangjie
 */
public interface ArticleImageFetcher {

    /**
     * 抓取并校验单张图片。
     *
     * @param sourceUrl 净化正文中的绝对 HTTP(S) 图片地址
     * @return 可嵌入 EPUB 的安全图片；不符合条件或获取失败时返回空
     */
    Optional<ArticleImage> fetch(String sourceUrl);
}
