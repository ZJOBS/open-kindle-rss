package com.openkindlerss.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.openkindlerss.catalog.application.FeedFetcher;
import com.openkindlerss.catalog.application.FetchedDocument;
import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.identity.adapter.web.AuthController;
import com.openkindlerss.ingestion.application.FeedPollService;
import com.openkindlerss.ingestion.application.PollOutcome;
import com.openkindlerss.support.PostgresIntegrationTest;
import jakarta.servlet.http.Cookie;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 阶段 3 轮询/条目/租约/退避/手动刷新集成测试（真实嵌入式 PostgreSQL + 模拟 Feed 抓取）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PollingIntegrationTest.PollingTestConfig.class)
class PollingIntegrationTest extends PostgresIntegrationTest {

    private static final String RSS_BODY = """
        <?xml version="1.0" encoding="UTF-8"?>
        <rss version="2.0"><channel>
          <title>Polling Feed</title>
          <link>https://example.com/</link>
          <description>Polling test feed</description>
          <language>en</language>
          <item>
            <guid>item-1</guid>
            <title>Item One</title>
            <link>https://example.com/1</link>
            <description>Summary one</description>
            <pubDate>Thu, 01 Jan 2026 00:00:00 GMT</pubDate>
          </item>
          <item>
            <title>Item Two</title>
            <link>https://example.com/2</link>
          </item>
          <item>
            <description>Entry without identity fields</description>
          </item>
        </channel></rss>
        """;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private FeedPollService feedPollService;

    @Autowired
    private StubFeedFetcher fetcher;

