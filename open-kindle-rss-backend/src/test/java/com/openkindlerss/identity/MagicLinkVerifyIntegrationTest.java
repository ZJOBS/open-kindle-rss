package com.openkindlerss.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.openkindlerss.common.web.RequestIdFilter;
import com.openkindlerss.identity.adapter.web.AuthController;
import com.openkindlerss.support.PostgresIntegrationTest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
class MagicLinkVerifyIntegrationTest extends PostgresIntegrationTest {

    private static final String INVALID_TOKEN_CODE = "INVALID_OR_EXPIRED_TOKEN";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @DynamicPropertySource
    static void registerAuthProperties(DynamicPropertyRegistry registry) {
        registry.add("app.public-base-url", () -> "https://reader.example.test");
        registry.add("app.allowed-login-emails", () -> "");
        registry.add("app.login-token-ttl", () -> "15m");
        registry.add("app.session-ttl", () -> "30d");
        registry.add("app.mail-from-address", () -> "no-reply@example.invalid");
    }

    @Test
    void validTokenIsConsumedOnceAndSetsSecureHttpOnlySessionCookie() throws Exception {
        UUID userId = insertUser("valid-" + UUID.randomUUID() + "@example.com", "ACTIVE");
        String rawToken = "raw-login-token-" + UUID.randomUUID();
        UUID tokenId = insertToken(userId, rawToken, Instant.now().plus(Duration.ofMinutes(15)));

        MvcResult result = mockMvc.perform(post("/api/v1/auth/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + rawToken + "\"}"))
                .andExpect(status().isOk())
                .andExpect(header().exists(RequestIdFilter.HEADER_NAME))
                .andExpect(jsonPath("$.user.id").value(userId.toString()))
                .andExpect(jsonPath("$.user.email").value(org.hamcrest.Matchers.startsWith("valid-")))
                .andExpect(jsonPath("$.session.expiresAt").isNotEmpty())
                .andExpect(jsonPath("$.csrfToken").isNotEmpty())
                .andReturn();

        String setCookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie)
                .isNotNull()
                .contains(AuthController.SESSION_COOKIE_NAME + "=")
                .contains("HttpOnly")
                .contains("Secure")
                .contains("SameSite=Lax")
                .contains("Path=/")
                .contains("Max-Age=2592000");
        assertThat(result.getResponse().getContentAsString()).doesNotContain(rawToken);

        String rawSessionToken = extractCookieValue(setCookie);
        assertThat(rawSessionToken).isNotBlank();
        assertThat(java.util.Base64.getUrlDecoder().decode(rawSessionToken)).hasSize(32);

        Map<String, Object> tokenRow = jdbcTemplate.queryForMap(
                "SELECT consumed_at FROM app.login_token WHERE id = ?", tokenId);
        assertThat(tokenRow.get("consumed_at")).isNotNull();

        Map<String, Object> sessionRow = jdbcTemplate.queryForMap(
                "SELECT session_hash, created_at, expires_at, last_seen_at, revoked_at "
                        + "FROM app.user_session WHERE user_id = ?",
                userId);
        assertThat((byte[]) sessionRow.get("session_hash")).isEqualTo(sha256(rawSessionToken));
        assertThat(sessionRow.get("revoked_at")).isNull();
        Instant createdAt = ((java.sql.Timestamp) sessionRow.get("created_at")).toInstant();
        Instant expiresAt = ((java.sql.Timestamp) sessionRow.get("expires_at")).toInstant();
        assertThat(Duration.between(createdAt, expiresAt))
                .isBetween(Duration.ofDays(30).minusSeconds(1), Duration.ofDays(30).plusSeconds(1));

        mockMvc.perform(post("/api/v1/auth/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + rawToken + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value(INVALID_TOKEN_CODE))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));

        assertThat(jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM app.user_session WHERE user_id = ?", Long.class, userId))
                .isEqualTo(1);
    }

    @Test
    void expiredUnknownAndBlankTokensAreRejected() throws Exception {
        UUID userId = insertUser("expired-" + UUID.randomUUID() + "@example.com", "ACTIVE");
        String expiredToken = "expired-token-" + UUID.randomUUID();
        insertToken(userId, expiredToken, Instant.now().minusSeconds(60));

        assertRejected(expiredToken);
        assertRejected("unknown-token-" + UUID.randomUUID());

        mockMvc.perform(post("/api/v1/auth/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));

        assertThat(jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM app.user_session WHERE user_id = ?", Long.class, userId))
                .isZero();
    }

    @Test
    void disabledUserGetsNoSessionAndTokenIsNotConsumed() throws Exception {
        UUID userId = insertUser("disabled-" + UUID.randomUUID() + "@example.com", "DISABLED");
        String rawToken = "disabled-token-" + UUID.randomUUID();
        UUID tokenId = insertToken(userId, rawToken, Instant.now().plus(Duration.ofMinutes(15)));

        assertRejected(rawToken);

        assertThat(jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM app.user_session WHERE user_id = ?", Long.class, userId))
                .isZero();
        assertThat(jdbcTemplate.queryForMap(
                        "SELECT consumed_at FROM app.login_token WHERE id = ?", tokenId)
                .get("consumed_at"))
                .isNull();
    }

    private void assertRejected(String rawToken) throws Exception {
        mockMvc.perform(post("/api/v1/auth/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + rawToken + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value(INVALID_TOKEN_CODE))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    private UUID insertUser(String email, String status) {
        UUID userId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO app.app_user (id, email_normalized, status, created_at, updated_at) "
                        + "VALUES (?, ?, ?, now(), now())",
                userId,
                email,
                status);
        return userId;
    }

    private UUID insertToken(UUID userId, String rawToken, Instant expiresAt) throws Exception {
        UUID tokenId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO app.login_token "
                        + "(id, user_id, token_hash, expires_at, created_at, delivery_status) "
                        + "VALUES (?, ?, ?, ?, now(), 'ACCEPTED')",
                tokenId,
                userId,
                sha256(rawToken),
                java.sql.Timestamp.from(expiresAt));
        return tokenId;
    }

    private static String extractCookieValue(String setCookie) {
        Matcher matcher = Pattern.compile(
                        AuthController.SESSION_COOKIE_NAME + "=([A-Za-z0-9_-]+)")
                .matcher(setCookie);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private static byte[] sha256(String value) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
    }
}
