package com.openkindlerss.catalog.application;

import java.net.URI;

/**
 * 抓取到的 HTTP 文档。
 *
 * <p>响应体是不可信输入，调用方必须在解析前执行大小和类型限制。
 *
 * @author zhangjie
 * @param finalUri      跟随重定向后的最终地址
 * @param contentType   响应 Content-Type，可空
 * @param body          受限长度的响应体
 * @param statusCode    最终 HTTP 状态码
 * @param etag          响应 ETag，可空
 * @param lastModified  响应 Last-Modified，可空
 * @param notModified   服务端是否返回 304 Not Modified
 */
public record FetchedDocument(
    URI finalUri,
    String contentType,
    byte[] body,
    int statusCode,
    String etag,
    String lastModified,
    boolean notModified) {

    /**
     * 兼容非条件请求的构造器。
     */
    public FetchedDocument(URI finalUri, String contentType, byte[] body, int statusCode) {
        this(finalUri, contentType, body, statusCode, null, null, statusCode == 304);
    }

    @Override
    public String toString() {
        return "FetchedDocument[finalUri=" + finalUri
            + ", contentType=" + contentType
            + ", bodyLength=" + (body == null ? 0 : body.length)
            + ", statusCode=" + statusCode
            + ", notModified=" + notModified + "]";
    }
}
