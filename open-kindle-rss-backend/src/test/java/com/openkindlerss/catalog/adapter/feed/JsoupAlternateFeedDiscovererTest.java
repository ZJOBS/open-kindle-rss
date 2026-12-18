package com.openkindlerss.catalog.adapter.feed;

import static org.assertj.core.api.Assertions.assertThat;

import com.openkindlerss.config.FeedFetchProperties;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class JsoupAlternateFeedDiscovererTest {

    @Test
    void discoversOnlyHttpAlternateFeedLinksResolvedAgainstPageUrl() {
        FeedFetchProperties properties = new FeedFetchProperties();
        JsoupAlternateFeedDiscoverer discoverer = new JsoupAlternateFeedDiscoverer(properties);
        String html = """
                <html><head>
                  <link rel="alternate" type="application/rss+xml" href="/feed.xml">
                  <link rel="alternate" type="application/atom+xml" href="https://other.example/atom.xml">
                  <link rel="alternate" type="application/rss+xml" href="/feed.xml">
                  <link rel="stylesheet" type="text/css" href="/style.css">
                  <link rel="alternate" type="application/rss+xml" href="javascript:alert(1)">
                  <link rel="alternate" type="application/rss+xml" href="ftp://example.com/feed">
                </head><body></body></html>
                """;

        List<URI> feeds = discoverer.discover(
                URI.create("https://site.example/blog/index.html"),
                html.getBytes(StandardCharsets.UTF_8));

        assertThat(feeds).containsExactly(
                URI.create("https://site.example/feed.xml"),
                URI.create("https://other.example/atom.xml"));
    }

    @Test
    void respectsMaximumCandidateCount() {
        FeedFetchProperties properties = new FeedFetchProperties();
        properties.setMaxAlternateFeeds(2);
        JsoupAlternateFeedDiscoverer discoverer = new JsoupAlternateFeedDiscoverer(properties);
        String html = """
                <html><head>
                  <link rel="alternate" type="application/rss+xml" href="/1.xml">
                  <link rel="alternate" type="application/rss+xml" href="/2.xml">
                  <link rel="alternate" type="application/rss+xml" href="/3.xml">
                </head></html>
                """;

        assertThat(discoverer.discover(
                        URI.create("https://site.example/"),
                        html.getBytes(StandardCharsets.UTF_8)))
                .hasSize(2);
    }
}
