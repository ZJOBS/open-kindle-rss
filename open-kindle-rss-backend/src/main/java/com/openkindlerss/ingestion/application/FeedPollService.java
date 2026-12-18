package com.openkindlerss.ingestion.application;

import com.openkindlerss.catalog.application.FeedFetcher;
import com.openkindlerss.catalog.application.FeedParser;
import com.openkindlerss.catalog.application.FeedSourcePollStore;
import com.openkindlerss.catalog.application.FetchedDocument;
import com.openkindlerss.catalog.application.ParsedFeed;
import com.openkindlerss.catalog.application.PollableFeedSource;
import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.PollingProperties;
import com.openkindlerss.ingestion.domain.PollRunStatus;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Feed 轮询应用服务：领取租约、条件抓取、解析、幂等入库、记录 PollRun 和处理失败退避。
 *
 * <p>网络调用发生在数据库事务之外；单个来源失败被隔离并记录，不影响其他来源。重复触发由
 * 原子租约和 {@code (feed_source_id, dedupe_key)} 唯一约束共同保证幂等。
 *
 * @author zhangjie
 */
@Service
public class FeedPollService {

    private static final Logger log = LoggerFactory.getLogger(FeedPollService.class);

    private final FeedSourcePollStore sources;
    private final FeedFetcher fetcher;
    private final FeedParser parser;
    private final FeedEntryNormalizer normalizer;
    private final FeedEntryStore entries;
    private final PollRunStore pollRuns;
    private final TransactionTemplate transactions;
    private final PollingProperties properties;
    private final Clock clock;
    private final String ownerId = "okr-" + UUID.randomUUID();

