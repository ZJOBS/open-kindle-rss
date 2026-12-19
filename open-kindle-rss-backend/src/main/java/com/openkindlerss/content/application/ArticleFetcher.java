package com.openkindlerss.content.application;

import java.net.URI;

/**
 * 受限正文抓取端口。
 *
 * <p>实现必须复用公网地址策略，禁止访问私网/回环/链路本地/元数据地址，并限制重定向、超时和响应体大小。
 *
 * @author zhangjie
 */
public interface ArticleFetcher {

    /**
     * 抓取 HTML 原文。
     *
     * @throws com.openkindlerss.common.web.ApiException 当类型不支持、被 SSRF 策略拒绝、超时、过大或 HTTP 失败时
     */
    ArticleDocument fetch(URI uri);
}
