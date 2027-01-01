package com.openkindlerss.content.application;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.ContentFetchProperties;
import com.openkindlerss.content.domain.ArticleContentStatus;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 正文抓取应用服务：补建待处理记录、原子领取租约、抓取/提取/净化并在短事务中回写状态。
 *
 * <p>网络抓取与 Readability4J/Jsoup 提取均在数据库事务之外执行，单篇异常隔离；
 * 可重试失败按指数退避进入 RETRY_WAIT，永久失败或达到最大尝试次数进入 UNAVAILABLE。
 * 任何失败都不向调用方暴露远端响应体、解析堆栈或敏感 URL 查询参数。
 *
 * @author zhangjie
 */
@Service
public class ArticleContentService {

    private static final Logger log = LoggerFactory.getLogger(ArticleContentService.class);
    private static final String PROCESSOR_VERSION = "v2";

    private final ArticleContentStore store;
    private final ArticleFetcher fetcher;
    private final ArticleExtractor extractor;
    private final ArticleImageFetcher imageFetcher;
    private final ContentFetchProperties properties;
    private final Clock clock;

    public ArticleContentService(
        ArticleContentStore store,
        ArticleFetcher fetcher,
        ArticleExtractor extractor,
        ArticleImageFetcher imageFetcher,
        ContentFetchProperties properties,
        Clock clock) {
        this.store = store;
        this.fetcher = fetcher;
        this.extractor = extractor;
        this.imageFetcher = imageFetcher;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 自动任务入口：补建缺失记录并领取一小批待处理正文。
     *
     * @return 本次成功领取并处理的正文数量
     */
    public int fetchDue() {
        Instant now = clock.instant();
        store.enqueueMissing(properties.getBatchSize(), now);
        // 每次领取使用独立租约持有者标识，确保手动重试清空租约后旧任务无法回写覆盖。
        String ownerId = "okr-content-" + UUID.randomUUID();
        List<ArticleFetchTarget> claimed = store.claimDue(
            ownerId, now, properties.getLeaseDuration(), properties.getBatchSize());
        int processed = 0;
        for (ArticleFetchTarget target : claimed) {
            try {
                process(target, ownerId);
            } catch (RuntimeException exception) {
                // 单篇异常隔离；不记录异常消息，避免包含远端正文或敏感 URL。
                log.error("Article content processing failed entryId={} type={}",
                    target.entryId(), exception.getClass().getSimpleName());
                try {
                    handleFailure(target, ownerId, "ARTICLE_FETCH_FAILED", true, clock.instant());
                } catch (RuntimeException cleanupException) {
                    log.error("Article content cleanup failed entryId={} type={}",
                        target.entryId(), cleanupException.getClass().getSimpleName());
                }
            }
            processed++;
        }
        return processed;
    }

    /**
     * 查询条目正文状态与净化内容；尚无记录时按 PENDING 返回。
     */
    public ArticleContentView getForEntry(UUID entryId) {
        return store.findByEntryId(entryId)
            .map(ArticleContentService::toView)
            .orElseGet(ArticleContentService::pendingView);
    }

    /**
     * 手动重试：重置为 PENDING，由后续调度任务抓取。
     */
    public ArticleContentView retryForEntry(UUID entryId) {
        store.resetForRetry(entryId, clock.instant());
        return getForEntry(entryId);
    }

    private void process(ArticleFetchTarget target, String ownerId) {
        Instant now = clock.instant();
        if (target.canonicalUrl() == null || target.canonicalUrl().isBlank()) {
            store.markUnavailable(target.entryId(), ownerId, "ENTRY_NO_URL", now);
            return;
        }
        URI uri;
        try {
            uri = URI.create(target.canonicalUrl().strip());
        } catch (IllegalArgumentException exception) {
            store.markUnavailable(target.entryId(), ownerId, "INVALID_ARTICLE_URL", now);
            return;
        }
        ArticleDocument document;
        try {
            document = fetcher.fetch(uri);
        } catch (ApiException exception) {
            handleFailure(target, ownerId, exception.getCode(), exception.isRetryable(), now);
            return;
        } catch (RuntimeException exception) {
            handleFailure(target, ownerId, "ARTICLE_FETCH_FAILED", true, now);
            return;
        }

        Optional<ArticleExtractor.ExtractedArticle> extracted;
        try {
            extracted = extractor.extract(document.finalUri(), document.body());
        } catch (ApiException exception) {
            store.markUnavailable(target.entryId(), ownerId, exception.getCode(), clock.instant());
            return;
        } catch (RuntimeException exception) {
            store.markUnavailable(
                target.entryId(), ownerId, "ARTICLE_EXTRACT_FAILED", clock.instant());
            return;
        }
        if (extracted.isEmpty()) {
            store.markUnavailable(
                target.entryId(), ownerId, "ARTICLE_EXTRACT_EMPTY", clock.instant());
            return;
        }
        ArticleExtractor.ExtractedArticle article = extracted.get();
        List<ArticleImage> images = fetchImages(article.sanitizedHtml());
        Instant fetchedAt = clock.instant();
        store.markReady(
            target.entryId(),
            ownerId,
            article.sanitizedHtml(),
            article.plainText(),
            article.extractorName(),
            PROCESSOR_VERSION,
            sha256(article.plainText()),
            fetchedAt,
            images);
    }

    /**
     * 按净化 HTML 中出现的顺序抓取受支持的正文图片；单张失败或超限仅跳过，
     * 不导致正文抓取失败，剩余图片在 EPUB 中显示占位文本。
     */
    private List<ArticleImage> fetchImages(String sanitizedHtml) {
        if (!properties.isImagesEnabled()) {
            return List.of();
        }
        Document document = Jsoup.parseBodyFragment(sanitizedHtml);
        Set<String> urls = new LinkedHashSet<>();
        for (Element image : document.select("img[src]")) {
            String sourceUrl = image.attr("src");
            if (isEmbeddableImageUrl(sourceUrl)) {
                urls.add(sourceUrl);
                if (urls.size() >= properties.getMaxImagesPerArticle()) {
                    break;
                }
            }
        }
        List<ArticleImage> images = new ArrayList<>();
        int totalBytes = 0;
        for (String sourceUrl : urls) {
            if (images.size() >= properties.getMaxImagesPerArticle()) {
                break;
            }
            try {
                Optional<ArticleImage> fetched = imageFetcher.fetch(sourceUrl);
                if (fetched.isEmpty()) {
                    continue;
                }
                ArticleImage image = fetched.get();
                int imageBytes = image.bytes().length;
                if (!sourceUrl.equals(image.sourceUrl())
                    || (long) image.width() * image.height() > properties.getMaxImagePixels()
                    || imageBytes > properties.getMaxImageBytes()
                    || totalBytes + imageBytes > properties.getMaxTotalImageBytesPerArticle()) {
                    continue;
                }
                images.add(image);
                totalBytes += imageBytes;
            } catch (RuntimeException exception) {
                // 不记录远端图片地址或异常消息。
                log.debug("Article image skipped type={}", exception.getClass().getSimpleName());
            }
        }
        return List.copyOf(images);
    }

    private static boolean isEmbeddableImageUrl(String raw) {
        if (raw == null || raw.isBlank() || raw.length() > 2048) {
            return false;
        }
        for (int index = 0; index < raw.length(); index++) {
            char ch = raw.charAt(index);
            if (Character.isISOControl(ch) || Character.isWhitespace(ch) || ch == '\\') {
                return false;
            }
        }
        try {
            URI uri = new URI(raw);
            String scheme = uri.getScheme();
            return scheme != null
                && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                && uri.getHost() != null
                && !uri.getHost().isBlank();
        } catch (URISyntaxException exception) {
            return false;
        }
    }

    private void handleFailure(
        ArticleFetchTarget target,
        String ownerId,
        String errorCode,
        boolean retryable,
        Instant now) {
        if (retryable && target.attemptCount() < properties.getMaxAttempts()) {
            Instant nextAttemptAt = now.plus(backoff(target.attemptCount()));
            store.markRetry(target.entryId(), ownerId, errorCode, nextAttemptAt, now);
            return;
        }
        store.markUnavailable(target.entryId(), ownerId, errorCode, now);
    }

    private Duration backoff(int attemptCount) {
        long baseMillis = properties.getRetryBase().toMillis();
        int exponent = Math.max(0, attemptCount - 1);
        long multiplier = 1L << Math.min(exponent, 20);
        long rawMillis;
        try {
            rawMillis = Math.multiplyExact(baseMillis, multiplier);
        } catch (ArithmeticException exception) {
            rawMillis = properties.getRetryMax().toMillis();
        }
        long cappedMillis = Math.min(rawMillis, properties.getRetryMax().toMillis());
        double ratio = properties.getJitterRatio();
        double jitter = ratio == 0
            ? 0
            : ThreadLocalRandom.current().nextDouble(-ratio, ratio);
        long jittered = Math.round(cappedMillis * (1.0 + jitter));
        return Duration.ofMillis(Math.max(0, jittered));
    }

    private static byte[] sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return digest.digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    private static ArticleContentView toView(ArticleContentRecord record) {
        boolean ready = record.status() == ArticleContentStatus.READY;
        return new ArticleContentView(
            record.status().name(),
            ready ? record.sanitizedHtml() : null,
            ready ? record.plainText() : null,
            record.extractorName(),
            record.processorVersion(),
            record.fetchedAt(),
            record.attemptCount(),
            record.nextAttemptAt(),
            record.lastErrorCode(),
            record.status() != ArticleContentStatus.FETCHING);
    }

    private static ArticleContentView pendingView() {
        return new ArticleContentView(
            ArticleContentStatus.PENDING.name(),
            null,
            null,
            null,
            null,
            null,
            0,
            null,
            null,
            true);
    }
}
