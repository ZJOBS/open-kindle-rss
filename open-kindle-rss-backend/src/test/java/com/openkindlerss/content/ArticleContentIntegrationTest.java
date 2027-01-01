package com.openkindlerss.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.content.application.ArticleContentService;
import com.openkindlerss.content.application.ArticleDocument;
import com.openkindlerss.content.application.ArticleFetcher;
import com.openkindlerss.content.application.ArticleImage;
import com.openkindlerss.content.application.ArticleImageFetcher;
import com.openkindlerss.identity.adapter.web.AuthController;
import com.openkindlerss.support.PostgresIntegrationTest;
import jakarta.servlet.http.Cookie;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 阶段 4.1 正文抓取、净化、状态机、租约恢复与条目详情授权集成测试
 * （真实嵌入式 PostgreSQL 17.12.0 + 假正文抓取器，不访问外网）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(ArticleContentIntegrationTest.ArticleTestConfig.class)
class ArticleContentIntegrationTest extends PostgresIntegrationTest {

    private static final String ARTICLE_URL = "https://articles.example.test/posts/1";

    private static final String HTML_BODY = """
        <!doctype html>
        <html>
        <head>
          <title>正文测试文章</title>
          <script>alert('xss')</script>
          <style>body { display: none; }</style>
        </head>
        <body>
          <article>
            <h1>正文测试文章</h1>
            <p>这是第一段正文，包含足够多的文字用于通过可读性提取和最小长度检查。</p>
            <p>这是第二段正文，包含<a href="/next" onclick="alert(1)">相关链接</a>
               与图片<img src="/image.png" alt="示意图" onerror="alert(2)">。</p>
            <iframe src="https://evil.example.test/frame"></iframe>
            <form><input value="secret"></form>
            <p><a href="javascript:alert(1)">危险链接</a></p>
          </article>
        </body>
        </html>
        """;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ArticleContentService articleContentService;

    @Autowired
    private StubArticleFetcher fetcher;

