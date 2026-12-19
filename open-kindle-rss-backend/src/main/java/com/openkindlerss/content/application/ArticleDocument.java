package com.openkindlerss.content.application;

import java.net.URI;

/**
 * 抓取到的 HTML 文档；响应体是不可信输入，调用方必须执行净化与长度限制。
 *
 * @param finalUri    跟随重定向后的最终地址
 * @param contentType 响应 MIME 类型
 * @param body        受限长度的原始响应体
 * @author zhangjie
 */
public record ArticleDocument(URI finalUri, String contentType, byte[] body) {

    @Override
    public String toString() {
        return "ArticleDocument[finalUri=" + finalUri
            + ", contentType=" + contentType
            + ", bodyLength=" + (body == null ? 0 : body.length) + "]";
    }
}
