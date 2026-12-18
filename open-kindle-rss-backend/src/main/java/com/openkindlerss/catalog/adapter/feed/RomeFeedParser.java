package com.openkindlerss.catalog.adapter.feed;

import com.openkindlerss.catalog.application.FeedParser;
import com.openkindlerss.catalog.application.ParsedFeed;
import com.openkindlerss.catalog.domain.FeedFormat;
import com.rometools.rome.feed.synd.SyndFeed;
import com.rometools.rome.io.SyndFeedInput;
import com.rometools.rome.io.XmlReader;

import java.io.ByteArrayInputStream;
import java.net.URI;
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
            return Optional.of(new ParsedFeed(
                blankToNull(feed.getTitle()),
                blankToNull(feed.getLink()),
                blankToNull(feed.getDescription()),
                blankToNull(feed.getLanguage()),
                formatOf(feed.getFeedType()),
                feed.getEntries() == null ? 0 : feed.getEntries().size()));
        } catch (Exception exception) {
            log.debug("Feed parse failed type={}", exception.getClass().getSimpleName());
            return Optional.empty();
        }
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

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
