package com.openkindlerss.catalog.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.openkindlerss.catalog.adapter.feed.RomeFeedParser;
import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.FeedFetchProperties;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class FeedDiscoveryServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-18T00:00:00Z");
    private static final String RSS = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"><channel>
              <title>Example Feed</title>
              <link>https://example.com/</link>
              <description>Example description</description>
              <language>en</language>
            </channel></rss>
            """;

    private final FeedSourceStore store = mock(FeedSourceStore.class);
    private final FeedFetcher fetcher = mock(FeedFetcher.class);
    private final AlternateFeedDiscoverer alternateDiscoverer = mock(AlternateFeedDiscoverer.class);
    private final FeedFetchProperties properties = new FeedFetchProperties();
    private final FeedUrlPolicy urlPolicy = new FeedUrlPolicy(
            properties,
            host -> {
                if (host.endsWith(".example.test")) {
                    return List.of(InetAddress.getByName("93.184.216.34"));
                }
                throw new java.net.UnknownHostException(host);
            });
    private final RomeFeedParser parser = new RomeFeedParser();
    private FeedDiscoveryService service;

    @BeforeEach
    void setUp() {
        service = new FeedDiscoveryService(
                urlPolicy,
                fetcher,
                parser,
                alternateDiscoverer,
                store,
                properties,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void discoversDirectFeedAndUpsertsCatalogSourceWithoutSubscription() {
        URI feedUri = URI.create("https://feeds.example.test/rss");
        when(fetcher.fetch(feedUri))
                .thenReturn(document(feedUri, "application/rss+xml", RSS));
        FeedSourceInfo source = source(UUID.randomUUID(), feedUri.toString());
        when(store.upsertDiscovered(any(), eq(NOW)))
                .thenReturn(new FeedSourceStore.UpsertResult(source, true));

        DiscoveredFeed result = service.discover("https://feeds.example.test/rss");

        assertThat(result.created()).isTrue();
        assertThat(result.source().id()).isEqualTo(source.id());
        ArgumentCaptor<FeedSourceMetadata> metadata = ArgumentCaptor.forClass(FeedSourceMetadata.class);
        verify(store).upsertDiscovered(metadata.capture(), eq(NOW));
        assertThat(metadata.getValue().feedUrl()).isEqualTo(feedUri.toString());
        assertThat(metadata.getValue().title()).isEqualTo("Example Feed");
        assertThat(metadata.getValue().siteUrl()).isEqualTo("https://example.com/");
        assertThat(metadata.getValue().description()).isEqualTo("Example description");
        assertThat(metadata.getValue().language()).isEqualTo("en");
    }

    @Test
    void followsHtmlAlternateLinkAndStoresFinalRedirectUrl() {
        URI pageUri = URI.create("https://site.example.test/");
        URI candidate = URI.create("https://site.example.test/feed.xml");
        URI finalUri = URI.create("https://cdn.example.test/rss");
        String html = """
                <html><head>
                  <link rel="alternate" type="application/rss+xml" href="/feed.xml">
                </head></html>
                """;
        when(fetcher.fetch(pageUri)).thenReturn(document(pageUri, "text/html", html));
        when(alternateDiscoverer.discover(eq(pageUri), any()))
                .thenReturn(List.of(candidate));
        when(fetcher.fetch(candidate)).thenReturn(document(finalUri, "application/rss+xml", RSS));
        FeedSourceInfo source = source(UUID.randomUUID(), finalUri.toString());
        when(store.upsertDiscovered(any(), eq(NOW)))
                .thenReturn(new FeedSourceStore.UpsertResult(source, false));

        DiscoveredFeed result = service.discover("https://site.example.test/");

        assertThat(result.created()).isFalse();
        ArgumentCaptor<FeedSourceMetadata> metadata = ArgumentCaptor.forClass(FeedSourceMetadata.class);
        verify(store).upsertDiscovered(metadata.capture(), eq(NOW));
        assertThat(metadata.getValue().feedUrl()).isEqualTo(finalUri.toString());
    }

    @Test
    void returnsNotFoundWhenHtmlHasNoValidAlternateFeed() {
        URI pageUri = URI.create("https://site.example.test/");
        when(fetcher.fetch(pageUri)).thenReturn(document(pageUri, "text/html", "<html></html>"));
        when(alternateDiscoverer.discover(eq(pageUri), any())).thenReturn(List.of());

        assertApiError(
                () -> service.discover("https://site.example.test/"),
                "FEED_NOT_FOUND",
                422);
        verifyNoInteractions(store);
    }

    @Test
    void returnsParseFailedForMalformedNonHtmlFeed() {
        URI feedUri = URI.create("https://feeds.example.test/broken");
        when(fetcher.fetch(feedUri))
                .thenReturn(document(feedUri, "application/xml", "<rss><channel>"));

        assertApiError(
                () -> service.discover("https://feeds.example.test/broken"),
                "FEED_PARSE_FAILED",
                422);
        verifyNoInteractions(store);
    }

    @Test
    void rejectsInvalidUrlWithoutFetching() {
        assertApiError(() -> service.discover("ftp://feeds.example.test/rss"), "INVALID_FEED_URL", 400);
        assertApiError(() -> service.discover("https://localhost/rss"), "FEED_URL_BLOCKED", 400);
        verifyNoInteractions(fetcher, store);
    }

    private static FetchedDocument document(URI uri, String contentType, String body) {
        return new FetchedDocument(
                uri, contentType, body.getBytes(StandardCharsets.UTF_8), 200);
    }

    private static FeedSourceInfo source(UUID id, String feedUrl) {
        return new FeedSourceInfo(
                id,
                feedUrl,
                "https://example.com/",
                "Example Feed",
                "Example description",
                "en",
                "ACTIVE",
                "IDLE",
                null,
                NOW,
                0,
                null,
                NOW,
                NOW);
    }

    private static void assertApiError(
            org.assertj.core.api.ThrowableAssert.ThrowingCallable callable, String code, int status) {
        assertThatThrownBy(callable)
                .isInstanceOf(ApiException.class)
                .satisfies(exception -> {
                    ApiException api = (ApiException) exception;
                    assertThat(api.getCode()).isEqualTo(code);
                    assertThat(api.getStatus().value()).isEqualTo(status);
                });
    }
}
