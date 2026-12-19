package com.openkindlerss.content.adapter.fetch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openkindlerss.catalog.application.FeedFetcher;
import com.openkindlerss.catalog.application.FetchedDocument;
import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.content.application.ArticleDocument;

import java.net.URI;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class SafeArticleFetcherTest {

    private static final URI URL = URI.create("https://articles.example.test/post");

    @Test
    void returnsHtmlDocumentForSupportedTypes() {
        FeedFetcher delegate = uri -> new FetchedDocument(
            uri, "text/html; charset=utf-8", "<p>ok</p>".getBytes(StandardCharsets.UTF_8), 200);
        SafeArticleFetcher fetcher = new SafeArticleFetcher(delegate);

        ArticleDocument document = fetcher.fetch(URL);

        assertThat(document.contentType()).isEqualTo("text/html");
        assertThat(new String(document.body(), StandardCharsets.UTF_8)).isEqualTo("<p>ok</p>");
        assertThat(document.toString()).doesNotContain("<p>ok</p>");
    }

    @Test
    void rejectsUnsupportedContentType() {
        FeedFetcher delegate = uri -> new FetchedDocument(
            uri, "application/pdf", "%PDF".getBytes(StandardCharsets.UTF_8), 200);
        SafeArticleFetcher fetcher = new SafeArticleFetcher(delegate);

        assertThatThrownBy(() -> fetcher.fetch(URL))
            .isInstanceOfSatisfying(ApiException.class, exception -> {
                assertThat(exception.getCode()).isEqualTo("ARTICLE_UNSUPPORTED_TYPE");
                assertThat(exception.isRetryable()).isFalse();
            });
    }

    @Test
    void mapsFeedErrorCodesAndRetryability() {
        FeedFetcher delegate = uri -> {
            throw new ApiException(
                HttpStatus.BAD_GATEWAY, "FEED_TIMEOUT", "Feed timed out.", true);
        };
        SafeArticleFetcher fetcher = new SafeArticleFetcher(delegate);

        assertThatThrownBy(() -> fetcher.fetch(URL))
            .isInstanceOfSatisfying(ApiException.class, exception -> {
                assertThat(exception.getCode()).isEqualTo("ARTICLE_TIMEOUT");
                assertThat(exception.isRetryable()).isTrue();
            });

        FeedFetcher blocked = uri -> {
            throw new ApiException(
                HttpStatus.BAD_REQUEST, "FEED_URL_BLOCKED", "Blocked.", false);
        };
        assertThatThrownBy(() -> new SafeArticleFetcher(blocked).fetch(URL))
            .isInstanceOfSatisfying(ApiException.class, exception -> {
                assertThat(exception.getCode()).isEqualTo("ARTICLE_BLOCKED");
                assertThat(exception.isRetryable()).isFalse();
            });
    }
}
