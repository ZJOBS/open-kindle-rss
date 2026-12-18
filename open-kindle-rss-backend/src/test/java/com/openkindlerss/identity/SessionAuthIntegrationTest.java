package com.openkindlerss.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.openkindlerss.common.web.RequestIdFilter;
import com.openkindlerss.identity.adapter.web.AuthController;
import com.openkindlerss.support.PostgresIntegrationTest;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
class SessionAuthIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @DynamicPropertySource
    static void registerAuthProperties(DynamicPropertyRegistry registry) {
        registry.add("app.public-base-url", () -> "https://reader.example.test");
        registry.add("app.allowed-login-emails", () -> "");
        registry.add("app.login-token-ttl", () -> "15m");
        registry.add("app.session-ttl", () -> "30d");
        registry.add("app.mail-from-address", () -> "no-reply@example.invalid");
    }

    @Test
    void meReturnsCurrentUserAndSessionExpiryAndTouchesLastSeen() throws Exception {
        UUID userId = insertUser("me-" + UUID.randomUUID() + "@example.com", "ACTIVE");
        String rawSessionToken = "raw-session-" + UUID.randomUUID();
        Instant expiresAt = Instant.now().plus(Duration.ofDays(30)).truncatedTo(ChronoUnit.SECONDS);
        Instant initialLastSeen = Instant.parse("2026-01-01T00:00:00Z");
        UUID sessionId = insertSession(userId, rawSessionToken, expiresAt, initialLastSeen, null);

        MvcResult result = mockMvc.perform(get("/api/v1/auth/me")
                        .cookie(new Cookie(AuthController.SESSION_COOKIE_NAME, rawSessionToken)))
                .andExpect(status().isOk())
                .andExpect(header().exists(RequestIdFilter.HEADER_NAME))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.user.id").value(userId.toString()))
                .andExpect(jsonPath("$.user.email").value(org.hamcrest.Matchers.startsWith("me-")))
                .andExpect(jsonPath("$.session.expiresAt").value(expiresAt.toString()))
                .andExpect(jsonPath("$.csrfToken").isNotEmpty())
                .andReturn();

        assertThat(result.getResponse().getContentAsString())
                .doesNotContain(rawSessionToken)
                .contains("\"csrfToken\"");

        MvcResult repeated = mockMvc.perform(get("/api/v1/auth/me")
                        .cookie(new Cookie(AuthController.SESSION_COOKIE_NAME, rawSessionToken)))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(csrfToken(repeated)).isEqualTo(csrfToken(result));
        assertThat(lastSeenAt(sessionId)).isAfter(initialLastSeen);
    }

    @Test
    void missingUnknownRevokedExpiredAndDisabledSessionsGetUnauthenticatedEnvelope() throws Exception {
        Instant untouched = Instant.parse("2026-01-01T00:00:00Z");
        UUID activeUserId = insertUser("active-" + UUID.randomUUID() + "@example.com", "ACTIVE");
        String revokedToken = "revoked-" + UUID.randomUUID();
        UUID revokedSessionId = insertSession(
                activeUserId,
                revokedToken,
                Instant.now().plus(Duration.ofDays(1)),
                untouched,
                Instant.now().minusSeconds(60));
        String expiredToken = "expired-" + UUID.randomUUID();
        UUID expiredSessionId = insertSession(
                activeUserId,
                expiredToken,
                Instant.now().minusSeconds(60),
                untouched,
                null);
        UUID disabledUserId = insertUser("disabled-" + UUID.randomUUID() + "@example.com", "DISABLED");
        String disabledToken = "disabled-" + UUID.randomUUID();
        UUID disabledSessionId = insertSession(
                disabledUserId,
                disabledToken,
                Instant.now().plus(Duration.ofDays(1)),
                untouched,
                null);

        MvcResult missing = assertUnauthenticated(null);
        assertUnauthenticated("unknown-" + UUID.randomUUID());
        assertUnauthenticated(revokedToken);
        assertUnauthenticated(expiredToken);
        assertUnauthenticated(disabledToken);

        JsonNode error = objectMapper.readTree(missing.getResponse().getContentAsString()).path("error");
        assertThat(error.path("requestId").asText()).isNotBlank();
        assertThat(error.path("requestId").asText()).isEqualTo(
                missing.getResponse().getHeader(RequestIdFilter.HEADER_NAME));
        assertThat(error.path("retryable").asBoolean()).isFalse();

        assertThat(lastSeenAt(revokedSessionId)).isEqualTo(untouched);
        assertThat(lastSeenAt(expiredSessionId)).isEqualTo(untouched);
        assertThat(lastSeenAt(disabledSessionId)).isEqualTo(untouched);
    }

    @Test
    void logoutRevokesOnlyCurrentSessionAndClearsCookie() throws Exception {
        UUID userId = insertUser("logout-" + UUID.randomUUID() + "@example.com", "ACTIVE");
        String currentToken = "current-" + UUID.randomUUID();
        String otherToken = "other-" + UUID.randomUUID();
        Instant expiresAt = Instant.now().plus(Duration.ofDays(30));
        UUID currentSessionId = insertSession(
                userId, currentToken, expiresAt, Instant.now(), null);
        UUID otherSessionId = insertSession(
                userId, otherToken, expiresAt, Instant.now(), null);

        String csrfToken = csrfTokenFor(currentToken);

        mockMvc.perform(post("/api/v1/auth/logout")
                        .cookie(new Cookie(AuthController.SESSION_COOKIE_NAME, currentToken))
                        .header(AuthController.CSRF_HEADER_NAME, csrfToken))
                .andExpect(status().isNoContent())
                .andExpect(header().string(
                        HttpHeaders.SET_COOKIE,
                        org.hamcrest.Matchers.allOf(
                                org.hamcrest.Matchers.containsString(AuthController.SESSION_COOKIE_NAME + "="),
                                org.hamcrest.Matchers.containsString("Max-Age=0"),
                                org.hamcrest.Matchers.containsString("HttpOnly"),
                                org.hamcrest.Matchers.containsString("Secure"),
                                org.hamcrest.Matchers.containsString("SameSite=Lax"),
                                org.hamcrest.Matchers.containsString("Path=/"))));

        assertThat(revokedAt(currentSessionId)).isNotNull();
        assertThat(revokedAt(otherSessionId)).isNull();

        assertUnauthenticated(currentToken);
        mockMvc.perform(get("/api/v1/auth/me")
                        .cookie(new Cookie(AuthController.SESSION_COOKIE_NAME, otherToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.id").value(userId.toString()));

        // 浏览器在 Max-Age=0 后不再携带 Cookie，此时重复登出保持幂等 204。
        mockMvc.perform(post("/api/v1/auth/logout"))
                .andExpect(status().isNoContent());
    }

    @Test
    void logoutWithSessionCookieRequiresMatchingCsrfToken() throws Exception {
        UUID userId = insertUser("logout-csrf-" + UUID.randomUUID() + "@example.com", "ACTIVE");
        String token = "csrf-logout-" + UUID.randomUUID();
        UUID sessionId = insertSession(
                userId, token, Instant.now().plus(Duration.ofDays(1)), Instant.now(), null);
        String csrfToken = csrfTokenFor(token);

        mockMvc.perform(post("/api/v1/auth/logout")
                        .cookie(new Cookie(AuthController.SESSION_COOKIE_NAME, token)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"))
                .andExpect(jsonPath("$.error.retryable").value(false))
                .andExpect(header().exists(RequestIdFilter.HEADER_NAME));
        assertThat(revokedAt(sessionId)).isNull();

        mockMvc.perform(post("/api/v1/auth/logout")
                        .cookie(new Cookie(AuthController.SESSION_COOKIE_NAME, token))
                        .header(AuthController.CSRF_HEADER_NAME, "wrong-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));
        assertThat(revokedAt(sessionId)).isNull();

        mockMvc.perform(post("/api/v1/auth/logout")
                        .cookie(new Cookie(AuthController.SESSION_COOKIE_NAME, token))
                        .header(AuthController.CSRF_HEADER_NAME, csrfToken))
                .andExpect(status().isNoContent());
        assertThat(revokedAt(sessionId)).isNotNull();
    }

    @Test
    void logoutWithoutCookieIsIdempotentAndClearsCookie() throws Exception {
        mockMvc.perform(post("/api/v1/auth/logout"))
                .andExpect(status().isNoContent())
                .andExpect(header().string(
                        HttpHeaders.SET_COOKIE,
                        org.hamcrest.Matchers.allOf(
                                org.hamcrest.Matchers.containsString(AuthController.SESSION_COOKIE_NAME + "="),
                                org.hamcrest.Matchers.containsString("Max-Age=0"),
                                org.hamcrest.Matchers.containsString("HttpOnly"),
                                org.hamcrest.Matchers.containsString("Secure"))));
    }

    @Test
    void cookieIssuedByVerifyCanAuthenticateMe() throws Exception {
        UUID userId = insertUser("chain-" + UUID.randomUUID() + "@example.com", "ACTIVE");
        String rawLoginToken = "login-" + UUID.randomUUID();
        insertLoginToken(userId, rawLoginToken, Instant.now().plus(Duration.ofMinutes(15)));

        MvcResult verifyResult = mockMvc.perform(post("/api/v1/auth/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + rawLoginToken + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String setCookie = verifyResult.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        String rawSessionToken = extractSessionCookie(setCookie);

        mockMvc.perform(get("/api/v1/auth/me")
                        .cookie(new Cookie(AuthController.SESSION_COOKIE_NAME, rawSessionToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.id").value(userId.toString()))
                .andExpect(jsonPath("$.user.email").value(org.hamcrest.Matchers.startsWith("chain-")));
    }

    private String csrfTokenFor(String rawSessionToken) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/auth/me")
                        .cookie(new Cookie(AuthController.SESSION_COOKIE_NAME, rawSessionToken)))
                .andExpect(status().isOk())
                .andReturn();
        return csrfToken(result);
    }

    private String csrfToken(MvcResult result) throws Exception {
        String token = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("csrfToken")
                .asText();
        assertThat(token).isNotBlank();
        return token;
    }

    private MvcResult assertUnauthenticated(String rawSessionToken) throws Exception {
        var request = get("/api/v1/auth/me");
        if (rawSessionToken != null) {
            request.cookie(new Cookie(AuthController.SESSION_COOKIE_NAME, rawSessionToken));
        }
        return mockMvc.perform(request)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.error.message").value("Authentication is required."))
                .andExpect(jsonPath("$.error.retryable").value(false))
                .andExpect(header().exists(RequestIdFilter.HEADER_NAME))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andReturn();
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

    private UUID insertSession(
            UUID userId,
            String rawSessionToken,
            Instant expiresAt,
            Instant lastSeenAt,
            Instant revokedAt) {
        UUID sessionId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO app.user_session "
                        + "(id, user_id, session_hash, created_at, expires_at, last_seen_at, revoked_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                sessionId,
                userId,
                sha256(rawSessionToken),
                Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")),
                Timestamp.from(expiresAt),
                Timestamp.from(lastSeenAt),
                revokedAt == null ? null : Timestamp.from(revokedAt));
        return sessionId;
    }

    private void insertLoginToken(UUID userId, String rawToken, Instant expiresAt) {
        jdbcTemplate.update(
                "INSERT INTO app.login_token "
                        + "(id, user_id, token_hash, expires_at, created_at, delivery_status) "
                        + "VALUES (?, ?, ?, ?, now(), 'ACCEPTED')",
                UUID.randomUUID(),
                userId,
                sha256(rawToken),
                Timestamp.from(expiresAt));
    }

    private Instant lastSeenAt(UUID sessionId) {
        return jdbcTemplate.queryForObject(
                        "SELECT last_seen_at FROM app.user_session WHERE id = ?", Timestamp.class, sessionId)
                .toInstant();
    }

    private Instant revokedAt(UUID sessionId) {
        Timestamp value = jdbcTemplate.queryForObject(
                "SELECT revoked_at FROM app.user_session WHERE id = ?", Timestamp.class, sessionId);
        return value == null ? null : value.toInstant();
    }

    private static String extractSessionCookie(String setCookie) {
        Matcher matcher = Pattern.compile(
                        AuthController.SESSION_COOKIE_NAME + "=([A-Za-z0-9_-]+)")
                .matcher(setCookie);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
