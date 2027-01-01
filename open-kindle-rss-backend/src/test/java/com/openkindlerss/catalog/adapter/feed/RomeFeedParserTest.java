package com.openkindlerss.catalog.adapter.feed;

import static org.assertj.core.api.Assertions.assertThat;

import com.openkindlerss.catalog.application.ParsedFeed;
import com.openkindlerss.catalog.domain.FeedFormat;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import org.junit.jupiter.api.Test;

class RomeFeedParserTest {

    private final RomeFeedParser parser = new RomeFeedParser();

    @Test
    void parsesRssTwoPointZero() {
        String rss = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0">
              <channel>
                <title>Example Feed</title>
                <link>https://example.com/</link>
                <description>Feed description</description>
                <language>en-us</language>
                <item>
                  <title>First</title>
                  <link>https://example.com/1</link>
                </item>
              </channel>
            </rss>
            """;
        Optional<ParsedFeed> parsed = parse(rss, "application/rss+xml");

        assertThat(parsed).isPresent();
        assertThat(parsed.get().title()).isEqualTo("Example Feed");
        assertThat(parsed.get().siteUrl()).isEqualTo("https://example.com/");
        assertThat(parsed.get().description()).isEqualTo("Feed description");
        assertThat(parsed.get().language()).isEqualTo("en-us");
        assertThat(parsed.get().format()).isEqualTo(FeedFormat.RSS);
        assertThat(parsed.get().entryCount()).isEqualTo(1);
    }

    @Test
    void mapsRssEntryFieldsAndDates() {
        String rss = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0">
              <channel>
                <title>Entry Fields</title>
                <link>https://example.com/</link>
                <item>
                  <guid>item-42</guid>
                  <title>Mapped Item</title>
                  <link>https://example.com/articles/42</link>
                  <author>alice@example.com (Alice)</author>
                  <description>Item summary</description>
                  <pubDate>Thu, 01 Jan 2026 00:00:00 GMT</pubDate>
                </item>
                <item>
                  <title>No Date Item</title>
                  <link>https://example.com/articles/43</link>
                </item>
              </channel>
            </rss>
            """;
        ParsedFeed parsed = parse(rss, "application/rss+xml").orElseThrow();

        assertThat(parsed.entries()).hasSize(2);
        var first = parsed.entries().get(0);
        assertThat(first.externalId()).isEqualTo("item-42");
        assertThat(first.canonicalUrl()).isEqualTo("https://example.com/articles/42");
        assertThat(first.title()).isEqualTo("Mapped Item");
        assertThat(first.author()).isEqualTo("alice@example.com (Alice)");
        assertThat(first.summary()).isEqualTo("Item summary");
        assertThat(first.publishedAt())
            .isEqualTo(java.time.Instant.parse("2026-01-01T00:00:00Z"));
        var second = parsed.entries().get(1);
        // Rome 在 RSS item 缺少 guid 时会把 link 作为 uri 返回；规范化层仍按 GUID→URL 顺序去重。
        assertThat(second.externalId()).isEqualTo("https://example.com/articles/43");
        assertThat(second.publishedAt()).isNull();
        assertThat(second.updatedAt()).isNull();
    }

    @Test
    void parsesAtom() {
        String atom = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <title>Atom Example</title>
              <link href="https://example.com/"/>
              <id>urn:uuid:60a76c80-d399-11d9-b93C-0003939e0af6</id>
              <updated>2026-01-01T00:00:00Z</updated>
              <entry>
                <title>Entry</title>
                <id>urn:uuid:1225c695-cfb8-4ebb-aaaa-80da344efa6a</id>
                <updated>2026-01-01T00:00:00Z</updated>
                <summary>Summary</summary>
              </entry>
            </feed>
            """;
        Optional<ParsedFeed> parsed = parse(atom, "application/atom+xml");

        assertThat(parsed).isPresent();
        assertThat(parsed.get().title()).isEqualTo("Atom Example");
        assertThat(parsed.get().format()).isEqualTo(FeedFormat.ATOM);
        assertThat(parsed.get().entryCount()).isEqualTo(1);
        var entry = parsed.get().entries().get(0);
        assertThat(entry.externalId())
            .isEqualTo("urn:uuid:1225c695-cfb8-4ebb-aaaa-80da344efa6a");
        assertThat(entry.title()).isEqualTo("Entry");
        assertThat(entry.summary()).isEqualTo("Summary");
        assertThat(entry.publishedAt())
            .isEqualTo(java.time.Instant.parse("2026-01-01T00:00:00Z"));
        assertThat(entry.updatedAt())
            .isEqualTo(java.time.Instant.parse("2026-01-01T00:00:00Z"));
    }

    @Test
    void parsesChineseTextUsingResponseCharset() {
        String rss = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0">
              <channel>
                <title>钛媒体：引领未来商业与生活新知</title>
                <link>https://www.tmtpost.com/</link>
                <description>中文描述</description>
                <item>
                  <title>中文标题</title>
                  <link>https://www.tmtpost.com/1.html</link>
                  <description>中文摘要</description>
                </item>
              </channel>
            </rss>
            """;
        ParsedFeed parsed = parse(rss, "text/xml; charset=UTF-8").orElseThrow();

        assertThat(parsed.title()).isEqualTo("钛媒体：引领未来商业与生活新知");
        assertThat(parsed.description()).isEqualTo("中文描述");
        assertThat(parsed.entries().get(0).title()).isEqualTo("中文标题");
        assertThat(parsed.entries().get(0).summary()).isEqualTo("中文摘要");
    }

    @Test
    void malformedXmlAndHtmlAreNotFeeds() {
        assertThat(parse("<rss><channel>", "application/xml")).isEmpty();
        assertThat(parse("<!doctype html><html><head><title>x</title></head></html>", "text/html"))
            .isEmpty();
        assertThat(parser.parse(URI.create("https://example.com/feed"), null, new byte[0]))
            .isEmpty();
    }

    @Test
    void rejectsDoctypesToPreventXxe() {
        String xxe = """
            <?xml version="1.0"?>
            <!DOCTYPE foo [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            <rss version="2.0"><channel><title>&xxe;</title></channel></rss>
            """;
        assertThat(parse(xxe, "application/rss+xml")).isEmpty();
    }

    private Optional<ParsedFeed> parse(String body, String contentType) {
        return parser.parse(
            URI.create("https://example.com/feed"),
            contentType,
            body.getBytes(StandardCharsets.UTF_8));
    }
}
