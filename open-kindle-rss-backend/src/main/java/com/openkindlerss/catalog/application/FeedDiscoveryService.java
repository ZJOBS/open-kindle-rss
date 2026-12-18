package com.openkindlerss.catalog.application;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.FeedFetchProperties;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 手动 URL 发现：安全抓取、RSS/Atom 解析、HTML 替代 feed 探测，并写入共享源目录。
 *
 * <p>本服务不创建订阅；发现成功后只 upsert FeedSource，用户仍需显式订阅。
 * 网络调用在数据库事务之外执行，避免长时间占用连接。
 */
@Service
public class FeedDiscoveryService {

    private static final Logger log = LoggerFactory.getLogger(FeedDiscoveryService.class);

    private final FeedUrlPolicy urlPolicy;
    private final FeedFetcher fetcher;
    private final FeedParser parser;
    private final AlternateFeedDiscoverer alternateDiscoverer;
    private final FeedSourceStore feedSources;
    private final FeedFetchProperties properties;
    private final Clock clock;

    public FeedDiscoveryService(
            FeedUrlPolicy urlPolicy,
            FeedFetcher fetcher,
            FeedParser parser,
            AlternateFeedDiscoverer alternateDiscoverer,
            FeedSourceStore feedSources,
            FeedFetchProperties properties,
            Clock clock) {
        this.urlPolicy = urlPolicy;
        this.fetcher = fetcher;
        this.parser = parser;
        this.alternateDiscoverer = alternateDiscoverer;
        this.feedSources = feedSources;
        this.properties = properties;
        this.clock = clock;
    }

    /** 发现指定 URL 的 Feed 并写入目录。 */
    public DiscoveredFeed discover(String rawUrl) {
        URI requested = urlPolicy.validateInput(rawUrl);
        FetchedDocument document = fetcher.fetch(requested);
        Optional<ParsedFeed> parsed =
                parser.parse(document.finalUri(), document.contentType(), document.body());
        if (parsed.isPresent()) {
            return persist(document.finalUri(), parsed.get());
        }

        if (!looksLikeHtml(document)) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "FEED_PARSE_FAILED",
                    "The URL did not return a valid RSS or Atom feed.",
                    false);
        }

        List<URI> candidates = alternateDiscoverer.discover(document.finalUri(), document.body());
        int attempts = Math.min(candidates.size(), properties.getMaxAlternateFeeds());
        for (int index = 0; index < attempts; index++) {
            URI candidate = candidates.get(index);
            try {
                URI validated = urlPolicy.validateInput(candidate.toString());
                FetchedDocument alternate = fetcher.fetch(validated);
                Optional<ParsedFeed> alternateParsed =
                        parser.parse(alternate.finalUri(), alternate.contentType(), alternate.body());
                if (alternateParsed.isPresent()) {
                    return persist(alternate.finalUri(), alternateParsed.get());
                }
            } catch (ApiException exception) {
                // 单个候选失败不影响其余候选；最终只返回统一的“未找到 Feed”。
                log.debug("Alternate feed candidate rejected code={}", exception.getCode());
            }
        }
        throw new ApiException(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "FEED_NOT_FOUND",
                "No RSS or Atom feed was found at the provided URL.",
                false);
    }

    private DiscoveredFeed persist(URI finalUri, ParsedFeed parsed) {
        URI normalizedFeedUrl = urlPolicy.validateInput(finalUri.toString());
        FeedSourceMetadata metadata = new FeedSourceMetadata(
                normalizedFeedUrl.toString(),
                sanitizeSiteUrl(parsed.siteUrl()),
                trimToNull(parsed.title(), 500),
                trimToNull(parsed.description(), 4000),
                trimToNull(parsed.language(), 32));
        FeedSourceStore.UpsertResult result = feedSources.upsertDiscovered(metadata, clock.instant());
        return new DiscoveredFeed(result.source(), result.created());
    }

    private static boolean looksLikeHtml(FetchedDocument document) {
        String contentType = document.contentType() == null
                ? ""
                : document.contentType().toLowerCase(Locale.ROOT);
        if (contentType.contains("html")) {
            return true;
        }
        byte[] body = document.body();
        if (body == null || body.length == 0) {
            return false;
        }
        int limit = Math.min(body.length, 64);
        String prefix = new String(body, 0, limit, java.nio.charset.StandardCharsets.UTF_8)
                .stripLeading()
                .toLowerCase(Locale.ROOT);
        return prefix.startsWith("<!doctype html") || prefix.startsWith("<html");
    }

    private static String sanitizeSiteUrl(String rawSiteUrl) {
        if (rawSiteUrl == null || rawSiteUrl.isBlank()) {
            return null;
        }
        try {
            URI uri = new URI(rawSiteUrl.strip());
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!("http".equals(scheme) || "https".equals(scheme))
                    || uri.getHost() == null
                    || uri.getRawUserInfo() != null
                    || uri.toString().length() > 2048) {
                return null;
            }
            return uri.toString();
        } catch (URISyntaxException exception) {
            return null;
        }
    }

    private static String trimToNull(String value, int maxLength) {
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