    @Autowired
    private MockMvc mockMvc;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("app.public-base-url", () -> "https://reader.example.test");
        registry.add("app.allowed-login-emails", () -> "");
        registry.add("app.login-token-ttl", () -> "15m");
        registry.add("app.session-ttl", () -> "30d");
        registry.add("app.mail-from-address", () -> "no-reply@example.invalid");
        registry.add("rate-limit.login.per-ip", () -> "1000");
        registry.add("rate-limit.login.per-email", () -> "1000");
        registry.add("rate-limit.login.global", () -> "10000");
        registry.add("polling.schedule-interval", () -> "5m");
        registry.add("polling.lease-duration", () -> "2m");
        registry.add("polling.retry-base", () -> "5m");
        registry.add("polling.retry-max", () -> "30m");
        registry.add("polling.jitter-ratio", () -> "0");
    }

    @BeforeEach
    void cleanTables() {
        jdbcTemplate.update("DELETE FROM app.delivery_attempt");
        jdbcTemplate.update("DELETE FROM app.poll_run");
        jdbcTemplate.update("DELETE FROM app.article_image");
        jdbcTemplate.update("DELETE FROM app.feed_entry");
        jdbcTemplate.update("DELETE FROM app.subscription");
        jdbcTemplate.update("DELETE FROM app.feed_source");
        fetcher.reset();
    }

    @Test
    void pollInsertsEntriesAndRepeatedPollIsIdempotent() {
        UUID sourceId = insertSource(
            "https://feeds.example.test/rss", "IDLE", null, null, Instant.now().minusSeconds(60));
        fetcher.respond(request -> rss(request.uri(), "\"etag-1\"", null));

        assertThat(feedPollService.pollDueSources()).isEqualTo(1);

        PollSnapshot first = pollRunFor(sourceId);
        assertThat(first.status()).isEqualTo("SUCCESS");
        assertThat(first.entriesSeen()).isEqualTo(3);
        assertThat(first.entriesInserted()).isEqualTo(2);
        assertThat(first.httpStatus()).isEqualTo(200);
        assertThat(first.responseEtag()).isEqualTo("\"etag-1\"");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.feed_entry WHERE feed_source_id = ?", Integer.class, sourceId))
            .isEqualTo(2);
        assertThat(feedSourceState(sourceId))
            .containsEntry("status", "ACTIVE")
            .containsEntry("poll_status", "IDLE")
            .containsEntry("failure_count", 0)
            .containsEntry("last_error_code", null)
            .containsEntry("lease_owner", null);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT etag FROM app.feed_source WHERE id = ?", String.class, sourceId))
            .isEqualTo("\"etag-1\"");

        // 手动刷新绕过 next_poll_at，但同一源的去重键保证不会重复插入。
        PollOutcome second = feedPollService.pollSourceNow(sourceId);
        assertThat(second.status()).isEqualTo("SUCCESS");
        assertThat(second.entriesSeen()).isEqualTo(3);
        assertThat(second.entriesInserted()).isZero();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.feed_entry WHERE feed_source_id = ?", Integer.class, sourceId))
            .isEqualTo(2);

        // 请求携带上次保存的 ETag。
        assertThat(fetcher.requests()).anySatisfy(request ->
            assertThat(request.etag()).isEqualTo("\"etag-1\""));
    }

    @Test
    void notModified304RecordsPollRunWithoutChangingEntries() {
        UUID sourceId = insertSource(
            "https://feeds.example.test/conditional", "IDLE", "\"cached\"",
            "Wed, 01 Jan 2026 00:00:00 GMT", Instant.now().minusSeconds(1));
        fetcher.respond(request -> new FetchedDocument(
            request.uri(), null, new byte[0], 304, "\"cached\"",
            "Wed, 01 Jan 2026 00:00:00 GMT", true));

        PollOutcome outcome = feedPollService.pollSourceNow(sourceId);

        assertThat(outcome.status()).isEqualTo("NOT_MODIFIED");
        assertThat(outcome.httpStatus()).isEqualTo(304);
        assertThat(outcome.entriesInserted()).isZero();
        assertThat(fetcher.requests()).singleElement().satisfies(request -> {
            assertThat(request.etag()).isEqualTo("\"cached\"");
            assertThat(request.lastModified()).isEqualTo("Wed, 01 Jan 2026 00:00:00 GMT");
        });
        PollSnapshot run = pollRunFor(sourceId);
        assertThat(run.status()).isEqualTo("NOT_MODIFIED");
        assertThat(run.httpStatus()).isEqualTo(304);
        assertThat(run.entriesSeen()).isZero();
        assertThat(feedSourceState(sourceId))
            .containsEntry("poll_status", "IDLE")
            .containsEntry("failure_count", 0)
            .containsEntry("lease_owner", null);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT etag FROM app.feed_source WHERE id = ?", String.class, sourceId))
            .isEqualTo("\"cached\"");
    }

    @Test
    void temporaryFailureBacksOffAndDoesNotBlockOtherSources() {
        UUID badSource = insertSource(
            "https://feeds.example.test/bad", "IDLE", null, null, Instant.now().minusSeconds(60));
        UUID goodSource = insertSource(
            "https://feeds.example.test/good", "IDLE", null, null, Instant.now().minusSeconds(59));
        fetcher.respond(request -> {
            if (request.uri().getPath().startsWith("/bad")) {
                throw new ApiException(
                    HttpStatus.GATEWAY_TIMEOUT, "FEED_TIMEOUT", "Feed request timed out.", true);
            }
            return rss(request.uri(), null, null);
        });

        assertThat(feedPollService.pollDueSources()).isEqualTo(2);

        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.feed_entry WHERE feed_source_id = ?", Integer.class, goodSource))
            .isEqualTo(2);
        PollSnapshot goodRun = pollRunFor(goodSource);
        assertThat(goodRun.status()).isEqualTo("SUCCESS");

        PollSnapshot badRun = pollRunFor(badSource);
        assertThat(badRun.status()).isEqualTo("FAILED");
        assertThat(badRun.errorCode()).isEqualTo("FEED_TIMEOUT");
        assertThat(feedSourceState(badSource))
            .containsEntry("status", "ACTIVE")
            .containsEntry("poll_status", "RETRY_WAIT")
            .containsEntry("failure_count", 1)
            .containsEntry("last_error_code", "FEED_TIMEOUT")
            .containsEntry("lease_owner", null);
        Instant nextPollAt = jdbcTemplate.queryForObject(
            "SELECT next_poll_at FROM app.feed_source WHERE id = ?", Timestamp.class, badSource)
            .toInstant();
        assertThat(nextPollAt).isAfter(Instant.now().plusSeconds(240));

        // 两个源都未到下次轮询时间，重复触发不会立即重新抓取。
        assertThat(feedPollService.pollDueSources()).isZero();
    }

    @Test
    void permanentHttpFailureMarksSourceInvalidAndRejectsFurtherRefresh() {
        UUID sourceId = insertSource(
            "https://feeds.example.test/missing", "IDLE", null, null, Instant.now().minusSeconds(1));
        fetcher.respond(request -> {
            throw new ApiException(
                HttpStatus.BAD_GATEWAY, "FEED_HTTP_ERROR", "Feed server returned HTTP 404.", false);
        });

        PollOutcome outcome = feedPollService.pollSourceNow(sourceId);

        assertThat(outcome.status()).isEqualTo("FAILED");
        assertThat(outcome.errorCode()).isEqualTo("FEED_HTTP_ERROR");
        assertThat(feedSourceState(sourceId))
            .containsEntry("status", "INVALID")
            .containsEntry("poll_status", "IDLE")
            .containsEntry("failure_count", 1)
            .containsEntry("last_error_code", "FEED_HTTP_ERROR")
            .containsEntry("lease_owner", null);
        assertThat(pollRunFor(sourceId).status()).isEqualTo("FAILED");
        assertThat(feedPollService.pollDueSources()).isZero();

        assertThatThrownBy(() -> feedPollService.pollSourceNow(sourceId))
            .isInstanceOf(ApiException.class)
            .satisfies(exception -> {
                ApiException api = (ApiException) exception;
                assertThat(api.getCode()).isEqualTo("FEED_SOURCE_UNAVAILABLE");
                assertThat(api.getStatus().value()).isEqualTo(409);
            });
    }

    @Test
    void leaseBlocksConcurrentPollAndExpiredLeaseIsRecovered() {
        UUID sourceId = insertSource(
            "https://feeds.example.test/lease", "POLLING", null, null, Instant.now().minusSeconds(60));
        jdbcTemplate.update(
            "UPDATE app.feed_source SET lease_owner = 'other-worker', lease_until = ? WHERE id = ?",
            Timestamp.from(Instant.now().plusSeconds(300)),
            sourceId);
        fetcher.respond(request -> rss(request.uri(), null, null));

        assertThat(feedPollService.pollDueSources()).isZero();
        assertThatThrownBy(() -> feedPollService.pollSourceNow(sourceId))
            .isInstanceOf(ApiException.class)
            .satisfies(exception -> {
                ApiException api = (ApiException) exception;
                assertThat(api.getCode()).isEqualTo("FEED_POLL_IN_PROGRESS");
                assertThat(api.getStatus().value()).isEqualTo(409);
            });

        // 模拟进程退出后租约过期：下一次自动任务可重新领取 POLLING 状态源。
        jdbcTemplate.update(
            "UPDATE app.feed_source SET lease_until = ? WHERE id = ?",
            Timestamp.from(Instant.now().minusSeconds(1)),
            sourceId);
        assertThat(feedPollService.pollDueSources()).isEqualTo(1);
        assertThat(pollRunFor(sourceId).status()).isEqualTo("SUCCESS");
        assertThat(feedSourceState(sourceId))
            .containsEntry("poll_status", "IDLE")
            .containsEntry("lease_owner", null);
    }

    @Test
    void refreshEndpointRequiresOwnedSubscriptionAndCsrf() throws Exception {
        UUID sourceId = insertSource(
            "https://feeds.example.test/manual", "IDLE", null, null, Instant.now().minusSeconds(60));
        fetcher.respond(request -> rss(request.uri(), null, null));
        UserSession alice = createUserWithSession("alice-poll");
        UserSession bob = createUserWithSession("bob-poll");
        UUID aliceSubscription = insertSubscription(alice.userId(), sourceId);
        String aliceCsrf = csrfTokenFor(alice);

        mockMvc.perform(post("/api/v1/subscriptions/" + aliceSubscription + "/refresh"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));

        mockMvc.perform(post("/api/v1/subscriptions/" + aliceSubscription + "/refresh")
                .cookie(alice.cookie()))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));

        mockMvc.perform(post("/api/v1/subscriptions/" + aliceSubscription + "/refresh")
                .cookie(bob.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrfTokenFor(bob)))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("SUBSCRIPTION_NOT_FOUND"));

        mockMvc.perform(post("/api/v1/subscriptions/" + aliceSubscription + "/refresh")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.poll.status").value("SUCCESS"))
            .andExpect(jsonPath("$.poll.entriesSeen").value(3))
            .andExpect(jsonPath("$.poll.entriesInserted").value(2));

        mockMvc.perform(get("/api/v1/subscriptions/" + aliceSubscription + "/status")
                .cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.entryCount").value(2))
            .andExpect(jsonPath("$.subscription.pollStatus").value("IDLE"));
    }

    private FetchedDocument rss(URI uri, String etag, String lastModified) {
        return new FetchedDocument(
            uri,
            "application/rss+xml",
            RSS_BODY.getBytes(StandardCharsets.UTF_8),
            200,
            etag,
            lastModified,
            false);
    }

    private UUID insertSource(
        String feedUrl, String pollStatus, String etag, String lastModified, Instant nextPollAt) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.feed_source ("
                + "id, feed_url, site_url, title, description, language, status, poll_status, "
                + "etag, last_modified, last_polled_at, next_poll_at, failure_count, "
                + "lease_owner, lease_until, last_error_code, created_at, updated_at"
                + ") VALUES (?, ?, 'https://example.com/', 'Polling Feed', 'desc', 'en', "
                + "'ACTIVE', ?, ?, ?, NULL, ?, 0, NULL, NULL, NULL, now(), now())",
            id,
            feedUrl,
            pollStatus,
            etag,
            lastModified,
            Timestamp.from(nextPollAt));
        return id;
    }

    private UUID insertSubscription(UUID userId, UUID sourceId) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.subscription ("
                + "id, user_id, feed_source_id, enabled, display_name, group_id, created_at, updated_at"
                + ") VALUES (?, ?, ?, true, NULL, NULL, now(), now())",
            id,
            userId,
            sourceId);
        return id;
    }

    private PollSnapshot pollRunFor(UUID sourceId) {
        return jdbcTemplate.queryForObject(
            "SELECT status, http_status, entries_seen, entries_inserted, error_code, response_etag "
                + "FROM app.poll_run WHERE feed_source_id = ? ORDER BY started_at DESC LIMIT 1",
            (rs, rowNum) -> new PollSnapshot(
                rs.getString("status"),
                (Integer) rs.getObject("http_status"),
                rs.getInt("entries_seen"),
                rs.getInt("entries_inserted"),
                rs.getString("error_code"),
                rs.getString("response_etag")),
            sourceId);
    }

    private java.util.Map<String, Object> feedSourceState(UUID sourceId) {
        return jdbcTemplate.queryForMap(
            "SELECT status, poll_status, failure_count, last_error_code, lease_owner "
                + "FROM app.feed_source WHERE id = ?",
            sourceId);
    }

    private String csrfTokenFor(UserSession user) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/auth/me").cookie(user.cookie()))
            .andExpect(status().isOk())
            .andReturn();
        return new com.fasterxml.jackson.databind.ObjectMapper()
            .readTree(result.getResponse().getContentAsString())
            .path("csrfToken")
            .asText();
    }

    private UserSession createUserWithSession(String prefix) {
        String email = prefix + "-" + UUID.randomUUID() + "@example.com";
        UUID userId = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.app_user (id, email_normalized, status, created_at, updated_at) "
                + "VALUES (?, ?, 'ACTIVE', now(), now())",
            userId,
            email);
        String rawToken = "session-" + UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.user_session "
                + "(id, user_id, session_hash, created_at, expires_at, last_seen_at, revoked_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, NULL)",
            UUID.randomUUID(),
            userId,
            sha256(rawToken),
            Timestamp.from(Instant.now()),
            Timestamp.from(Instant.now().plusSeconds(86_400)),
            Timestamp.from(Instant.now()));
        return new UserSession(userId, email, new Cookie(AuthController.SESSION_COOKIE_NAME, rawToken));
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private record PollSnapshot(
        String status, Integer httpStatus, int entriesSeen, int entriesInserted,
        String errorCode, String responseEtag) {
    }

    private record UserSession(UUID userId, String email, Cookie cookie) {
    }

    /**
     * 可编程的假抓取器，用于在不访问外网的情况下验证轮询流程、条件请求和错误隔离。
     */
    static class StubFeedFetcher implements FeedFetcher {

        private final List<Request> requests = new CopyOnWriteArrayList<>();
        private volatile Function<Request, FetchedDocument> handler =
            request -> {
                throw new AssertionError("unexpected fetch " + request.uri());
            };

        void reset() {
            requests.clear();
            handler = request -> {
                throw new AssertionError("unexpected fetch " + request.uri());
            };
        }

        void respond(Function<Request, FetchedDocument> handler) {
            this.handler = handler;
        }

        List<Request> requests() {
            return List.copyOf(requests);
        }

        @Override
        public FetchedDocument fetch(URI uri) {
            return fetch(uri, null, null);
        }

        @Override
        public FetchedDocument fetch(URI uri, String etag, String lastModified) {
            Request request = new Request(uri, etag, lastModified);
            requests.add(request);
            return handler.apply(request);
        }

        record Request(URI uri, String etag, String lastModified) {
        }
    }

    @TestConfiguration
    static class PollingTestConfig {

        @Bean
        @Primary
        StubFeedFetcher stubFeedFetcher() {
            return new StubFeedFetcher();
        }
    }
}