    public FeedPollService(
        FeedSourcePollStore sources,
        FeedFetcher fetcher,
        FeedParser parser,
        FeedEntryNormalizer normalizer,
        FeedEntryStore entries,
        PollRunStore pollRuns,
        PlatformTransactionManager transactionManager,
        PollingProperties properties,
        Clock clock) {
        this.sources = sources;
        this.fetcher = fetcher;
        this.parser = parser;
        this.normalizer = normalizer;
        this.entries = entries;
        this.pollRuns = pollRuns;
        this.transactions = new TransactionTemplate(transactionManager);
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 自动任务入口：领取一小批到期源逐个轮询，单个源失败不影响其他源。
     *
     * @return 本次成功领取并处理的源数量
     */
    public int pollDueSources() {
        Instant now = clock.instant();
        List<UUID> due = sources.findDueSourceIds(now, properties.getBatchSize());
        int processed = 0;
        for (UUID sourceId : due) {
            try {
                if (pollSource(sourceId, false).isPresent()) {
                    processed++;
                }
            } catch (RuntimeException exception) {
                // 单个来源异常隔离；不记录异常消息可能包含的远端内容。
                log.error("Feed poll failed sourceId={} type={}",
                    sourceId, exception.getClass().getSimpleName());
            }
        }
        return processed;
    }

    /**
     * 手动刷新当前源：忽略 next_poll_at，但仍受租约保护。
     */
    public PollOutcome pollSourceNow(UUID sourceId) {
        PollableFeedSource existing = sources.findPollable(sourceId)
            .orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND,
                "FEED_SOURCE_NOT_FOUND",
                "Feed source was not found.",
                false));
        Optional<PollOutcome> result = pollSource(sourceId, true);
        if (result.isPresent()) {
            return result.get();
        }
        PollableFeedSource latest = sources.findPollable(sourceId).orElse(existing);
        if (!"ACTIVE".equals(latest.status())) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "FEED_SOURCE_UNAVAILABLE",
                "Feed source is not available for polling.",
                false);
        }
        throw new ApiException(
            HttpStatus.CONFLICT,
            "FEED_POLL_IN_PROGRESS",
            "Feed source is already being polled.",
            true);
    }

    private Optional<PollOutcome> pollSource(UUID sourceId, boolean force) {
        Instant startedAt = clock.instant();
        Optional<PollableFeedSource> claimed = sources.claim(
            sourceId, ownerId, startedAt, properties.getLeaseDuration(), force);
        if (claimed.isEmpty()) {
            return Optional.empty();
        }
        PollableFeedSource source = claimed.get();
        UUID pollRunId = null;
        try {
            pollRunId = pollRuns.start(source.id(), startedAt);
            final UUID runId = pollRunId;
            FetchedDocument document;
            try {
                document = fetcher.fetch(
                    URI.create(source.feedUrl()), source.etag(), source.lastModified());
            } catch (ApiException exception) {
                return Optional.of(completeFetchFailure(
                    pollRunId, source, exception, startedAt));
            } catch (RuntimeException exception) {
                log.warn("Feed fetch failed sourceId={} type={}",
                    sourceId, exception.getClass().getSimpleName());
                return Optional.of(completeGenericFailure(
                    pollRunId, source, startedAt, "FEED_POLL_FAILED"));
            }

            Instant fetchedAt = clock.instant();
            if (document.notModified()) {
                String etag = document.etag() == null ? source.etag() : document.etag();
                String lastModified = document.lastModified() == null
                    ? source.lastModified()
                    : document.lastModified();
                transactions.executeWithoutResult(status -> {
                    pollRuns.finish(
                        runId,
                        PollRunStatus.NOT_MODIFIED,
                        304,
                        0,
                        0,
                        durationMs(startedAt, fetchedAt),
                        null,
                        etag,
                        lastModified,
                        fetchedAt);
                    sources.markSuccess(
                        source.id(),
                        ownerId,
                        fetchedAt,
                        fetchedAt.plus(properties.getScheduleInterval()),
                        etag,
                        lastModified);
                });
                return Optional.of(new PollOutcome(
                    pollRunId,
                    source.id(),
                    PollRunStatus.NOT_MODIFIED.name(),
                    304,
                    0,
                    0,
                    null,
                    fetchedAt,
                    etag,
                    lastModified));
            }

            Optional<ParsedFeed> parsed = parser.parse(
                document.finalUri(), document.contentType(), document.body());
            if (parsed.isEmpty()) {
                Instant finishedAt = clock.instant();
                completeFailure(
                    pollRunId,
                    source,
                    startedAt,
                    finishedAt,
                    "FEED_PARSE_FAILED",
                    document.statusCode(),
                    true,
                    document.etag(),
                    document.lastModified());
                return Optional.of(failedOutcome(
                    pollRunId,
                    source.id(),
                    finishedAt,
                    document.statusCode(),
                    "FEED_PARSE_FAILED",
                    0,
                    0,
                    document.etag(),
                    document.lastModified()));
            }

            List<FeedEntryDraft> drafts = new ArrayList<>();
            for (var rawEntry : parsed.get().entries()) {
                normalizer.normalize(source.id(), document.finalUri(), rawEntry)
                    .ifPresent(drafts::add);
            }
            int entriesSeen = parsed.get().entries().size();
            Instant finishedAt = clock.instant();
            FeedEntryStore.SaveResult saveResult = transactions.execute(status -> {
                FeedEntryStore.SaveResult saved = entries.saveEntries(source.id(), drafts, finishedAt);
                pollRuns.finish(
                    runId,
                    PollRunStatus.SUCCESS,
                    document.statusCode(),
                    entriesSeen,
                    saved.inserted(),
                    durationMs(startedAt, finishedAt),
                    null,
                    document.etag(),
                    document.lastModified(),
                    finishedAt);
                sources.markSuccess(
                    source.id(),
                    ownerId,
                    finishedAt,
                    finishedAt.plus(properties.getScheduleInterval()),
                    document.etag(),
                    document.lastModified());
                return saved;
            });
            int inserted = saveResult == null ? 0 : saveResult.inserted();
            return Optional.of(new PollOutcome(
                pollRunId,
                source.id(),
                PollRunStatus.SUCCESS.name(),
                document.statusCode(),
                entriesSeen,
                inserted,
                null,
                finishedAt,
                document.etag(),
                document.lastModified()));
        } catch (RuntimeException exception) {
            // 事务或持久化异常也要尽量释放租约并记录失败，不向调用方泄漏内部细节。
            log.error("Feed poll failed sourceId={} type={}",
                sourceId, exception.getClass().getSimpleName());
            if (pollRunId != null) {
                try {
                    return Optional.of(completeGenericFailure(
                        pollRunId, source, clock.instant(), "FEED_POLL_FAILED"));
                } catch (RuntimeException cleanupException) {
                    log.error("Feed poll cleanup failed sourceId={} type={}",
                        sourceId, cleanupException.getClass().getSimpleName());
                }
            }
            throw exception;
        }
    }

    private PollOutcome completeFetchFailure(
        UUID pollRunId,
        PollableFeedSource source,
        ApiException exception,
        Instant startedAt) {
        Instant finishedAt = clock.instant();
        String code = exception.getCode();
        boolean permanent = isPermanent(exception);
        // 抓取失败时异常状态码是 API 映射状态，不冒充远端 HTTP 响应状态；
        // 失败结果不保留响应 validators，沿用旧值便于后续条件请求。
        completeFailure(
            pollRunId,
            source,
            startedAt,
            finishedAt,
            code,
            null,
            permanent,
            source.etag(),
            source.lastModified());
        return failedOutcome(
            pollRunId,
            source.id(),
            finishedAt,
            null,
            code,
            0,
            0,
            source.etag(),
            source.lastModified());
    }

    private PollOutcome completeGenericFailure(
        UUID pollRunId, PollableFeedSource source, Instant startedAt, String errorCode) {
        Instant finishedAt = clock.instant();
        completeFailure(
            pollRunId,
            source,
            startedAt,
            finishedAt,
            errorCode,
            null,
            false,
            source.etag(),
            source.lastModified());
        return failedOutcome(
            pollRunId,
            source.id(),
            finishedAt,
            null,
            errorCode,
            0,
            0,
            source.etag(),
            source.lastModified());
    }

    private void completeFailure(
        UUID pollRunId,
        PollableFeedSource source,
        Instant startedAt,
        Instant finishedAt,
        String errorCode,
        Integer httpStatus,
        boolean permanent,
        String etag,
        String lastModified) {
        int nextFailureCount = source.failureCount() + 1;
        Instant nextPollAt = permanent
            ? null
            : finishedAt.plus(backoff(nextFailureCount));
        transactions.executeWithoutResult(status -> {
            pollRuns.finish(
                pollRunId,
                PollRunStatus.FAILED,
                httpStatus,
                0,
                0,
                durationMs(startedAt, finishedAt),
                errorCode,
                etag,
                lastModified,
                finishedAt);
            sources.markFailure(
                source.id(), ownerId, finishedAt, nextPollAt, errorCode, permanent);
        });
    }

    private Duration backoff(int failureCount) {
        Duration base = properties.getRetryBase();
        Duration max = properties.getRetryMax();
        int shift = Math.min(Math.max(0, failureCount - 1), 20);
        double baseMillis = base.toMillis() * Math.pow(2, shift);
        double capped = Math.min(max.toMillis(), baseMillis);
        double jitter = properties.getJitterRatio();
        if (jitter > 0) {
            double random = java.util.concurrent.ThreadLocalRandom.current().nextDouble(-jitter, jitter);
            capped = Math.max(1000, Math.round(capped * (1 + random)));
        }
        long millis = Math.max(1, Math.round(capped));
        return Duration.ofMillis(millis);
    }

    private static boolean isPermanent(ApiException exception) {
        String code = exception.getCode();
        if ("FEED_HTTP_ERROR".equals(code)) {
            return !exception.isRetryable();
        }
        return Set.of(
                "FEED_PARSE_FAILED",
                "FEED_TOO_LARGE",
                "FEED_URL_BLOCKED",
                "FEED_REDIRECT_INVALID",
                "FEED_REDIRECT_LIMIT")
            .contains(code);
    }

    private static long durationMs(Instant startedAt, Instant finishedAt) {
        return Math.max(0, Duration.between(startedAt, finishedAt).toMillis());
    }

    private static PollOutcome failedOutcome(
        UUID pollRunId,
        UUID sourceId,
        Instant finishedAt,
        Integer httpStatus,
        String errorCode,
        int entriesSeen,
        int entriesInserted,
        String etag,
        String lastModified) {
        return new PollOutcome(
            pollRunId,
            sourceId,
            PollRunStatus.FAILED.name(),
            httpStatus,
            entriesSeen,
            entriesInserted,
            errorCode,
            finishedAt,
            etag,
            lastModified);
    }
}
