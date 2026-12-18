package com.openkindlerss.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import com.openkindlerss.catalog.application.FeedUrlPolicy;
import com.openkindlerss.catalog.application.HostResolver;
import com.openkindlerss.catalog.application.ParsedFeedEntry;
import com.openkindlerss.config.FeedFetchProperties;
import com.openkindlerss.ingestion.application.FeedEntryDraft;
import com.openkindlerss.ingestion.application.FeedEntryNormalizer;

import java.net.InetAddress;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

/**
 * 条目规范化与去重键单元测试，不访问网络或数据库。
 */
class FeedEntryNormalizerTest {

    private final FeedEntryNormalizer normalizer = new FeedEntryNormalizer(
        new FeedUrlPolicy(
            new FeedFetchProperties(),
            host -> List.of(InetAddress.getByName("93.184.216.34"))));

    private final UUID sourceId = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private final URI baseUri = URI.create("https://feeds.example.test/rss");

    @Test
    void prefersNormalizedGuidForDedupeKey() {
        ParsedFeedEntry raw = new ParsedFeedEntry(
            "  guid-1  ",
            "https://example.com/canonical",
            " Title ",
            "Author",
            "Summary",
            Instant.parse("2026-01-01T00:00:00Z"),
            null);

        Optional<FeedEntryDraft> draft = normalizer.normalize(sourceId, baseUri, raw);

        assertThat(draft).isPresent();
        assertThat(draft.get().dedupeKey())
            .isEqualTo(FeedEntryNormalizer.dedupeKey(
                sourceId, "guid-1", null, null, null))
            .startsWith("v1:guid:");
        assertThat(draft.get().externalId()).isEqualTo("guid-1");
        assertThat(draft.get().canonicalUrl()).isEqualTo("https://example.com/canonical");
        assertThat(draft.get().title()).isEqualTo("Title");
    }

    @Test
    void fallsBackToNormalizedUrlWhenGuidIsMissing() {
        ParsedFeedEntry raw = new ParsedFeedEntry(
            null,
            "/post/1#comments",
            "Title",
            null,
            null,
            Instant.parse("2026-01-02T00:00:00Z"),
            null);

        FeedEntryDraft draft = normalizer.normalize(sourceId, baseUri, raw).orElseThrow();

        assertThat(draft.dedupeKey()).startsWith("v1:url:");
        assertThat(draft.canonicalUrl()).isEqualTo("https://feeds.example.test/post/1");
        assertThat(draft.title()).isEqualTo("Title");
        assertThat(draft.publishedAt()).isEqualTo(Instant.parse("2026-01-02T00:00:00Z"));
    }

    @Test
    void blockedHostEntryUrlIsDroppedAndFallsBackToTitleHash() {
        ParsedFeedEntry raw = new ParsedFeedEntry(
            null,
            "http://localhost/internal",
            "Only Title",
            null,
            null,
            Instant.parse("2026-01-03T00:00:00Z"),
            null);

        FeedEntryDraft draft = normalizer.normalize(sourceId, baseUri, raw).orElseThrow();

        assertThat(draft.canonicalUrl()).isNull();
        assertThat(draft.dedupeKey()).startsWith("v1:fallback:");
        assertThat(draft.title()).isEqualTo("Only Title");
    }

    @Test
    void invalidEntryWithoutIdentityFieldsIsSkipped() {
        ParsedFeedEntry raw = new ParsedFeedEntry(
            "   ", "http://localhost/private", null, null, "only summary", null, null);

        assertThat(normalizer.normalize(sourceId, baseUri, raw)).isEmpty();
        assertThat(normalizer.normalize(sourceId, baseUri, null)).isEmpty();
    }

    @Test
    void fallbackKeyNormalizesWhitespaceAndCaseAndDependsOnSource() {
        String key1 = FeedEntryNormalizer.dedupeKey(
            sourceId,
            null,
            null,
            "  Mixed   CASE title ",
            Instant.parse("2026-01-04T00:00:00Z"));
        String key2 = FeedEntryNormalizer.dedupeKey(
            sourceId,
            null,
            null,
            "mixed case title",
            Instant.parse("2026-01-04T00:00:00Z"));
        String otherSource = FeedEntryNormalizer.dedupeKey(
            UUID.randomUUID(),
            null,
            null,
            "mixed case title",
            Instant.parse("2026-01-04T00:00:00Z"));

        assertThat(key1).isEqualTo(key2).startsWith("v1:fallback:");
        assertThat(key1).isNotEqualTo(otherSource);
    }
}