    @Autowired
    private StubArticleImageFetcher imageFetcher;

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
        registry.add("content.fetch.max-attempts", () -> "2");
        registry.add("content.fetch.retry-base", () -> "5m");
        registry.add("content.fetch.retry-max", () -> "30m");
        registry.add("content.fetch.jitter-ratio", () -> "0");
        registry.add("content.fetch.min-text-length", () -> "20");
        registry.add("content.fetch.batch-size", () -> "10");
        registry.add("content.fetch.max-images-per-article", () -> "2");
        registry.add("content.fetch.max-image-bytes", () -> "1024");
        registry.add("content.fetch.max-total-image-bytes-per-article", () -> "1500");
    }

    @BeforeEach
    void cleanTables() {
        jdbcTemplate.update("DELETE FROM app.favorite");
        jdbcTemplate.update("DELETE FROM app.article_image");
        jdbcTemplate.update("DELETE FROM app.article_content");
        jdbcTemplate.update("DELETE FROM app.subscription");
        jdbcTemplate.update("DELETE FROM app.poll_run");
        jdbcTemplate.update("DELETE FROM app.feed_entry");
        jdbcTemplate.update("DELETE FROM app.feed_source");
        fetcher.reset();
        imageFetcher.reset();
    }

    @Test
    void fetchDueStoresSanitizedContentAndEntryDetailRequiresVisibility() throws Exception {
        UserSession alice = createUserWithSession("alice-content");
        UserSession bob = createUserWithSession("bob-content");
        UUID sourceId = insertSource();
        subscribe(alice.userId(), sourceId);
        UUID entryId = insertEntry(sourceId, ARTICLE_URL);
        fetcher.respond(uri -> htmlDocument(uri, HTML_BODY));

        assertThat(articleContentService.fetchDue()).isEqualTo(1);

        ArticleRow row = articleRow(entryId);
        assertThat(row.status()).isEqualTo("READY");
        assertThat(row.attemptCount()).isEqualTo(1);
        assertThat(row.lastErrorCode()).isNull();
        assertThat(row.sanitizedHtml())
            .contains("<p>")
            .contains("https://articles.example.test/next")
            .contains("https://articles.example.test/image.png")
            .doesNotContain("alert('xss')")
            .doesNotContain("onclick")
            .doesNotContain("onerror")
            .doesNotContain("javascript:")
            .doesNotContain("<iframe")
            .doesNotContain("<form");
        assertThat(row.plainText()).contains("这是第一段正文").doesNotContain("alert");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT content_hash FROM app.feed_entry WHERE id = ?", byte[].class, entryId))
            .isNotNull();

        mockMvc.perform(get("/api/v1/entries/" + entryId))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));

        mockMvc.perform(get("/api/v1/entries/" + entryId).cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.entry.id").value(entryId.toString()))
            .andExpect(jsonPath("$.entry.title").value("正文条目"))
            .andExpect(jsonPath("$.entry.summary").value("feed 摘要"))
            .andExpect(jsonPath("$.entry.favorite").value(false))
            .andExpect(jsonPath("$.entry.content.status").value("READY"))
            .andExpect(jsonPath("$.entry.content.plainText").value(
                org.hamcrest.Matchers.containsString("这是第一段正文")))
            .andExpect(jsonPath("$.entry.content.sanitizedHtml").value(
                org.hamcrest.Matchers.containsString("<p>")));

        // 未订阅且未收藏的他人条目统一返回 404，不泄露是否存在。
        mockMvc.perform(get("/api/v1/entries/" + entryId).cookie(bob.cookie()))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("ENTRY_NOT_FOUND"));

        // 收藏关系也能使条目对当前用户可见。
        jdbcTemplate.update(
            "INSERT INTO app.favorite (user_id, feed_entry_id, created_at) VALUES (?, ?, now())",
            bob.userId(),
            entryId);
        mockMvc.perform(get("/api/v1/entries/" + entryId).cookie(bob.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.entry.favorite").value(true));

        String aliceCsrf = csrfTokenFor(alice);
        mockMvc.perform(post("/api/v1/entries/" + entryId + "/content/retry")
                .cookie(alice.cookie()))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));
        mockMvc.perform(post("/api/v1/entries/" + entryId + "/content/retry")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.status").value("PENDING"))
            .andExpect(jsonPath("$.content.attemptCount").value(0))
            .andExpect(jsonPath("$.content.sanitizedHtml").doesNotExist());
        assertThat(articleRow(entryId).status()).isEqualTo("PENDING");

        assertThat(articleContentService.fetchDue()).isEqualTo(1);
        assertThat(articleRow(entryId).status()).isEqualTo("READY");
        assertThat(fetcher.requests()).hasSize(2);
    }

    @Test
    void fetchDuePersistsValidatedImagesAndManualRetryClearsThem() throws Exception {
        UUID sourceId = insertSource();
        UUID entryId = insertEntry(sourceId, ARTICLE_URL);
        fetcher.respond(uri -> htmlDocument(uri, HTML_BODY));
        byte[] pngBytes = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x01};
        String imageUrl = "https://articles.example.test/image.png";
        String hash = java.util.HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(pngBytes));
        imageFetcher.respond(url -> Optional.of(new ArticleImage(
            url, hash, "image/png", 1, 1, pngBytes)));

        assertThat(articleContentService.fetchDue()).isEqualTo(1);
        assertThat(articleRow(entryId).status()).isEqualTo("READY");
        assertThat(imageFetcher.requests()).containsExactly(imageUrl);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.article_image WHERE feed_entry_id = ?",
            Integer.class,
            entryId)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT source_url FROM app.article_image WHERE feed_entry_id = ?",
            String.class,
            entryId)).isEqualTo(imageUrl);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT media_type FROM app.article_image WHERE feed_entry_id = ?",
            String.class,
            entryId)).isEqualTo("image/png");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT payload FROM app.article_image WHERE feed_entry_id = ?",
            byte[].class,
            entryId)).isEqualTo(pngBytes);

        // 手动重试先清空旧正文与图片，重新抓取后再次保存。
        assertThat(articleContentService.retryForEntry(entryId).status()).isEqualTo("PENDING");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.article_image WHERE feed_entry_id = ?",
            Integer.class,
            entryId)).isZero();
        assertThat(articleContentService.fetchDue()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.article_image WHERE feed_entry_id = ?",
            Integer.class,
            entryId)).isEqualTo(1);
    }

    @Test
    void fetchDueEnforcesImageCountTotalBytesAndKeepsArticleReadyWhenImageFails()
        throws Exception {
        UUID sourceId = insertSource();
        UUID limitEntry = insertEntry(sourceId, ARTICLE_URL + "?case=limit");
        UUID totalEntry = insertEntry(sourceId, ARTICLE_URL + "?case=total");
        UUID failedEntry = insertEntry(sourceId, ARTICLE_URL + "?case=failed");
        String a1 = "https://articles.example.test/a1.png";
        String a2 = "https://articles.example.test/a2.png";
        String a3 = "https://articles.example.test/a3.png";
        String b1 = "https://articles.example.test/b1.png";
        String b2 = "https://articles.example.test/b2.png";
        String c1 = "https://articles.example.test/c1.png";
        String limitHtml = HTML_BODY.replace(
            "<img src=\"/image.png\" alt=\"示意图\" onerror=\"alert(2)\">",
            "<img src=\"/a1.png\"/><img src=\"/a2.png\"/><img src=\"/a3.png\"/>");
        String totalHtml = HTML_BODY.replace(
            "<img src=\"/image.png\" alt=\"示意图\" onerror=\"alert(2)\">",
            "<img src=\"/b1.png\"/><img src=\"/b2.png\"/>");
        String failedHtml = HTML_BODY.replace(
            "<img src=\"/image.png\" alt=\"示意图\" onerror=\"alert(2)\">",
            "<img src=\"/c1.png\"/>");
        fetcher.respond(uri -> switch (uri.getQuery() == null ? "" : uri.getQuery()) {
            case "case=limit" -> htmlDocument(uri, limitHtml);
            case "case=total" -> htmlDocument(uri, totalHtml);
            case "case=failed" -> htmlDocument(uri, failedHtml);
            default -> throw new AssertionError("unexpected article fetch " + uri);
        });
        imageFetcher.respond(url -> switch (url) {
            case "https://articles.example.test/a1.png",
                 "https://articles.example.test/a2.png" -> Optional.of(
                image(url, new byte[100]));
            case "https://articles.example.test/b1.png",
                 "https://articles.example.test/b2.png" -> Optional.of(
                image(url, new byte[800]));
            case "https://articles.example.test/c1.png" ->
                throw new IllegalStateException("remote image failure");
            default -> Optional.empty();
        });

        assertThat(articleContentService.fetchDue()).isEqualTo(3);

        assertThat(articleRow(limitEntry).status()).isEqualTo("READY");
        assertThat(articleRow(totalEntry).status()).isEqualTo("READY");
        assertThat(articleRow(failedEntry).status()).isEqualTo("READY");
        assertThat(imageFetcher.requests()).containsExactlyInAnyOrder(
            a1, a2, b1, b2, c1);
        assertThat(imageCount(limitEntry)).isEqualTo(2);
        assertThat(imageCount(totalEntry)).isEqualTo(1);
        assertThat(imageCount(failedEntry)).isZero();
        assertThat(a3).isNotIn(imageFetcher.requests());
    }

    private static ArticleImage image(String url, byte[] bytes) {
        String hash = java.util.HexFormat.of().formatHex(
            sha256Bytes(bytes));
        return new ArticleImage(url, hash, "image/png", 1, 1, bytes);
    }

    private static byte[] sha256Bytes(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private int imageCount(UUID entryId) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.article_image WHERE feed_entry_id = ?",
            Integer.class,
            entryId);
        return count == null ? 0 : count;
    }

    @Test
    void retryableFailureBacksOffAndBecomesUnavailableAtMaxAttempts() throws Exception {
        UserSession alice = createUserWithSession("alice-retry");
        UUID sourceId = insertSource();
        subscribe(alice.userId(), sourceId);
        UUID entryId = insertEntry(sourceId, ARTICLE_URL);
        fetcher.respond(uri -> {
            throw new ApiException(
                HttpStatus.BAD_GATEWAY, "ARTICLE_TIMEOUT", "Article timed out.", true);
        });

        assertThat(articleContentService.fetchDue()).isEqualTo(1);
        ArticleRow first = articleRow(entryId);
        assertThat(first.status()).isEqualTo("RETRY_WAIT");
        assertThat(first.attemptCount()).isEqualTo(1);
        assertThat(first.lastErrorCode()).isEqualTo("ARTICLE_TIMEOUT");
        assertThat(first.nextAttemptAt()).isNotNull().isAfter(Instant.now());

        // 尚未到退避时间时不会被重复领取。
        assertThat(articleContentService.fetchDue()).isZero();

        // 手动把下次重试时间调到过去，第二次失败达到最大尝试次数后进入 UNAVAILABLE。
        jdbcTemplate.update(
            "UPDATE app.article_content SET next_attempt_at = ? WHERE feed_entry_id = ?",
            Timestamp.from(Instant.now().minusSeconds(1)),
            entryId);
        assertThat(articleContentService.fetchDue()).isEqualTo(1);
        ArticleRow second = articleRow(entryId);
        assertThat(second.status()).isEqualTo("UNAVAILABLE");
        assertThat(second.attemptCount()).isEqualTo(2);
        assertThat(second.lastErrorCode()).isEqualTo("ARTICLE_TIMEOUT");
        assertThat(second.nextAttemptAt()).isNull();

        // 手动重试重置尝试次数和错误，成功后恢复 READY。
        String csrf = csrfTokenFor(alice);
        mockMvc.perform(post("/api/v1/entries/" + entryId + "/content/retry")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.status").value("PENDING"))
            .andExpect(jsonPath("$.content.lastErrorCode").doesNotExist());
        fetcher.respond(uri -> htmlDocument(uri, HTML_BODY));
        assertThat(articleContentService.fetchDue()).isEqualTo(1);
        assertThat(articleRow(entryId).status()).isEqualTo("READY");
    }

    @Test
    void permanentFailuresAndMissingUrlBecomeUnavailableWithoutRetry() {
        UUID sourceId = insertSource();
        UUID unsupportedEntry = insertEntry(sourceId, "https://articles.example.test/pdf");
        UUID noUrlEntry = insertEntry(sourceId, null);
        fetcher.respond(uri -> {
            if (uri.toString().contains("pdf")) {
                throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "ARTICLE_UNSUPPORTED_TYPE",
                    "Article content type is not supported.",
                    false);
            }
            throw new AssertionError("unexpected fetch " + uri);
        });

        assertThat(articleContentService.fetchDue()).isEqualTo(2);

        ArticleRow unsupported = articleRow(unsupportedEntry);
        assertThat(unsupported.status()).isEqualTo("UNAVAILABLE");
        assertThat(unsupported.attemptCount()).isEqualTo(1);
        assertThat(unsupported.lastErrorCode()).isEqualTo("ARTICLE_UNSUPPORTED_TYPE");
        ArticleRow noUrl = articleRow(noUrlEntry);
        assertThat(noUrl.status()).isEqualTo("UNAVAILABLE");
        assertThat(noUrl.attemptCount()).isEqualTo(1);
        assertThat(noUrl.lastErrorCode()).isEqualTo("ENTRY_NO_URL");
        assertThat(fetcher.requests()).hasSize(1);
    }

    @Test
    void expiredFetchingLeaseIsRecoveredAndOtherUserCannotRetry() throws Exception {
        UserSession alice = createUserWithSession("alice-lease");
        UserSession bob = createUserWithSession("bob-lease");
        UUID sourceId = insertSource();
        subscribe(alice.userId(), sourceId);
        UUID entryId = insertEntry(sourceId, ARTICLE_URL);
        jdbcTemplate.update(
            "INSERT INTO app.article_content ("
                + "feed_entry_id, status, attempt_count, lease_owner, lease_until, updated_at"
                + ") VALUES (?, 'FETCHING', 1, 'dead-worker', ?, now())",
            entryId,
            Timestamp.from(Instant.now().minusSeconds(60)));
        fetcher.respond(uri -> htmlDocument(uri, HTML_BODY));

        assertThat(articleContentService.fetchDue()).isEqualTo(1);
        ArticleRow recovered = articleRow(entryId);
        assertThat(recovered.status()).isEqualTo("READY");
        assertThat(recovered.attemptCount()).isEqualTo(2);

        mockMvc.perform(post("/api/v1/entries/" + entryId + "/content/retry")
                .cookie(bob.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrfTokenFor(bob)))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("ENTRY_NOT_FOUND"));
    }

    @Test
    void staleFetchCannotOverwriteContentResetByManualRetry() {
        UUID sourceId = insertSource();
        UUID entryId = insertEntry(sourceId, ARTICLE_URL);
        fetcher.respond(uri -> {
            // 模拟抓取进行期间用户触发手动重试：旧租约被清空，旧任务回写必须失效。
            articleContentService.retryForEntry(entryId);
            return htmlDocument(uri, HTML_BODY);
        });

        assertThat(articleContentService.fetchDue()).isEqualTo(1);
        ArticleRow reset = articleRow(entryId);
        assertThat(reset.status()).isEqualTo("PENDING");
        assertThat(reset.attemptCount()).isZero();
        assertThat(reset.sanitizedHtml()).isNull();

        fetcher.respond(uri -> htmlDocument(uri, HTML_BODY));
        assertThat(articleContentService.fetchDue()).isEqualTo(1);
        ArticleRow ready = articleRow(entryId);
        assertThat(ready.status()).isEqualTo("READY");
        assertThat(ready.attemptCount()).isEqualTo(1);
        assertThat(fetcher.requests()).hasSize(2);
    }

    private ArticleDocument htmlDocument(URI uri, String html) {
        return new ArticleDocument(uri, "text/html", html.getBytes(StandardCharsets.UTF_8));
    }

    private UUID insertSource() {
        UUID sourceId = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.feed_source ("
                + "id, feed_url, site_url, title, description, language, status, poll_status, "
                + "failure_count, created_at, updated_at"
                + ") VALUES (?, ?, ?, ?, ?, 'zh', 'ACTIVE', 'IDLE', 0, now(), now())",
            sourceId,
            "https://feeds.example.test/" + sourceId,
            "https://example.test/",
            "测试来源",
            "测试来源描述");
        return sourceId;
    }

    private void subscribe(UUID userId, UUID sourceId) {
        jdbcTemplate.update(
            "INSERT INTO app.subscription "
                + "(id, user_id, feed_source_id, enabled, created_at, updated_at) "
                + "VALUES (?, ?, ?, true, now(), now())",
            UUID.randomUUID(),
            userId,
            sourceId);
    }

    private UUID insertEntry(UUID sourceId, String canonicalUrl) {
        UUID entryId = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.feed_entry ("
                + "id, feed_source_id, dedupe_key, external_id, canonical_url, title, author, "
                + "summary, published_at, first_seen_at, last_seen_at"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, now(), now())",
            entryId,
            sourceId,
            "test:" + entryId,
            "ext-" + entryId,
            canonicalUrl,
            "正文条目",
            "作者",
            "feed 摘要",
            Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")));
        return entryId;
    }

    private ArticleRow articleRow(UUID entryId) {
        return jdbcTemplate.queryForObject(
            "SELECT status, sanitized_html, plain_text, attempt_count, next_attempt_at, "
                + "last_error_code FROM app.article_content WHERE feed_entry_id = ?",
            (rs, rowNum) -> new ArticleRow(
                rs.getString("status"),
                rs.getString("sanitized_html"),
                rs.getString("plain_text"),
                rs.getInt("attempt_count"),
                rs.getTimestamp("next_attempt_at") == null
                    ? null
                    : rs.getTimestamp("next_attempt_at").toInstant(),
                rs.getString("last_error_code")),
            entryId);
    }

    private String csrfTokenFor(UserSession user) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/auth/me").cookie(user.cookie()))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return json.path("csrfToken").asText();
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
        return new UserSession(
            userId, email, new Cookie(AuthController.SESSION_COOKIE_NAME, rawToken));
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private record ArticleRow(
        String status,
        String sanitizedHtml,
        String plainText,
        int attemptCount,
        Instant nextAttemptAt,
        String lastErrorCode) {
    }

    private record UserSession(UUID userId, String email, Cookie cookie) {
    }

    static class StubArticleFetcher implements ArticleFetcher {

        private final List<URI> requests = new CopyOnWriteArrayList<>();
        private volatile Function<URI, ArticleDocument> handler =
            uri -> {
                throw new AssertionError("unexpected article fetch " + uri);
            };

        void reset() {
            requests.clear();
            handler = uri -> {
                throw new AssertionError("unexpected article fetch " + uri);
            };
        }

        void respond(Function<URI, ArticleDocument> handler) {
            this.handler = handler;
        }

        List<URI> requests() {
            return List.copyOf(requests);
        }

        @Override
        public ArticleDocument fetch(URI uri) {
            requests.add(uri);
            return handler.apply(uri);
        }
    }

    static class StubArticleImageFetcher implements ArticleImageFetcher {

        private final List<String> requests = new CopyOnWriteArrayList<>();
        private volatile Function<String, Optional<ArticleImage>> handler =
            url -> Optional.empty();

        void reset() {
            requests.clear();
            handler = url -> Optional.empty();
        }

        void respond(Function<String, Optional<ArticleImage>> handler) {
            this.handler = handler;
        }

        List<String> requests() {
            return List.copyOf(requests);
        }

        @Override
        public Optional<ArticleImage> fetch(String sourceUrl) {
            requests.add(sourceUrl);
            return handler.apply(sourceUrl);
        }
    }

    @TestConfiguration
    static class ArticleTestConfig {

        @Bean
        @Primary
        StubArticleFetcher stubArticleFetcher() {
            return new StubArticleFetcher();
        }

        @Bean
        @Primary
        StubArticleImageFetcher stubArticleImageFetcher() {
            return new StubArticleImageFetcher();
        }
    }
}
