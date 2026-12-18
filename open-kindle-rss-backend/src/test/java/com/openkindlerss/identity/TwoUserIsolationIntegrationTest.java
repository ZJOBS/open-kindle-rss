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
import com.openkindlerss.identity.application.AuthenticatedSession;
import com.openkindlerss.support.PostgresIntegrationTest;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 验证默认受保护路由、CSRF 令牌与两个用户之间的会话隔离。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TwoUserIsolationIntegrationTest.ProtectedTestController.class)
class TwoUserIsolationIntegrationTest extends PostgresIntegrationTest {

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

    @Test
    void protectedRoutesRequireSessionAndResolveEachUsersOwnIdentity() throws Exception {
        mockMvc.perform(get("/api/v1/test/protected/whoami"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.error.message").value("Authentication is required."))
                .andExpect(header().exists(RequestIdFilter.HEADER_NAME))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));

        UserSession alice = createUserWithSession("alice");
        UserSession bob = createUserWithSession("bob");

        mockMvc.perform(get("/api/v1/test/protected/whoami").cookie(alice.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(alice.userId().toString()))
                .andExpect(jsonPath("$.email").value(alice.email()));

        mockMvc.perform(get("/api/v1/test/protected/whoami").cookie(bob.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(bob.userId().toString()))
                .andExpect(jsonPath("$.email").value(bob.email()));

        MvcResult aliceMe = mockMvc.perform(get("/api/v1/auth/me").cookie(alice.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.id").value(alice.userId().toString()))
                .andExpect(jsonPath("$.user.email").value(alice.email()))
                .andReturn();
        assertThat(aliceMe.getResponse().getContentAsString()).doesNotContain(bob.email());

        mockMvc.perform(get("/api/v1/auth/me").cookie(bob.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.id").value(bob.userId().toString()))
                .andExpect(jsonPath("$.user.email").value(bob.email()));
    }

    @Test
    void writeRequestsRequireSessionBoundCsrfToken() throws Exception {
        UserSession alice = createUserWithSession("alice-csrf");
        UserSession bob = createUserWithSession("bob-csrf");
        String aliceCsrf = csrfTokenFor(alice);
        String bobCsrf = csrfTokenFor(bob);

        mockMvc.perform(post("/api/v1/test/protected/echo")
                        .cookie(alice.cookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":\"hello\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"))
                .andExpect(jsonPath("$.error.retryable").value(false))
                .andExpect(header().exists(RequestIdFilter.HEADER_NAME));

        mockMvc.perform(post("/api/v1/test/protected/echo")
                        .cookie(alice.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, "wrong-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":\"hello\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));

        // 另一用户的 CSRF 令牌不能与当前会话组合使用。
        mockMvc.perform(post("/api/v1/test/protected/echo")
                        .cookie(alice.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, bobCsrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":\"hello\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));

        MvcResult aliceResult = mockMvc.perform(post("/api/v1/test/protected/echo")
                        .cookie(alice.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":\"hello\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(alice.userId().toString()))
                .andExpect(jsonPath("$.value").value("hello"))
                .andReturn();
        assertThat(aliceResult.getResponse().getContentAsString())
                .doesNotContain(alice.rawToken())
                .doesNotContain(aliceCsrf);

        mockMvc.perform(post("/api/v1/test/protected/echo")
                        .cookie(bob.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, bobCsrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":\"world\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(bob.userId().toString()))
                .andExpect(jsonPath("$.value").value("world"));
    }

    @Test
    void logoutRequiresCsrfAndOnlyRevokesCurrentUsersSession() throws Exception {
        UserSession alice = createUserWithSession("alice-logout");
        UserSession bob = createUserWithSession("bob-logout");
        String aliceCsrf = csrfTokenFor(alice);

        mockMvc.perform(post("/api/v1/auth/logout").cookie(alice.cookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));

        mockMvc.perform(get("/api/v1/auth/me").cookie(alice.cookie()))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/logout")
                        .cookie(alice.cookie())
                        .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/auth/me").cookie(alice.cookie()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));

        mockMvc.perform(get("/api/v1/auth/me").cookie(bob.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.id").value(bob.userId().toString()));
    }

    @Test
    void publicMagicLinkEndpointDoesNotRequireCsrfOrSession() throws Exception {
        mockMvc.perform(post("/api/v1/auth/magic-link")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"unlisted@example.com\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.message")
                        .value("If the address is allowed, a sign-in link has been sent."));
    }

    private String csrfTokenFor(UserSession user) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/auth/me").cookie(user.cookie()))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        String token = body.path("csrfToken").asText();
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
        return new UserSession(userId, email, new Cookie(AuthController.SESSION_COOKIE_NAME, rawToken), rawToken);
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private record UserSession(UUID userId, String email, Cookie cookie, String rawToken) {
    }

    /**
     * 仅用于集成测试的受保护端点，验证默认保护与当前会话参数解析。
     */
    @RestController
    @RequestMapping("/api/v1/test/protected")
    static class ProtectedTestController {

        @GetMapping("/whoami")
        Map<String, Object> whoami(AuthenticatedSession session) {
            return Map.of(
                    "userId", session.user().id().toString(),
                    "email", session.user().emailNormalized());
        }

        @PostMapping("/echo")
        Map<String, Object> echo(
                @RequestBody Map<String, String> body, AuthenticatedSession session) {
            return Map.of(
                    "userId", session.user().id().toString(),
                    "value", body.getOrDefault("value", ""));
        }
    }
}
