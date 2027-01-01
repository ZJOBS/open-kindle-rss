package com.openkindlerss.library;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.openkindlerss.identity.adapter.web.AuthController;
import com.openkindlerss.support.PostgresIntegrationTest;
import jakarta.servlet.http.Cookie;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 阶段 4.2 条目列表、搜索、过滤、收藏与用户隔离集成测试
 * （真实嵌入式 PostgreSQL 17.12.0 + MockMvc，不访问外网）。
 */
@SpringBootTest
@AutoConfigureMockMvc
class EntryLibraryIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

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
    }

    @BeforeEach
    void cleanTables() {
        jdbcTemplate.update("DELETE FROM app.filter_rule");
        jdbcTemplate.update("DELETE FROM app.favorite");
        jdbcTemplate.update("DELETE FROM app.article_image");
        jdbcTemplate.update("DELETE FROM app.article_content");
        jdbcTemplate.update("DELETE FROM app.subscription");
        jdbcTemplate.update("DELETE FROM app.poll_run");
        jdbcTemplate.update("DELETE FROM app.feed_entry");
        jdbcTemplate.update("DELETE FROM app.feed_source");
    }

    @Test
    void entryListRequiresAuthAndSupportsStablePaginationAndFilters() throws Exception {
        UserSession alice = createUserWithSession("alice-list");
        UserSession bob = createUserWithSession("bob-list");
        UUID sharedSource = insertSource("共享源");
        UUID aliceSource = insertSource("Alice 源");
        UUID bobSource = insertSource("Bob 源");
        subscribe(alice.userId(), sharedSource);
        subscribe(alice.userId(), aliceSource);
        subscribe(bob.userId(), sharedSource);
        subscribe(bob.userId(), bobSource);

        UUID a1 = insertEntry(sharedSource, "Alpha 标题关键词", "Author One", "摘要一",
            "https://example.test/a1", "2026-01-03T10:00:00Z", "2026-01-03T11:00:00Z");
        UUID a2 = insertEntry(sharedSource, "无关键词标题", "Author Two", "普通摘要",
            "https://example.test/a2", "2026-01-02T10:00:00Z", "2026-01-02T11:00:00Z");
        insertReadyContent(a2, "<p>这里有深海关键词 和正文</p>", "这里有深海关键词 和正文");
        UUID a3 = insertEntry(sharedSource, "元数据关键词 无正文", null, null,
            null, null, "2026-01-01T10:00:00Z");
        UUID b1 = insertEntry(aliceSource, "Alice 专属最新", "作者B", "普通摘要",
            "https://example.test/b1", "2026-01-04T10:00:00Z", "2026-01-04T11:00:00Z");
        UUID c1 = insertEntry(bobSource, "Bob 专属", null, null,
            null, "2026-01-05T10:00:00Z", "2026-01-05T11:00:00Z");

        mockMvc.perform(get("/api/v1/entries"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));
        mockMvc.perform(get("/api/v1/favorites"))
            .andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/v1/entries/" + a1 + "/favorite"))
            .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/v1/entries/" + a1 + "/favorite"))
            .andExpect(status().isUnauthorized());

        // Alice 只看到自己订阅来源的条目，按生效时间（发布时间优先，否则首次抓取时间）倒序。
        mockMvc.perform(get("/api/v1/entries").cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(4)))
            .andExpect(jsonPath("$.items[0].id").value(b1.toString()))
            .andExpect(jsonPath("$.items[0].sourceTitle").value("Alice 源"))
            .andExpect(jsonPath("$.items[0].favorite").value(false))
            .andExpect(jsonPath("$.items[1].id").value(a1.toString()))
            .andExpect(jsonPath("$.items[2].id").value(a2.toString()))
            .andExpect(jsonPath("$.items[3].id").value(a3.toString()))
            .andExpect(jsonPath("$.items[3].publishedAt").value(nullValue()))
            .andExpect(jsonPath("$.nextCursor").value(nullValue()));

        // Bob 看到共享源与自己的专属源，看不到 Alice 专属源；C1 对 Bob 可见但对 Alice 不可见。
        mockMvc.perform(get("/api/v1/entries").cookie(bob.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(4)))
            .andExpect(jsonPath("$.items[0].id").value(c1.toString()))
            .andExpect(jsonPath("$.items[1].id").value(a1.toString()))
            .andExpect(jsonPath("$.items[2].id").value(a2.toString()))
            .andExpect(jsonPath("$.items[3].id").value(a3.toString()));
        mockMvc.perform(get("/api/v1/entries")
                .cookie(alice.cookie())
                .param("query", "Bob 专属"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(0)));

        // 稳定游标分页：两页不重复、不遗漏。
        MvcResult firstPage = mockMvc.perform(get("/api/v1/entries")
                .cookie(alice.cookie())
                .param("limit", "2"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(2)))
            .andExpect(jsonPath("$.items[0].id").value(b1.toString()))
            .andExpect(jsonPath("$.items[1].id").value(a1.toString()))
            .andExpect(jsonPath("$.nextCursor").isNotEmpty())
            .andReturn();
        String cursor = json(firstPage).path("nextCursor").asText();
        mockMvc.perform(get("/api/v1/entries")
                .cookie(alice.cookie())
                .param("limit", "2")
                .param("cursor", cursor))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(2)))
            .andExpect(jsonPath("$.items[0].id").value(a2.toString()))
            .andExpect(jsonPath("$.items[1].id").value(a3.toString()))
            .andExpect(jsonPath("$.nextCursor").value(nullValue()));

        // 来源过滤。
        mockMvc.perform(get("/api/v1/entries")
                .cookie(alice.cookie())
                .param("feedSourceId", sharedSource.toString()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(3)))
            .andExpect(jsonPath("$.items[0].id").value(a1.toString()))
            .andExpect(jsonPath("$.items[1].id").value(a2.toString()))
            .andExpect(jsonPath("$.items[2].id").value(a3.toString()));

        // 搜索覆盖标题、作者、摘要、READY 正文纯文本；无正文条目仍可按元数据命中。
        assertSearchIds(alice, "标题关键词", a1);
        assertSearchIds(alice, "Author One", a1);
        assertSearchIds(alice, "摘要一", a1);
        assertSearchIds(alice, "深海关键词", a2);
        assertSearchIds(alice, "元数据关键词", a3);
        // 非 READY 正文不参与搜索，即使表里残留纯文本。
        jdbcTemplate.update(
            "UPDATE app.article_content SET status = 'UNAVAILABLE' WHERE feed_entry_id = ?",
            a2);
        assertSearchIds(alice, "深海关键词");
        jdbcTemplate.update(
            "UPDATE app.article_content SET status = 'READY' WHERE feed_entry_id = ?",
            a2);
        // LIKE 通配符按字面转义，不匹配全部条目。
        mockMvc.perform(get("/api/v1/entries")
                .cookie(alice.cookie())
                .param("query", "%"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(0)));
        mockMvc.perform(get("/api/v1/entries")
                .cookie(alice.cookie())
                .param("query", "_"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(0)));

        // 时间范围 [from, to) 作用于生效时间，支持带时区偏移的 ISO-8601 输入。
        mockMvc.perform(get("/api/v1/entries")
                .cookie(alice.cookie())
                .param("from", "2026-01-02T00:00:00Z")
                .param("to", "2026-01-04T00:00:00Z"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(2)))
            .andExpect(jsonPath("$.items[0].id").value(a1.toString()))
            .andExpect(jsonPath("$.items[1].id").value(a2.toString()));
        mockMvc.perform(get("/api/v1/entries")
                .cookie(alice.cookie())
                .param("from", "2026-01-02T08:00:00+08:00")
                .param("to", "2026-01-03T00:00:00Z"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(1)))
            .andExpect(jsonPath("$.items[0].id").value(a2.toString()));

        // 收藏状态过滤。
        mockMvc.perform(put("/api/v1/entries/" + a1 + "/favorite")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrfTokenFor(alice)))
            .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/entries")
                .cookie(alice.cookie())
                .param("favorite", "true"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(1)))
            .andExpect(jsonPath("$.items[0].id").value(a1.toString()))
            .andExpect(jsonPath("$.items[0].favorite").value(true));
        mockMvc.perform(get("/api/v1/entries")
                .cookie(alice.cookie())
                .param("favorite", "false"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(3)))
            .andExpect(jsonPath("$.items[0].id").value(b1.toString()))
            .andExpect(jsonPath("$.items[1].id").value(a2.toString()))
            .andExpect(jsonPath("$.items[2].id").value(a3.toString()));
    }

    @Test
    void favoritesAreIdempotentIsolatedAndPaginated() throws Exception {
        UserSession alice = createUserWithSession("alice-fav");
        UserSession bob = createUserWithSession("bob-fav");
        UUID sharedSource = insertSource("共享源");
        UUID aliceSource = insertSource("Alice 源");
        UUID bobSource = insertSource("Bob 源");
        subscribe(alice.userId(), sharedSource);
        subscribe(alice.userId(), aliceSource);
        subscribe(bob.userId(), sharedSource);
        subscribe(bob.userId(), bobSource);
        UUID a1 = insertEntry(sharedSource, "共享条目一", "Author One", "摘要一",
            "https://example.test/a1", "2026-01-03T10:00:00Z", "2026-01-03T11:00:00Z");
        UUID a2 = insertEntry(sharedSource, "共享条目二", "Author Two", "摘要二",
            "https://example.test/a2", "2026-01-02T10:00:00Z", "2026-01-02T11:00:00Z");
        UUID b1 = insertEntry(aliceSource, "Alice 专属", null, null,
            null, "2026-01-04T10:00:00Z", "2026-01-04T11:00:00Z");
        UUID c1 = insertEntry(bobSource, "Bob 专属", null, null,
            null, "2026-01-05T10:00:00Z", "2026-01-05T11:00:00Z");
        String aliceCsrf = csrfTokenFor(alice);
        String bobCsrf = csrfTokenFor(bob);

        mockMvc.perform(put("/api/v1/entries/" + a1 + "/favorite")
                .cookie(alice.cookie()))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));
        mockMvc.perform(put("/api/v1/entries/" + a1 + "/favorite")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.entryId").value(a1.toString()))
            .andExpect(jsonPath("$.favorite").value(true));
        mockMvc.perform(put("/api/v1/entries/" + a1 + "/favorite")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
            .andExpect(status().isOk());
        assertThat(favoriteCount(alice.userId(), a1)).isEqualTo(1);

        mockMvc.perform(delete("/api/v1/entries/" + a1 + "/favorite")
                .cookie(alice.cookie()))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));
        assertThat(favoriteCount(alice.userId(), a1)).isEqualTo(1);
        mockMvc.perform(delete("/api/v1/entries/" + a1 + "/favorite")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
            .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/v1/entries/" + a1 + "/favorite")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
            .andExpect(status().isNoContent());
        assertThat(favoriteCount(alice.userId(), a1)).isZero();
        mockMvc.perform(get("/api/v1/entries/" + a1).cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.entry.favorite").value(false));

        // 未订阅且未收藏的条目不能收藏/取消收藏，统一 404 防枚举。
        mockMvc.perform(put("/api/v1/entries/" + b1 + "/favorite")
                .cookie(bob.cookie())
                .header(AuthController.CSRF_HEADER_NAME, bobCsrf))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("ENTRY_NOT_FOUND"));
        mockMvc.perform(delete("/api/v1/entries/" + b1 + "/favorite")
                .cookie(bob.cookie())
                .header(AuthController.CSRF_HEADER_NAME, bobCsrf))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("ENTRY_NOT_FOUND"));
        mockMvc.perform(put("/api/v1/entries/" + UUID.randomUUID() + "/favorite")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("ENTRY_NOT_FOUND"));

        // 按收藏时间倒序分页，且只返回当前用户自己的收藏。
        mockMvc.perform(put("/api/v1/entries/" + a1 + "/favorite")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
            .andExpect(status().isOk());
        mockMvc.perform(put("/api/v1/entries/" + a2 + "/favorite")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
            .andExpect(status().isOk());
        setFavoriteCreatedAt(alice.userId(), a1, "2026-02-01T00:00:00Z");
        setFavoriteCreatedAt(alice.userId(), a2, "2026-02-02T00:00:00Z");
        MvcResult firstFavoritePage = mockMvc.perform(get("/api/v1/favorites")
                .cookie(alice.cookie())
                .param("limit", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(1)))
            .andExpect(jsonPath("$.items[0].id").value(a2.toString()))
            .andExpect(jsonPath("$.items[0].favorite").value(true))
            .andExpect(jsonPath("$.nextCursor").isNotEmpty())
            .andReturn();
        mockMvc.perform(get("/api/v1/favorites")
                .cookie(alice.cookie())
                .param("limit", "1")
                .param("cursor", json(firstFavoritePage).path("nextCursor").asText()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(1)))
            .andExpect(jsonPath("$.items[0].id").value(a1.toString()))
            .andExpect(jsonPath("$.nextCursor").value(nullValue()));

        mockMvc.perform(get("/api/v1/favorites").cookie(bob.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(0)));

        // Bob 可独立收藏共享源条目；Alice 取消收藏不影响 Bob。
        mockMvc.perform(put("/api/v1/entries/" + a1 + "/favorite")
                .cookie(bob.cookie())
                .header(AuthController.CSRF_HEADER_NAME, bobCsrf))
            .andExpect(status().isOk());
        mockMvc.perform(delete("/api/v1/entries/" + a1 + "/favorite")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
            .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/favorites").cookie(bob.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(1)))
            .andExpect(jsonPath("$.items[0].id").value(a1.toString()));
        mockMvc.perform(get("/api/v1/favorites").cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(1)))
            .andExpect(jsonPath("$.items[0].id").value(a2.toString()));

        // 取消订阅后：收藏条目仍可通过收藏列表与详情访问，但不再出现在订阅条目列表；
        // 取消收藏后不再对原订阅用户可见。
        mockMvc.perform(put("/api/v1/entries/" + b1 + "/favorite")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
            .andExpect(status().isOk());
        deleteSubscription(alice.userId(), aliceSource);
        mockMvc.perform(get("/api/v1/entries").cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(2)));
        mockMvc.perform(get("/api/v1/favorites").cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(2)));
        mockMvc.perform(get("/api/v1/entries/" + b1).cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.entry.favorite").value(true));
        mockMvc.perform(delete("/api/v1/entries/" + b1 + "/favorite")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
            .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/entries/" + b1).cookie(alice.cookie()))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("ENTRY_NOT_FOUND"));
        mockMvc.perform(delete("/api/v1/entries/" + b1 + "/favorite")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
            .andExpect(status().isNotFound());
    }

    @Test
    void entryAndFavoriteQueryValidationReturnsStructuredErrors() throws Exception {
        UserSession alice = createUserWithSession("alice-valid");
        String longQuery = "x".repeat(201);

        mockMvc.perform(get("/api/v1/entries").cookie(alice.cookie()).param("limit", "0"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_PAGE_SIZE"));
        mockMvc.perform(get("/api/v1/entries").cookie(alice.cookie()).param("limit", "101"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_PAGE_SIZE"));
        mockMvc.perform(get("/api/v1/entries").cookie(alice.cookie()).param("cursor", "bad"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_CURSOR"));
        mockMvc.perform(get("/api/v1/entries")
                .cookie(alice.cookie())
                .param("query", longQuery))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_QUERY"));
        mockMvc.perform(get("/api/v1/entries")
                .cookie(alice.cookie())
                .param("from", "not-a-time"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_TIME_RANGE"));
        mockMvc.perform(get("/api/v1/entries")
                .cookie(alice.cookie())
                .param("from", "2026-01-03T00:00:00Z")
                .param("to", "2026-01-03T00:00:00Z"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_TIME_RANGE"));
        mockMvc.perform(get("/api/v1/entries")
                .cookie(alice.cookie())
                .param("from", "2026-01-04T00:00:00Z")
                .param("to", "2026-01-03T00:00:00Z"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_TIME_RANGE"));
        mockMvc.perform(get("/api/v1/entries")
                .cookie(alice.cookie())
                .param("feedSourceId", "bad"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

        mockMvc.perform(get("/api/v1/favorites").cookie(alice.cookie()).param("limit", "0"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_PAGE_SIZE"));
        mockMvc.perform(get("/api/v1/favorites").cookie(alice.cookie()).param("limit", "101"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_PAGE_SIZE"));
        mockMvc.perform(get("/api/v1/favorites").cookie(alice.cookie()).param("cursor", "bad"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_CURSOR"));
    }

    private void assertSearchIds(UserSession user, String query, UUID... expected) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/entries")
                .cookie(user.cookie())
                .param("query", query))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(expected.length)))
            .andReturn();
        JsonNode items = json(result).path("items");
        for (int i = 0; i < expected.length; i++) {
            assertThat(items.get(i).path("id").asText()).isEqualTo(expected[i].toString());
        }
    }

    private UUID insertSource(String title) {
        UUID sourceId = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.feed_source ("
                + "id, feed_url, site_url, title, description, language, status, poll_status, "
                + "failure_count, created_at, updated_at"
                + ") VALUES (?, ?, ?, ?, ?, 'zh', 'ACTIVE', 'IDLE', 0, now(), now())",
            sourceId,
            "https://feeds.example.test/" + sourceId,
            "https://example.test/",
            title,
            title + " 描述");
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

    private void deleteSubscription(UUID userId, UUID sourceId) {
        jdbcTemplate.update(
            "DELETE FROM app.subscription WHERE user_id = ? AND feed_source_id = ?",
            userId,
            sourceId);
    }

    private UUID insertEntry(
        UUID sourceId,
        String title,
        String author,
        String summary,
        String canonicalUrl,
        String publishedAt,
        String firstSeenAt) {
        UUID entryId = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.feed_entry ("
                + "id, feed_source_id, dedupe_key, external_id, canonical_url, title, author, "
                + "summary, published_at, first_seen_at, last_seen_at"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            entryId,
            sourceId,
            "test:" + entryId,
            "ext-" + entryId,
            canonicalUrl,
            title,
            author,
            summary,
            publishedAt == null ? null : Timestamp.from(Instant.parse(publishedAt)),
            Timestamp.from(Instant.parse(firstSeenAt)),
            Timestamp.from(Instant.parse(firstSeenAt)));
        return entryId;
    }

    private void insertReadyContent(UUID entryId, String sanitizedHtml, String plainText) {
        jdbcTemplate.update(
            "INSERT INTO app.article_content ("
                + "feed_entry_id, status, sanitized_html, plain_text, extractor_name, "
                + "processor_version, fetched_at, attempt_count, updated_at"
                + ") VALUES (?, 'READY', ?, ?, 'readability4j+jsoup', 'v1', now(), 0, now())",
            entryId,
            sanitizedHtml,
            plainText);
    }

    private void setFavoriteCreatedAt(UUID userId, UUID entryId, String instant) {
        jdbcTemplate.update(
            "UPDATE app.favorite SET created_at = ? WHERE user_id = ? AND feed_entry_id = ?",
            Timestamp.from(Instant.parse(instant)),
            userId,
            entryId);
    }

    private int favoriteCount(UUID userId, UUID entryId) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.favorite WHERE user_id = ? AND feed_entry_id = ?",
            Integer.class,
            userId,
            entryId);
        return count == null ? 0 : count;
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private String csrfTokenFor(UserSession user) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/auth/me").cookie(user.cookie()))
            .andExpect(status().isOk())
            .andReturn();
        String token = json(result).path("csrfToken").asText();
        assertThat(token).isNotBlank();
        return token;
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
            return MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private record UserSession(UUID userId, String email, Cookie cookie) {
    }
}
