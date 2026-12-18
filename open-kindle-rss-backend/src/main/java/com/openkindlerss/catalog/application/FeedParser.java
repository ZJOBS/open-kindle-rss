package com.openkindlerss.catalog.application;

import com.openkindlerss.catalog.domain.FeedFormat;

import java.net.URI;
import java.util.Optional;

/**
 * RSS/Atom 解析端口。解析失败时返回空，不把畸形 XML 或非 Feed 内容伪装成成功。
 * @author zhangjie
 */
public interface FeedParser {

    /**
     * 解析响应体；不是有效 Feed 时返回空。
     */
    Optional<ParsedFeed> parse(URI baseUri, String contentType, byte[] body);
}
