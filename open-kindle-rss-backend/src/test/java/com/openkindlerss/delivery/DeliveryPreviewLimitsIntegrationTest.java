package com.openkindlerss.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.openkindlerss.identity.adapter.web.AuthController;
import com.openkindlerss.mail.application.MailSender;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 投递预览扫描上限、条目数上限、字节数上限与空窗口行为集成测试
 * （真实嵌入式 PostgreSQL 17.12.0 + MockMvc，不发送真实邮件）。
 */
@SpringBootTest(properties = {
    "delivery.max-items=2",
    "delivery.max-candidates=3",
    "delivery.max-epub-bytes=1024"
})
@AutoConfigureMockMvc
class DeliveryPreviewLimitsIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private MailSender mailSender;

    @BeforeEach
    void cleanTables() {
        jdbcTemplate.update("DELETE FROM app.delivery_attempt");
        jdbcTemplate.update("DELETE FROM app.delivery_schedule_run");
        jdbcTemplate.update("UPDATE app.delivery_batch SET resent_from_batch_id = NULL");
        jdbcTemplate.update("DELETE FROM app.delivery_batch_item_image");
        jdbcTemplate.update("DELETE FROM app.delivery_batch_item");
        jdbcTemplate.update("DELETE FROM app.delivery_batch");
        jdbcTemplate.update("DELETE FROM app.delivery_backlog_release");
        jdbcTemplate.update("DELETE FROM app.delivery_plan");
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
    void previewTruncatesScannedCandidatesAndReportsConfiguredLimits() throws Exception {
        UserSession alice = createUserWithSession("alice-preview-limit");
        String csrf = csrfTokenFor(alice);
        savePlan(alice, csrf);

        UUID source = insertSource("Limit Source");
        subscribe(alice.userId(), source);
        UUID e1 = insertEntry(source, "One", "2026-06-15T07:50:00Z");
        UUID e2 = insertEntry(source, "Two", "2026-06-15T06:00:00Z");
        insertEntry(source, "Three", "2026-06-15T05:00:00Z");
        insertEntry(source, "Four", "2026-06-15T04:00:00Z");
        insertEntry(source, "Five", "2026-06-15T03:00:00Z");
        insertEntry(source, "Outside", "2026-06-14T07:00:00Z");

        MvcResult result = mockMvc.perform(post("/api/v1/delivery/preview")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"at\":\"2026-06-15T07:00:00Z\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.windowStart").value("2026-06-14T08:00:00Z"))
            .andExpect(jsonPath("$.windowEnd").value("2026-06-15T08:00:00Z"))
            .andExpect(jsonPath("$.maxItems").value(2))
            .andExpect(jsonPath("$.maxEpubBytes").value(1024))
            .andExpect(jsonPath("$.enabledRuleCount").value(0))
            .andExpect(jsonPath("$.items", hasSize(2)))
            .andExpect(jsonPath("$.items[0].entry.id").value(e1.toString()))
            .andExpect(jsonPath("$.items[1].entry.id").value(e2.toString()))
            .andExpect(jsonPath("$.summary.windowEntries").value(3))
            .andExpect(jsonPath("$.summary.excludedByRules").value(0))
            .andExpect(jsonPath("$.summary.included").value(2))
            .andExpect(jsonPath("$.summary.truncated").value(true))
            .andExpect(jsonPath("$.summary.scanTruncated").value(true))
            .andExpect(jsonPath("$.summary.exceedsMaxEpubBytes").value(true))
            .andReturn();
        assertThat(json(result).path("summary").path("estimatedEpubBytes").asLong())
            .isGreaterThan(1024L);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_batch", Integer.class)).isZero();
        verifyNoInteractions(mailSender);
    }

    @Test
    void previewReturnsEmptySummaryWithoutCandidates() throws Exception {
        UserSession alice = createUserWithSession("alice-preview-empty");
        String csrf = csrfTokenFor(alice);
        savePlan(alice, csrf);

        mockMvc.perform(post("/api/v1/delivery/preview")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"at\":\"2030-01-01T00:00:00Z\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(0)))
            .andExpect(jsonPath("$.summary.windowEntries").value(0))
            .andExpect(jsonPath("$.summary.excludedByRules").value(0))
            .andExpect(jsonPath("$.summary.included").value(0))
            .andExpect(jsonPath("$.summary.truncated").value(false))
            .andExpect(jsonPath("$.summary.scanTruncated").value(false))
            .andExpect(jsonPath("$.summary.estimatedEpubBytes").value(0))
            .andExpect(jsonPath("$.summary.exceedsMaxEpubBytes").value(false));
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_batch", Integer.class)).isZero();
        verifyNoInteractions(mailSender);
    }

    private void savePlan(UserSession user, String csrf) throws Exception {
        mockMvc.perform(put("/api/v1/delivery-plan")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":true,\"kindleEmail\":\"alice@kindle.example\","
                    + "\"timezone\":\"UTC\",\"localTime\":\"08:00\"}"))
            .andExpect(status().isOk());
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

    private UUID insertEntry(UUID sourceId, String title, String publishedAt) {
        UUID entryId = UUID.randomUUID();
        Timestamp timestamp = Timestamp.from(Instant.parse(publishedAt));
        jdbcTemplate.update(
            "INSERT INTO app.feed_entry ("
                + "id, feed_source_id, dedupe_key, external_id, canonical_url, title, author, "
                + "summary, published_at, first_seen_at, last_seen_at"
                + ") VALUES (?, ?, ?, ?, ?, ?, NULL, ?, ?, ?, ?)",
            entryId,
            sourceId,
            "test:" + entryId,
            "ext-" + entryId,
            "https://example.test/" + entryId,
            title,
            "body",
            timestamp,
            timestamp,
            timestamp);
        return entryId;
    }

    private com.fasterxml.jackson.databind.JsonNode json(MvcResult result) throws Exception {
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
