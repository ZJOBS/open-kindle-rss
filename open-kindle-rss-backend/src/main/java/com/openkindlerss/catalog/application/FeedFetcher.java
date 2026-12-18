package com.openkindlerss.catalog.application;

import java.net.URI;

/**
 * 受限 HTTP 抓取端口。生产实现必须在连接时校验目标地址并限制重定向、超时和响应体大小。
 * @author zhangjie
 */
public interface FeedFetcher {

    /**
     * 抓取指定 HTTP/HTTPS 地址。
     *
     * @throws com.openkindlerss.common.web.ApiException 当目标被 SSRF 策略拒绝、超时、响应过大或 HTTP 失败时
     */
    FetchedDocument fetch(URI uri);

    /**
     * 携带条件请求头抓取指定地址；默认实现忽略 validators，供测试替身兼容旧接口。
     *
     * @param etag         上次响应的 ETag，可空
     * @param lastModified 上次响应的 Last-Modified，可空
     */
    default FetchedDocument fetch(URI uri, String etag, String lastModified) {
        return fetch(uri);
    }
}
