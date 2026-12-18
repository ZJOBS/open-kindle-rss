package com.openkindlerss.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.icegreen.greenmail.store.FolderException;
import com.icegreen.greenmail.util.GreenMail;
import com.icegreen.greenmail.util.GreenMailUtil;
import com.icegreen.greenmail.util.ServerSetup;
import com.icegreen.greenmail.util.ServerSetupTest;
import com.openkindlerss.common.web.RequestIdFilter;
import com.openkindlerss.support.PostgresIntegrationTest;
import jakarta.mail.internet.MimeMessage;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class MagicLinkRequestIntegrationTest extends PostgresIntegrationTest {

    private static final String CONFIRMATION =
            "If the address is allowed, a sign-in link has been sent.";
    private static final String ALLOWED_EMAIL = "Alice@example.com";
    private static final String DISABLED_EMAIL = "disabled@example.com";
    private static final ServerSetup SMTP_SETUP = ServerSetupTest.SMTP.dynamicPort();
    private static final GreenMail GREEN_MAIL = new GreenMail(SMTP_SETUP);

    static {
        GREEN_MAIL.start();
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @DynamicPropertySource
    static void registerMailAndAuthProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.mail.host", () -> "127.0.0.1");
        registry.add("spring.mail.port", () -> GREEN_MAIL.getSmtp().getPort());
        registry.add("spring.mail.username", () -> "");
        registry.add("spring.mail.password", () -> "");
        registry.add("spring.mail.properties.mail.smtp.auth", () -> "false");
        registry.add("spring.mail.properties.mail.smtp.starttls.enable", () -> "false");
        registry.add("app.public-base-url", () -> "https://reader.example.test");
        registry.add("app.allowed-login-emails", () -> ALLOWED_EMAIL + "," + DISABLED_EMAIL);
        registry.add("app.login-token-ttl", () -> "15m");
        registry.add("app.mail-from-address", () -> "no-reply@example.invalid");
        // 本测试关注邮件与 token 行为，使用较高限流阈值避免测试间共享计数导致误拒绝。
        registry.add("rate-limit.login.per-ip", () -> "1000");
        registry.add("rate-limit.login.per-email", () -> "1000");
        registry.add("rate-limit.login.global", () -> "10000");
    }

    @AfterAll
    static void stopMailServer() {
        GREEN_MAIL.stop();
    }

    @BeforeEach
    void clearMailbox() throws FolderException {
        GREEN_MAIL.purgeEmailFromAllMailboxes();
    }

    @Test
    void allowedEmailReceivesSingleUseLinkAndDatabaseStoresOnlyHash() throws Exception {
        mockMvc.perform(post("/api/v1/auth/magic-link")
                        .header("Host", "attacker.invalid")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\" Alice@Example.COM \"}"))
                .andExpect(status().isAccepted())
                .andExpect(header().exists(RequestIdFilter.HEADER_NAME))
                .andExpect(jsonPath("$.message").value(CONFIRMATION));

        assertThat(GREEN_MAIL.waitForIncomingEmail(3000, 1)).isTrue();
        MimeMessage[] received = GREEN_MAIL.getReceivedMessages();
        assertThat(received).hasSize(1);
        MimeMessage message = received[0];
        assertThat(message.getSubject()).isEqualTo("Sign in to Open Kindle RSS");
        assertThat(message.getFrom()[0].toString()).isEqualTo("no-reply@example.invalid");
        assertThat(message.getAllRecipients()[0].toString()).isEqualTo(ALLOWED_EMAIL);

        String body = GreenMailUtil.getBody(message);
        assertThat(body).doesNotContain("attacker.invalid");
        Matcher linkMatcher = Pattern.compile(
                        "https://reader\\.example\\.test/auth/verify\\?token=([A-Za-z0-9_-]+)")
                .matcher(body);
        assertThat(linkMatcher.find()).isTrue();
        String rawToken = linkMatcher.group(1);
        assertThat(Base64.getUrlDecoder().decode(rawToken)).hasSize(32);

        Map<String, Object> user = jdbcTemplate.queryForMap(
                "SELECT id, email_normalized, status FROM app.app_user WHERE email_normalized = ?",
                ALLOWED_EMAIL);
        UUID userId = (UUID) user.get("id");
        assertThat(user.get("email_normalized")).isEqualTo(ALLOWED_EMAIL);
        assertThat(user.get("status")).isEqualTo("ACTIVE");

        TokenRow token = jdbcTemplate.queryForObject(
                """
                SELECT token_hash, created_at, expires_at, consumed_at, delivery_status, request_ip_hash
                FROM app.login_token
                WHERE user_id = ?
                """,
                (resultSet, rowNum) -> new TokenRow(
                        resultSet.getBytes("token_hash"),
                        resultSet.getTimestamp("created_at").toInstant(),
                        resultSet.getTimestamp("expires_at").toInstant(),
                        resultSet.getTimestamp("consumed_at") == null
                                ? null
                                : resultSet.getTimestamp("consumed_at").toInstant(),
                        resultSet.getString("delivery_status"),
                        resultSet.getBytes("request_ip_hash")),
                userId);
        assertThat(token).isNotNull();
        assertThat(token.tokenHash()).isEqualTo(sha256(rawToken));
        assertThat(new String(token.tokenHash(), StandardCharsets.UTF_8)).isNotEqualTo(rawToken);
        assertThat(token.consumedAt()).isNull();
        assertThat(token.deliveryStatus()).isEqualTo("ACCEPTED");
        assertThat(token.requestIpHash()).hasSize(32);
        Duration ttl = Duration.between(token.createdAt(), token.expiresAt());
        assertThat(ttl).isBetween(Duration.ofMinutes(15).minusSeconds(1), Duration.ofMinutes(15).plusSeconds(1));
    }

    @Test
    void disallowedAndMalformedEmailsGetSameConfirmationWithoutMailOrRecords() throws Exception {
        for (String email : new String[] {"mallory@example.com", "not-an-email"}) {
            mockMvc.perform(post("/api/v1/auth/magic-link")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"" + email + "\"}"))
                    .andExpect(status().isAccepted())
                    .andExpect(jsonPath("$.message").value(CONFIRMATION));
        }

        assertThat(GREEN_MAIL.waitForIncomingEmail(500, 1)).isFalse();
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM app.app_user WHERE email_normalized IN (?, ?)",
                        Long.class,
                        "mallory@example.com",
                        "not-an-email"))
                .isZero();
    }

    @Test
    void disabledUserGetsNoTokenOrMail() throws Exception {
        UUID userId = UUID.randomUUID();
        jdbcTemplate.update(
                """
                INSERT INTO app.app_user (id, email_normalized, status, created_at, updated_at)
                VALUES (?, ?, 'DISABLED', now(), now())
                """,
                userId,
                DISABLED_EMAIL);

        mockMvc.perform(post("/api/v1/auth/magic-link")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + DISABLED_EMAIL + "\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.message").value(CONFIRMATION));

        assertThat(GREEN_MAIL.waitForIncomingEmail(500, 1)).isFalse();
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM app.login_token WHERE user_id = ?", Long.class, userId))
                .isZero();
    }

    @Test
    void blankEmailIsRejectedWithValidationEnvelope() throws Exception {
        mockMvc.perform(post("/api/v1/auth/magic-link")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }

    private static byte[] sha256(String value) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
    }

    private record TokenRow(
            byte[] tokenHash,
            Instant createdAt,
            Instant expiresAt,
            Instant consumedAt,
            String deliveryStatus,
            byte[] requestIpHash) {
    }
}
