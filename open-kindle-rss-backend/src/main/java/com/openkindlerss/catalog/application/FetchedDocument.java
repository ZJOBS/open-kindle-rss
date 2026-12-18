package com.openkindlerss.catalog.application;

import java.net.URI;

/**
 * 抓取到的 HTTP 文档。
 *
 * <p>响应体是不可信输入，调用方必须在解析前执行大小和类型限制。
 *
 * @author zhangjie
 * @param finalUri    跟随重定向后的最终地址
 * @param contentType 响应 Content-Type，可空
 * @param body        受限长度的响应体
 * @param statusCode  最终 HTTP 状态码
 */
public record FetchedDocument(URI finalUri, String contentType, byte[] body, int statusCode) {

    @Override
    public String toString() {
        return "FetchedDocument[finalUri=" + finalUri
            + ", contentType=" + contentType
            + ", bodyLength=" + (body == null ? 0 : body.length)
            + ", statusCode=" + statusCode + "]";
    }
}
