package com.openkindlerss.content.adapter.fetch;

import com.openkindlerss.catalog.application.FeedFetcher;
import com.openkindlerss.catalog.application.FetchedDocument;
import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.content.application.ArticleDocument;
import com.openkindlerss.content.application.ArticleFetcher;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * 受限正文抓取适配器。
 *
 * <p>网络请求委托给 {@link FeedFetcher}，复用公网地址策略、连接时 DNS 二次校验、
 * 重定向逐跳校验、TLS 校验、超时和响应体上限；本适配器负责 HTML 内容类型白名单检查
 * 与正文错误码映射，避免把 Feed 诊断码直接暴露到正文状态。
 *
 * @author zhangjie
 */
@Component
public class SafeArticleFetcher implements ArticleFetcher {

    private static final Set<String> SUPPORTED_TYPES = Set.of("text/html", "application/xhtml+xml");

    private final FeedFetcher delegate;

    public SafeArticleFetcher(FeedFetcher delegate) {
        this.delegate = delegate;
    }

    @Override
    public ArticleDocument fetch(URI uri) {
        try {
            FetchedDocument document = delegate.fetch(uri);
            String mime = normalizeContentType(document.contentType());
            if (!SUPPORTED_TYPES.contains(mime)) {
                throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "ARTICLE_UNSUPPORTED_TYPE",
                    "Article content type is not supported.",
                    false);
            }
            return new ArticleDocument(document.finalUri(), mime, document.body());
        } catch (ApiException exception) {
            throw translate(exception);
        }
    }

    private static String normalizeContentType(String contentType) {
        if (contentType == null) {
            return "";
        }
        int semicolon = contentType.indexOf(';');
        String mime = semicolon >= 0 ? contentType.substring(0, semicolon) : contentType;
        return mime.strip().toLowerCase(Locale.ROOT);
    }

    private static ApiException translate(ApiException exception) {
        String code = switch (exception.getCode()) {
            case "INVALID_FEED_URL" -> "INVALID_ARTICLE_URL";
            case "FEED_URL_BLOCKED" -> "ARTICLE_BLOCKED";
            case "FEED_TOO_LARGE" -> "ARTICLE_TOO_LARGE";
            case "FEED_HTTP_ERROR" -> "ARTICLE_HTTP_ERROR";
            case "FEED_TIMEOUT" -> "ARTICLE_TIMEOUT";
            case "FEED_DNS_FAILED" -> "ARTICLE_DNS_FAILED";
            case "FEED_TLS_FAILED" -> "ARTICLE_TLS_FAILED";
            case "FEED_REDIRECT_INVALID" -> "ARTICLE_REDIRECT_INVALID";
            case "FEED_REDIRECT_LIMIT" -> "ARTICLE_REDIRECT_LIMIT";
            case "FEED_FETCH_FAILED" -> "ARTICLE_FETCH_FAILED";
            default -> exception.getCode();
        };
        return new ApiException(
            exception.getStatus(),
            code,
            "Article could not be fetched.",
            exception.isRetryable(),
            exception.getRetryAfterSeconds());
    }
}
