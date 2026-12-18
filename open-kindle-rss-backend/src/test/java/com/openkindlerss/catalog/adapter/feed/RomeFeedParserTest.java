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
