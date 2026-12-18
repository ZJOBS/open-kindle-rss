package com.openkindlerss.catalog.adapter.fetch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openkindlerss.catalog.application.FeedUrlPolicy;
import com.openkindlerss.catalog.application.FetchedDocument;
import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.FeedFetchProperties;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;
import org.apache.hc.core5.http.io.entity.InputStreamEntity;
import org.junit.jupiter.api.Test;

class SafeFeedFetcherTest {

    private final FeedFetchProperties properties = new FeedFetchProperties();
    private final FeedUrlPolicy urlPolicy = new FeedUrlPolicy(
            properties,
            host -> switch (host) {
                case "public.example", "cdn.example" -> List.of(InetAddress.getByName("93.184.216.34"));
                case "private.example" -> List.of(InetAddress.getByName("10.0.0.8"));
                default -> throw new java.net.UnknownHostException(host);
            });

    @Test
    void followsRedirectAfterRevalidatingEachTarget() {
        properties.setMaxRedirects(2);
        SafeFeedFetcher fetcher = new SafeFeedFetcher(
                properties,
                urlPolicy,
                uri -> switch (uri.toString()) {
                    case "https://public.example/start" -> new SafeFeedFetcher.RawResponse(
                            302, "https://cdn.example/feed.xml", null, null);
                    case "https://cdn.example/feed.xml" -> new SafeFeedFetcher.RawResponse(
                            200,
                            null,
                            "application/rss+xml",
                            "ok".getBytes(StandardCharsets.UTF_8));
                    default -> throw new AssertionError("unexpected URI " + uri);
                });

        FetchedDocument document = fetcher.fetch(URI.create("https://public.example/start"));

        assertThat(document.finalUri()).isEqualTo(URI.create("https://cdn.example/feed.xml"));
        assertThat(document.statusCode()).isEqualTo(200);
        assertThat(new String(document.body(), StandardCharsets.UTF_8)).isEqualTo("ok");
    }

    @Test
    void rejectsRedirectToPrivateAddressAndHttpsDowngrade() {
        SafeFeedFetcher privateTarget = new SafeFeedFetcher(
                properties,
                urlPolicy,
                uri -> new SafeFeedFetcher.RawResponse(
                        302, "https://private.example/feed", null, null));
        assertApiError(
                () -> privateTarget.fetch(URI.create("https://public.example/start")),
                "FEED_URL_BLOCKED",
                400);

        SafeFeedFetcher downgrade = new SafeFeedFetcher(
                properties,
                urlPolicy,
                uri -> new SafeFeedFetcher.RawResponse(
                        302, "http://public.example/feed", null, null));
        assertApiError(
                () -> downgrade.fetch(URI.create("https://public.example/start")),
                "FEED_URL_BLOCKED",
                400);
    }

    @Test
    void enforcesRedirectLimitAndMapsHttpErrors() {
        properties.setMaxRedirects(1);
        SafeFeedFetcher redirectLoop = new SafeFeedFetcher(
                properties,
                urlPolicy,
                uri -> new SafeFeedFetcher.RawResponse(
                        302, "https://public.example/next", null, null));
        assertApiError(
                () -> redirectLoop.fetch(URI.create("https://public.example/start")),
                "FEED_REDIRECT_LIMIT",
                502);

        SafeFeedFetcher notFound = new SafeFeedFetcher(
                properties,
                urlPolicy,
                uri -> new SafeFeedFetcher.RawResponse(404, null, "text/html", null));
        assertApiError(
                () -> notFound.fetch(URI.create("https://public.example/start")),
                "FEED_HTTP_ERROR",
                502,
                false);

        SafeFeedFetcher serverError = new SafeFeedFetcher(
                properties,
                urlPolicy,
                uri -> new SafeFeedFetcher.RawResponse(503, null, "text/html", null));
        assertApiError(
                () -> serverError.fetch(URI.create("https://public.example/start")),
                "FEED_HTTP_ERROR",
                502,
                true);
    }

    @Test
    void blocksPrivateInitialTargetBeforeExecutorRuns() {
        SafeFeedFetcher fetcher = new SafeFeedFetcher(
                properties,
                urlPolicy,
                uri -> {
                    throw new AssertionError("executor must not be called");
                });
        assertApiError(
                () -> fetcher.fetch(URI.create("https://private.example/feed")),
                "FEED_URL_BLOCKED",
                400);
    }

    @Test
    void mapsBlockedDnsAndTimeoutFromExecutor() {
        SafeFeedFetcher blocked = new SafeFeedFetcher(
                properties,
                urlPolicy,
                uri -> {
                    throw new BlockedAddressException("public.example");
                });
        assertApiError(
                () -> blocked.fetch(URI.create("https://public.example/start")),
                "FEED_URL_BLOCKED",
                400);

        SafeFeedFetcher timeout = new SafeFeedFetcher(
                properties,
                urlPolicy,
                uri -> {
                    throw new java.net.SocketTimeoutException("slow");
                });
        assertApiError(
                () -> timeout.fetch(URI.create("https://public.example/start")),
                "FEED_TIMEOUT",
                504,
                true);
    }

    @Test
    void rejectsOversizedResponseByDeclaredLengthAndStreamingBytes() throws IOException {
        properties.setMaxResponseBytes(16);
        SafeFeedFetcher fetcher = new SafeFeedFetcher(properties, urlPolicy, uri -> null);

        ByteArrayEntity declaredTooLarge =
                new ByteArrayEntity(new byte[32], ContentType.APPLICATION_OCTET_STREAM);
        assertThatThrownBy(() -> fetcher.readLimited(declaredTooLarge))
                .isInstanceOf(ApiException.class)
                .satisfies(exception -> {
                    ApiException api = (ApiException) exception;
                    assertThat(api.getCode()).isEqualTo("FEED_TOO_LARGE");
                    assertThat(api.getStatus().value()).isEqualTo(422);
                });

        ByteArrayEntity exactLimit =
                new ByteArrayEntity("1234567890123456".getBytes(StandardCharsets.UTF_8), ContentType.APPLICATION_OCTET_STREAM);
        assertThat(new String(fetcher.readLimited(exactLimit), StandardCharsets.UTF_8))
                .isEqualTo("1234567890123456");

        // 未知 Content-Length 时按实际读取字节数执行上限，防止分块响应绕过。
        InputStreamEntity unknownLength = new InputStreamEntity(
                new ByteArrayInputStream(new byte[32]), ContentType.APPLICATION_OCTET_STREAM);
        assertThatThrownBy(() -> fetcher.readLimited(unknownLength))
                .isInstanceOf(ApiException.class)
                .satisfies(exception -> assertThat(((ApiException) exception).getCode())
                        .isEqualTo("FEED_TOO_LARGE"));
    }

    private static void assertApiError(
            org.assertj.core.api.ThrowableAssert.ThrowingCallable callable,
            String code,
            int status) {
        assertApiError(callable, code, status, null);
    }

    private static void assertApiError(
            org.assertj.core.api.ThrowableAssert.ThrowingCallable callable,
            String code,
            int status,
            Boolean retryable) {
        assertThatThrownBy(callable)
                .isInstanceOf(ApiException.class)
                .satisfies(exception -> {
                    ApiException api = (ApiException) exception;
                    assertThat(api.getCode()).isEqualTo(code);
                    assertThat(api.getStatus().value()).isEqualTo(status);
                    if (retryable != null) {
                        assertThat(api.isRetryable()).isEqualTo(retryable);
                    }
                });
    }
}
