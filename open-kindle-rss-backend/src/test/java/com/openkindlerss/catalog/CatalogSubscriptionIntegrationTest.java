package com.openkindlerss.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.openkindlerss.catalog.application.FeedFetcher;
import com.openkindlerss.catalog.application.FeedUrlPolicy;
import com.openkindlerss.catalog.application.FetchedDocument;
import com.openkindlerss.catalog.application.HostResolver;
import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.identity.adapter.web.AuthController;
import com.openkindlerss.support.PostgresIntegrationTest;
import jakarta.servlet.http.Cookie;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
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
 * 来源目录、手动发现和订阅管理的端到端集成测试（真实 PostgreSQL + 模拟外部 Feed 抓取）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(CatalogSubscriptionIntegrationTest.FakeFeedConfig.class)
class CatalogSubscriptionIntegrationTest extends PostgresIntegrationTest {

    private static final String RSS_BODY = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"><channel>
              <title>Example Feed</title>
              <link>https://example.com/</link>
              <description>Example description</description>
              <language>en</language>
              <item><title>One</title><link>https://example.com/1</link></item>
            </channel></rss>
            """;

    private static final String ATOM_BODY = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <title>Atom Feed</title>
              <link href="https://example.com/atom"/>
              <id>urn:uuid:60a76c80-d399-11d9-b93C-0003939e0af6</id>
              <updated>2026-01-01T00:00:00Z</updated>
              <entry><title>Entry</title><id>urn:uuid:1225c695-cfb8-4ebb-aaaa-80da344efa6a</id></entry>
            </feed>
            """;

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
        registry.add("catalog.bulk-max", () -> "3");
    }

    @BeforeEach
    void cleanCatalogTables() {
        jdbcTemplate.update("DELETE FROM app.subscription");
        jdbcTemplate.update("DELETE FROM app.feed_entry");
        jdbcTemplate.update("DELETE FROM app.feed_source");
    }

    @Test
    void catalogAndSubscriptionRoutesRequireSession() throws Exception {
        mockMvc.perform(get("/api/v1/catalog/feeds"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));
        mockMvc.perform(post("/api/v1/catalog/discover")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://feeds.example.test/rss\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/subscriptions"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/subscriptions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"feedSourceId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void discoverUpsertsCatalogSourceWithoutSubscribingAndRejectsUnsafeUrls() throws Exception {
        UserSession alice = createUserWithSession("alice-discover");
        String csrf = csrfTokenFor(alice);

        mockMvc.perform(post("/api/v1/catalog/discover")
                        .cookie(alice.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, csrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://site.example.test/\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(true))
                .andExpect(jsonPath("$.source.feedUrl").value("https://site.example.test/rss"))
                .andExpect(jsonPath("$.source.title").value("Example Feed"))
                .andExpect(jsonPath("$.source.siteUrl").value("https://example.com/"))
                .andExpect(jsonPath("$.source.status").value("ACTIVE"));

        assertThat(sourceCount()).isEqualTo(1);
        assertThat(subscriptionCount()).isZero();

        MvcResult repeated = mockMvc.perform(post("/api/v1/catalog/discover")
                        .cookie(alice.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, csrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://site.example.test/\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(false))
                .andReturn();
        assertThat(sourceCount()).isEqualTo(1);
        assertThat(json(repeated).path("source").path("id").asText()).isEqualTo(
                firstSourceId());

        mockMvc.perform(post("/api/v1/catalog/discover")
                        .cookie(alice.cookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://feeds.example.test/rss\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));

        mockMvc.perform(post("/api/v1/catalog/discover")
                        .cookie(alice.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, csrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"ftp://feeds.example.test/rss\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_FEED_URL"));

        mockMvc.perform(post("/api/v1/catalog/discover")
                        .cookie(alice.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, csrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"http://127.0.0.1/feed\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("FEED_URL_BLOCKED"));

        mockMvc.perform(post("/api/v1/catalog/discover")
                        .cookie(alice.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, csrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://feeds.example.test/malformed\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("FEED_PARSE_FAILED"));

        mockMvc.perform(post("/api/v1/catalog/discover")
                        .cookie(alice.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, csrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://feeds.example.test/empty\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("FEED_NOT_FOUND"));

        assertThat(sourceCount()).isEqualTo(1);
        assertThat(subscriptionCount()).isZero();
    }

    @Test
    void catalogSearchPaginationAndSubscribedFlagAreUserScoped() throws Exception {
        UserSession alice = createUserWithSession("alice-catalog");
        UserSession bob = createUserWithSession("bob-catalog");
        String aliceCsrf = csrfTokenFor(alice);

        JsonNode rssSource = discover(alice, aliceCsrf, "https://feeds.example.test/rss");
        JsonNode atomSource = discover(alice, aliceCsrf, "https://feeds.example.test/atom");
        JsonNode thirdSource = discover(alice, aliceCsrf, "https://feeds.example.test/third");

        setUpdatedAt(rssSource.path("source").path("id").asText(), "2026-01-01T00:00:00Z");
        setUpdatedAt(atomSource.path("source").path("id").asText(), "2026-01-02T00:00:00Z");
        setUpdatedAt(thirdSource.path("source").path("id").asText(), "2026-01-03T00:00:00Z");

        MvcResult subscribe = mockMvc.perform(post("/api/v1/subscriptions")
                        .cookie(alice.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"feedSourceId\":\"" + rssSource.path("source").path("id").asText() + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        String subscriptionId = json(subscribe).path("subscription").path("id").asText();

        MvcResult firstPage = mockMvc.perform(get("/api/v1/catalog/feeds")
                        .cookie(alice.cookie())
                        .param("limit", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].title").value("Third Feed"))
                .andExpect(jsonPath("$.items[1].title").value("Atom Feed"))
                .andExpect(jsonPath("$.items[0].subscribed").value(false))
                .andExpect(jsonPath("$.nextCursor").isNotEmpty())
                .andReturn();
        String cursor = json(firstPage).path("nextCursor").asText();

        mockMvc.perform(get("/api/v1/catalog/feeds")
                        .cookie(alice.cookie())
                        .param("limit", "2")
                        .param("cursor", cursor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].title").value("Example Feed"))
                .andExpect(jsonPath("$.items[0].subscribed").value(true))
                .andExpect(jsonPath("$.items[0].subscriptionId").value(subscriptionId))
                .andExpect(jsonPath("$.nextCursor").value(nullValue()));

        mockMvc.perform(get("/api/v1/catalog/feeds")
                        .cookie(bob.cookie())
                        .param("query", "Third Feed"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].title").value("Third Feed"))
                .andExpect(jsonPath("$.items[0].subscribed").value(false))
                .andExpect(jsonPath("$.items[0].subscriptionId").value(nullValue()));

        // 用户输入中的 LIKE 通配符必须被转义，不能匹配全部来源。
        mockMvc.perform(get("/api/v1/catalog/feeds")
                        .cookie(bob.cookie())
                        .param("query", "%"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)));

        mockMvc.perform(get("/api/v1/catalog/feeds").cookie(alice.cookie()).param("limit", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_PAGE_SIZE"));
        mockMvc.perform(get("/api/v1/catalog/feeds").cookie(alice.cookie()).param("limit", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_PAGE_SIZE"));
        mockMvc.perform(get("/api/v1/catalog/feeds").cookie(alice.cookie()).param("cursor", "bad"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_CURSOR"));
    }

    @Test
    void subscriptionsAreUserScopedAndSupportCreateUpdateStatusDelete() throws Exception {
        UserSession alice = createUserWithSession("alice-subs");
        UserSession bob = createUserWithSession("bob-subs");
        String aliceCsrf = csrfTokenFor(alice);
        String bobCsrf = csrfTokenFor(bob);
        JsonNode source = discover(alice, aliceCsrf, "https://feeds.example.test/rss");
        String sourceId = source.path("source").path("id").asText();

        MvcResult created = mockMvc.perform(post("/api/v1/subscriptions")
                        .cookie(alice.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"feedSourceId\":\"" + sourceId + "\",\"displayName\":\"  My Feed  \"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(true))
                .andExpect(jsonPath("$.subscription.feedSourceId").value(sourceId))
                .andExpect(jsonPath("$.subscription.enabled").value(true))
                .andExpect(jsonPath("$.subscription.displayName").value("My Feed"))
                .andExpect(jsonPath("$.subscription.feedUrl").value("https://feeds.example.test/rss"))
                .andExpect(jsonPath("$.subscription.title").value("Example Feed"))
                .andReturn();
        String subscriptionId = json(created).path("subscription").path("id").asText();

        mockMvc.perform(post("/api/v1/subscriptions")
                        .cookie(alice.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"feedSourceId\":\"" + sourceId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(false))
                .andExpect(jsonPath("$.subscription.id").value(subscriptionId))
                .andExpect(jsonPath("$.subscription.displayName").value("My Feed"));

        mockMvc.perform(get("/api/v1/subscriptions").cookie(alice.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(subscriptionId));
        mockMvc.perform(get("/api/v1/subscriptions").cookie(bob.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)));

        // 用户 B 不能读取、修改或删除用户 A 的订阅。
        mockMvc.perform(patch("/api/v1/subscriptions/" + subscriptionId)
                        .cookie(bob.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, bobCsrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("SUBSCRIPTION_NOT_FOUND"));
        mockMvc.perform(delete("/api/v1/subscriptions/" + subscriptionId)
                        .cookie(bob.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, bobCsrf))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/subscriptions/" + subscriptionId + "/status")
                        .cookie(bob.cookie()))
                .andExpect(status().isNotFound());

        mockMvc.perform(patch("/api/v1/subscriptions/" + subscriptionId)
                        .cookie(alice.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("NO_CHANGES"));

        mockMvc.perform(patch("/api/v1/subscriptions/" + subscriptionId)
                        .cookie(alice.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false,\"displayName\":\"Renamed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscription.enabled").value(false))
                .andExpect(jsonPath("$.subscription.displayName").value("Renamed"));

        mockMvc.perform(patch("/api/v1/subscriptions/" + subscriptionId)
                        .cookie(alice.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscription.displayName").value(nullValue()));

        jdbcTemplate.update(
                "INSERT INTO app.feed_entry "
                        + "(id, feed_source_id, dedupe_key, title, first_seen_at, last_seen_at) "
                        + "VALUES (?, ?, 'entry-1', 'Entry', now(), now())",
                UUID.randomUUID(),
                UUID.fromString(sourceId));
        mockMvc.perform(get("/api/v1/subscriptions/" + subscriptionId + "/status")
                        .cookie(alice.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscription.id").value(subscriptionId))
                .andExpect(jsonPath("$.subscription.pollStatus").value("IDLE"))
                .andExpect(jsonPath("$.entryCount").value(1));

        // 写请求缺少 CSRF 时不得产生副作用。
        mockMvc.perform(patch("/api/v1/subscriptions/" + subscriptionId)
                        .cookie(alice.cookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));
        mockMvc.perform(delete("/api/v1/subscriptions/" + subscriptionId)
                        .cookie(alice.cookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));
        mockMvc.perform(post("/api/v1/subscriptions")
                        .cookie(alice.cookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"feedSourceId\":\"" + sourceId + "\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/v1/subscriptions/" + subscriptionId)
                        .cookie(alice.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/v1/subscriptions/" + subscriptionId)
                        .cookie(alice.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/subscriptions").cookie(alice.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)));
        // 取消订阅不删除共享源。
        assertThat(sourceCount()).isEqualTo(1);

        mockMvc.perform(post("/api/v1/subscriptions")
                        .cookie(alice.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"feedSourceId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("FEED_SOURCE_NOT_FOUND"));
    }

    @Test
    void bulkOperationsReturnPerItemResultsAndEnforceServerLimit() throws Exception {
        UserSession alice = createUserWithSession("alice-bulk");
        UserSession bob = createUserWithSession("bob-bulk");
        String aliceCsrf = csrfTokenFor(alice);
        String bobCsrf = csrfTokenFor(bob);
        String rssId = discover(alice, aliceCsrf, "https://feeds.example.test/rss")
                .path("source").path("id").asText();
        String atomId = discover(alice, aliceCsrf, "https://feeds.example.test/atom")
                .path("source").path("id").asText();
        String thirdId = discover(alice, aliceCsrf, "https://feeds.example.test/third")
                .path("source").path("id").asText();

        MvcResult created = mockMvc.perform(post("/api/v1/subscriptions/bulk")
                        .cookie(alice.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operations\":["
                                + "{\"type\":\"SUBSCRIBE\",\"feedSourceId\":\"" + rssId + "\"},"
                                + "{\"type\":\"SUBSCRIBE\",\"feedSourceId\":\"" + rssId + "\"},"
                                + "{\"type\":\"SUBSCRIBE\",\"feedSourceId\":\"" + atomId + "\"}"
                                + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(3)))
                .andExpect(jsonPath("$.results[0].status").value("OK"))
                .andExpect(jsonPath("$.results[0].created").value(true))
                .andExpect(jsonPath("$.results[1].status").value("OK"))
                .andExpect(jsonPath("$.results[1].created").value(false))
                .andExpect(jsonPath("$.results[2].status").value("OK"))
                .andReturn();
        JsonNode results = json(created).path("results");
        String rssSubscriptionId = results.get(0).path("subscriptionId").asText();
        String atomSubscriptionId = results.get(2).path("subscriptionId").asText();
        assertThat(results.get(0).path("index").asInt()).isZero();
        assertThat(results.get(1).path("index").asInt()).isEqualTo(1);
        assertThat(results.get(2).path("index").asInt()).isEqualTo(2);

        MvcResult partial = mockMvc.perform(post("/api/v1/subscriptions/bulk")
                        .cookie(alice.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operations\":["
                                + "{\"type\":\"UPDATE\",\"subscriptionId\":\"" + rssSubscriptionId
                                + "\",\"enabled\":false},"
                                + "{\"type\":\"UNSUBSCRIBE\",\"subscriptionId\":\"" + atomSubscriptionId + "\"},"
                                + "{\"type\":\"UPDATE\",\"subscriptionId\":\"" + UUID.randomUUID()
                                + "\",\"enabled\":true}"
                                + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].status").value("OK"))
                .andExpect(jsonPath("$.results[1].status").value("OK"))
                .andExpect(jsonPath("$.results[2].status").value("ERROR"))
                .andExpect(jsonPath("$.results[2].errorCode").value("SUBSCRIPTION_NOT_FOUND"))
                .andReturn();
        assertThat(json(partial).path("results").get(2).path("retryable").asBoolean()).isFalse();

        mockMvc.perform(get("/api/v1/subscriptions").cookie(alice.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(rssSubscriptionId))
                .andExpect(jsonPath("$.items[0].enabled").value(false));

        // 用户 B 批量更新用户 A 的订阅只得到逐项错误，不能修改 A 的数据。
        mockMvc.perform(post("/api/v1/subscriptions/bulk")
                        .cookie(bob.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, bobCsrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operations\":[{\"type\":\"UPDATE\",\"subscriptionId\":\""
                                + rssSubscriptionId + "\",\"enabled\":true}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].status").value("ERROR"))
                .andExpect(jsonPath("$.results[0].errorCode").value("SUBSCRIPTION_NOT_FOUND"));
        mockMvc.perform(get("/api/v1/subscriptions").cookie(alice.cookie()))
                .andExpect(jsonPath("$.items[0].enabled").value(false));

        mockMvc.perform(post("/api/v1/subscriptions/bulk")
                        .cookie(alice.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operations\":["
                                + "{\"type\":\"SUBSCRIBE\",\"feedSourceId\":\"" + thirdId + "\"},"
                                + "{\"type\":\"SUBSCRIBE\",\"feedSourceId\":\"" + thirdId + "\"},"
                                + "{\"type\":\"SUBSCRIBE\",\"feedSourceId\":\"" + thirdId + "\"},"
                                + "{\"type\":\"SUBSCRIBE\",\"feedSourceId\":\"" + thirdId + "\"}"
                                + "]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("BULK_LIMIT_EXCEEDED"));

        mockMvc.perform(post("/api/v1/subscriptions/bulk")
                        .cookie(alice.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operations\":[{\"type\":\"UNKNOWN\"}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].status").value("ERROR"))
                .andExpect(jsonPath("$.results[0].errorCode").value("INVALID_OPERATION"));

        mockMvc.perform(post("/api/v1/subscriptions/bulk")
                        .cookie(alice.cookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operations\":[{\"type\":\"SUBSCRIBE\",\"feedSourceId\":\""
                                + thirdId + "\"}]}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));
    }

    private JsonNode discover(UserSession user, String csrf, String url) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/catalog/discover")
                        .cookie(user.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, csrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"" + url + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return json(result);
    }

    private void setUpdatedAt(String sourceId, String instant) {
        jdbcTemplate.update(
                "UPDATE app.feed_source SET updated_at = ? WHERE id = ?",
                Timestamp.from(Instant.parse(instant)),
                UUID.fromString(sourceId));
    }

    private int sourceCount() {
        Integer count = jdbcTemplate.queryForObject("SELECT count(*) FROM app.feed_source", Integer.class);
        return count == null ? 0 : count;
    }

    private int subscriptionCount() {
        Integer count = jdbcTemplate.queryForObject("SELECT count(*) FROM app.subscription", Integer.class);
        return count == null ? 0 : count;
    }

    private String firstSourceId() {
        return jdbcTemplate.queryForObject("SELECT id::text FROM app.feed_source LIMIT 1", String.class);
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
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private record UserSession(UUID userId, String email, Cookie cookie) {
    }

    /**
     * 测试用抓取器与 DNS 解析器，避免集成测试访问外部网络。
     */
    @TestConfiguration
    static class FakeFeedConfig {

        @Bean
        @Primary
        HostResolver fakeHostResolver() {
            return host -> {
                if (host.endsWith(".example.test")) {
                    return List.of(InetAddress.getByName("93.184.216.34"));
                }
                return List.of(InetAddress.getAllByName(host));
            };
        }

        @Bean
        @Primary
        FeedFetcher fakeFeedFetcher(FeedUrlPolicy urlPolicy) {
            return uri -> {
                URI validated = urlPolicy.validateForFetch(uri);
                String path = validated.getPath();
                if (path == null || path.isEmpty() || "/".equals(path)) {
                    String html = """
                            <html><head>
                              <title>Site</title>
                              <link rel="alternate" type="application/rss+xml" href="/rss">
                            </head><body></body></html>
                            """;
                    return document(validated, "text/html; charset=utf-8", html);
                }
                if (path.startsWith("/rss") || path.startsWith("/feed.xml")) {
                    return document(validated, "application/rss+xml", RSS_BODY);
                }
                if (path.startsWith("/atom")) {
                    return document(validated, "application/atom+xml", ATOM_BODY);
                }
                if (path.startsWith("/third")) {
                    return document(
                            validated,
                            "application/rss+xml",
                            RSS_BODY.replace("Example Feed", "Third Feed"));
                }
                if (path.startsWith("/malformed")) {
                    return document(validated, "application/xml", "<rss><channel>");
                }
                if (path.startsWith("/empty")) {
                    return document(
                            validated,
                            "text/html",
                            "<html><head><title>No feed</title></head></html>");
                }
                throw new ApiException(
                        HttpStatus.BAD_GATEWAY,
                        "FEED_HTTP_ERROR",
                        "Feed server returned HTTP 404.",
                        false);
            };
        }

        private static FetchedDocument document(URI uri, String contentType, String body) {
            return new FetchedDocument(
                    uri, contentType, body.getBytes(StandardCharsets.UTF_8), 200);
        }
    }
}
