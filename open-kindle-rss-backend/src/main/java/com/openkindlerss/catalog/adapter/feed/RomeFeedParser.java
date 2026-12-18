package com.openkindlerss.catalog.adapter.feed;

import com.openkindlerss.catalog.application.FeedParser;
import com.openkindlerss.catalog.application.ParsedFeed;
import com.openkindlerss.catalog.application.ParsedFeedEntry;
import com.openkindlerss.catalog.domain.FeedFormat;
import com.rometools.rome.feed.synd.SyndContent;
import com.rometools.rome.feed.synd.SyndEntry;
import com.rometools.rome.feed.synd.SyndFeed;
import com.rometools.rome.feed.synd.SyndPerson;
import com.rometools.rome.io.SyndFeedInput;
import com.rometools.rome.io.XmlReader;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 基于 Rome 的 RSS 2.x、RDF/RSS 1.0 与 Atom 解析适配器。
 *
 * <p>解析前禁用 DOCTYPE，降低 XXE 风险；任何解析异常都视为“不是有效 Feed”，不向上抛出原始
 * XML 内容或解析堆栈，避免在错误响应中泄漏远端内容。
 *
 * @author zhangjie
 */
@Component
public class RomeFeedParser implements FeedParser {

    private static final Logger log = LoggerFactory.getLogger(RomeFeedParser.class);
    private static final int MAX_TITLE_LENGTH = 1000;
    private static final int MAX_AUTHOR_LENGTH = 500;
    private static final int MAX_SUMMARY_LENGTH = 10000;
    private static final int MAX_EXTERNAL_ID_LENGTH = 2048;
    private static final int MAX_URL_LENGTH = 2048;

    @Override
    public Optional<ParsedFeed> parse(URI baseUri, String contentType, byte[] body) {
        if (body == null || body.length == 0) {
            return Optional.empty();
        }
        try {
            SyndFeedInput input = new SyndFeedInput();
            // 禁止 DOCTYPE 和外部实体，避免 XML 实体扩展/XXE。
            input.setAllowDoctypes(false);
            SyndFeed feed;
            if (contentType == null || contentType.isBlank()) {
                feed = input.build(new XmlReader(new ByteArrayInputStream(body)));
            } else {
                feed = input.build(new XmlReader(new ByteArrayInputStream(body), contentType, false));
            }
            List<SyndEntry> rawEntries = feed.getEntries() == null ? List.of() : feed.getEntries();
            List<ParsedFeedEntry> entries = new ArrayList<>(rawEntries.size());
            for (SyndEntry entry : rawEntries) {
                entries.add(toEntry(entry));
            }
            return Optional.of(new ParsedFeed(
                blankToNull(feed.getTitle(), 500),
                blankToNull(feed.getLink(), MAX_URL_LENGTH),
                blankToNull(feed.getDescription(), 4000),
                blankToNull(feed.getLanguage(), 32),
                formatOf(feed.getFeedType()),
                entries.size(),
                entries));
        } catch (Exception exception) {
            log.debug("Feed parse failed type={}", exception.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private static ParsedFeedEntry toEntry(SyndEntry entry) {
        String externalId = blankToNull(entry.getUri(), MAX_EXTERNAL_ID_LENGTH);
        String canonicalUrl = blankToNull(entry.getLink(), MAX_URL_LENGTH);
        String title = blankToNull(entry.getTitle(), MAX_TITLE_LENGTH);
        String author = firstAuthor(entry);
        String summary = summaryOf(entry);
        Instant publishedAt = toInstant(entry.getPublishedDate());
        if (publishedAt == null) {
            publishedAt = toInstant(entry.getUpdatedDate());
        }
        Instant updatedAt = toInstant(entry.getUpdatedDate());
        return new ParsedFeedEntry(
            externalId, canonicalUrl, title, author, summary, publishedAt, updatedAt);
    }

    private static String firstAuthor(SyndEntry entry) {
        if (entry.getAuthors() != null) {
            for (SyndPerson person : entry.getAuthors()) {
                String name = blankToNull(person.getName(), MAX_AUTHOR_LENGTH);
                if (name != null) {
                    return name;
                }
            }
        }
        if (entry.getAuthor() != null) {
            return blankToNull(entry.getAuthor(), MAX_AUTHOR_LENGTH);
        }
        return null;
    }

    private static String summaryOf(SyndEntry entry) {
        if (entry.getDescription() != null) {
            String description = blankToNull(entry.getDescription().getValue(), MAX_SUMMARY_LENGTH);
            if (description != null) {
                return description;
            }
        }
        if (entry.getContents() != null) {
            for (SyndContent content : entry.getContents()) {
                String value = blankToNull(content.getValue(), MAX_SUMMARY_LENGTH);
                if (value != null) {
                    return value;
                }
            }
        }
        return null;
    }

    private static Instant toInstant(Date date) {
        return date == null ? null : date.toInstant();
    }

    private static FeedFormat formatOf(String feedType) {
        if (feedType == null) {
            return FeedFormat.UNKNOWN;
        }
        String normalized = feedType.toLowerCase(Locale.ROOT);
        if (normalized.contains("rss_1") || normalized.contains("rdf")) {
            return FeedFormat.RDF;
        }
        if (normalized.startsWith("atom")) {
            return FeedFormat.ATOM;
        }
        if (normalized.startsWith("rss")) {
            return FeedFormat.RSS;
        }
        return FeedFormat.UNKNOWN;
    }

    private static String blankToNull(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        String trimmed = value.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() <= maxLength ? trimmed : trimmed.substring(0, maxLength);
    }
}
