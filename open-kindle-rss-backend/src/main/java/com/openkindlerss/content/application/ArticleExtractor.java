package com.openkindlerss.content.application;

import java.net.URI;
import java.util.Optional;

/**
 * 正文提取与净化端口。
 *
 * @author zhangjie
 */
public interface ArticleExtractor {

    /**
     * 从 HTML 中提取可读正文并执行 allowlist 净化。
     *
     * @param baseUri 响应最终地址，用于把相对链接/图片地址转为绝对地址
     * @param html    原始 HTML 字节，编码由解析器按 BOM/meta 探测
     * @return 提取结果；正文为空或低于最小长度时返回空
     * @throws com.openkindlerss.common.web.ApiException 当净化结果超过大小限制时
     */
    Optional<ExtractedArticle> extract(URI baseUri, byte[] html);

    /**
     * 提取结果。
     *
     * @param sanitizedHtml 净化后的安全 HTML
     * @param plainText     纯文本正文
     * @param extractorName 提取器标识
     */
    record ExtractedArticle(String sanitizedHtml, String plainText, String extractorName) {
    }
}
