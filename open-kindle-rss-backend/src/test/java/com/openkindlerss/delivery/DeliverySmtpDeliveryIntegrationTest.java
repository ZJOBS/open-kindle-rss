package com.openkindlerss.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.icegreen.greenmail.store.FolderException;
import com.icegreen.greenmail.util.GreenMail;
import com.icegreen.greenmail.util.ServerSetup;
import com.icegreen.greenmail.util.ServerSetupTest;
import com.openkindlerss.delivery.adapter.web.DeliveryController;
import com.openkindlerss.delivery.application.DeliveryBatchBuildService;
import com.openkindlerss.delivery.domain.DeliveryBatchStatus;
import com.openkindlerss.identity.adapter.web.AuthController;
import com.openkindlerss.support.PostgresIntegrationTest;
import jakarta.mail.Part;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import jakarta.servlet.http.Cookie;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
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
import org.springframework.test.web.servlet.MvcResult;

/**
 * 阶段 6 真实 SMTP 投递集成测试。
 *
 * <p>使用 GreenMail 动态端口的本机 SMTP 服务（关闭 STARTTLS 与 AUTH，不连接外部邮件服务），
 * 验证 Spring Boot 实际装配的 {@code SmtpMailSender} 将已构建 EPUB 作为 MIME 附件发送，
 * 接收端能读取附件文件名、媒体类型与字节内容，且服务器分配的 Message-ID 写入
 * {@code delivery_attempt.smtp_message_id}。测试不向真实 Kindle 邮箱发送邮件。
 */
@SpringBootTest
@AutoConfigureMockMvc
class DeliverySmtpDeliveryIntegrationTest extends PostgresIntegrationTest {

    private static final String PREVIEW_AT = "2026-06-15T11:00:00Z";
    private static final String KINDLE_EMAIL = "smtp-kindle@kindle.example";
    private static final Instant BUILD_TIME = Instant.parse("2026-12-21T12:00:00Z");
    private static final ServerSetup SMTP_SETUP = ServerSetupTest.SMTP.dynamicPort();
    private static final GreenMail GREEN_MAIL = new GreenMail(SMTP_SETUP);

    static {
        GREEN_MAIL.start();
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private DeliveryBatchBuildService buildService;

    @DynamicPropertySource
    static void registerMailProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.mail.host", () -> "127.0.0.1");
        registry.add("spring.mail.port", () -> GREEN_MAIL.getSmtp().getPort());
        registry.add("spring.mail.username", () -> "");
        registry.add("spring.mail.password", () -> "");
        registry.add("spring.mail.properties.mail.smtp.auth", () -> "false");
        registry.add("spring.mail.properties.mail.smtp.starttls.enable", () -> "false");
        registry.add("app.mail-from-address", () -> "no-reply@example.invalid");
    }

    @AfterAll
    static void stopMailServer() {
        GREEN_MAIL.stop();
    }

    @BeforeEach
    void cleanTablesAndMailbox() throws FolderException {
        GREEN_MAIL.purgeEmailFromAllMailboxes();
        jdbcTemplate.update("UPDATE app.delivery_batch SET resent_from_batch_id = NULL");
        jdbcTemplate.update("DELETE FROM app.delivery_attempt");
        jdbcTemplate.update("DELETE FROM app.delivery_schedule_run");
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
    void readyBatchDeliversEpubAttachmentOverRealSmtpAndRecordsMessageId() throws Exception {
        String email = "smtp-" + UUID.randomUUID() + "@example.com";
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
        Cookie cookie = new Cookie(AuthController.SESSION_COOKIE_NAME, rawToken);
        MvcResult me = mockMvc.perform(get("/api/v1/auth/me").cookie(cookie))
            .andExpect(status().isOk())
            .andReturn();
        String csrf = objectMapper.readTree(me.getResponse().getContentAsString())
            .path("csrfToken").asText();

        mockMvc.perform(put("/api/v1/delivery-plan")
                .cookie(cookie)
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":true,\"kindleEmail\":\"" + KINDLE_EMAIL + "\","
                    + "\"timezone\":\"America/New_York\",\"localTime\":\"08:00\"}"))
            .andExpect(status().isOk());

        UUID sourceId = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.feed_source ("
                + "id, feed_url, site_url, title, description, language, status, poll_status, "
                + "failure_count, created_at, updated_at"
                + ") VALUES (?, ?, ?, ?, ?, 'zh', 'ACTIVE', 'IDLE', 0, now(), now())",
            sourceId,
            "https://feeds.example.test/" + sourceId,
            "https://example.test/",
            "SMTP Source",
            "SMTP Source 描述");
        jdbcTemplate.update(
            "INSERT INTO app.subscription "
                + "(id, user_id, feed_source_id, enabled, created_at, updated_at) "
                + "VALUES (?, ?, ?, true, now(), now())",
            UUID.randomUUID(),
            userId,
            sourceId);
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
            "https://example.test/smtp-entry",
            "SMTP 投递标题",
            "作者",
            "摘要",
            Timestamp.from(Instant.parse("2026-06-15T10:00:00Z")),
            Timestamp.from(Instant.parse("2026-06-15T10:00:00Z")),
            Timestamp.from(Instant.parse("2026-06-15T10:00:00Z")));
        jdbcTemplate.update(
            "INSERT INTO app.article_content ("
                + "feed_entry_id, status, sanitized_html, plain_text, extractor_name, "
                + "processor_version, fetched_at, attempt_count, updated_at"
                + ") VALUES (?, 'READY', ?, ?, 'readability4j+jsoup', 'v1', now(), 0, now())",
            entryId,
            "<p>SMTP 完整正文</p>",
            "SMTP 完整正文");

        MvcResult created = mockMvc.perform(post("/api/v1/delivery/batches")
                .cookie(cookie)
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .header(DeliveryController.IDEMPOTENCY_KEY_HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"at\":\"" + PREVIEW_AT + "\"}"))
            .andExpect(status().isCreated())
            .andReturn();
        UUID batchId = UUID.fromString(
            objectMapper.readTree(created.getResponse().getContentAsString())
                .path("batch").path("id").asText());
        var built = buildService.buildOwnedNow(
                batchId, userId, "smtp-test-build-" + batchId, BUILD_TIME)
            .orElseThrow();
        assertThat(built.status()).isEqualTo(DeliveryBatchStatus.READY);
        String artifactLocation = jdbcTemplate.queryForObject(
            "SELECT artifact_location FROM app.delivery_batch WHERE id = ?",
            String.class,
            batchId);
        byte[] expectedEpub = Files.readAllBytes(artifactDirectory().resolve(artifactLocation));

        MvcResult sent = mockMvc.perform(post("/api/v1/delivery/batches/" + batchId + "/send")
                .cookie(cookie)
                .header(AuthController.CSRF_HEADER_NAME, csrf))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.batch.status").value("SENT"))
            .andExpect(jsonPath("$.attempts[0].status").value("ACCEPTED"))
            .andReturn();
        assertThat(sent.getResponse().getContentAsString())
            .doesNotContain(KINDLE_EMAIL)
            .doesNotContain(artifactLocation);

        assertThat(GREEN_MAIL.waitForIncomingEmail(5000, 1)).isTrue();
        MimeMessage received = GREEN_MAIL.getReceivedMessages()[0];
        assertThat(received.getFrom()[0].toString()).isEqualTo("no-reply@example.invalid");
        assertThat(received.getAllRecipients()[0].toString()).isEqualTo(KINDLE_EMAIL);
        assertThat(received.getSubject()).contains("2026-06-15").contains("1 item");

        String text = collectText(received.getContent());
        assertThat(text)
            .contains("Batch: " + batchId)
            .contains("Items: 1")
            .doesNotContain("SMTP 投递标题")
            .doesNotContain("SMTP 完整正文");

        Part attachment = findAttachment(received.getContent(), ".epub");
        assertThat(attachment).isNotNull();
        assertThat(attachment.getFileName()).endsWith(".epub");
        assertThat(attachment.getContentType()).contains("application/epub+zip");
        byte[] actualEpub;
        try (InputStream stream = attachment.getInputStream()) {
            actualEpub = stream.readAllBytes();
        }
        assertThat(actualEpub).isEqualTo(expectedEpub);
        assertThat(new String(actualEpub, 0, 2, StandardCharsets.US_ASCII)).isEqualTo("PK");

        String recordedMessageId = jdbcTemplate.queryForObject(
            "SELECT smtp_message_id FROM app.delivery_attempt WHERE batch_id = ?",
            String.class,
            batchId);
        assertThat(recordedMessageId).isNotBlank().isEqualTo(received.getMessageID());
        assertThat(jdbcTemplate.queryForObject(
            "SELECT lease_owner FROM app.delivery_batch WHERE id = ?", String.class, batchId))
            .isNull();
    }

    private static String collectText(Object content) throws Exception {
        StringBuilder builder = new StringBuilder();
        collectText(content, builder);
        return builder.toString();
    }

    private static void collectText(Object content, StringBuilder builder) throws Exception {
        if (content instanceof String text) {
            builder.append(text);
            return;
        }
        if (content instanceof MimeMultipart multipart) {
            for (int index = 0; index < multipart.getCount(); index++) {
                Part part = multipart.getBodyPart(index);
                if (part.isMimeType("text/plain") || part.isMimeType("text/html")) {
                    collectText(part.getContent(), builder);
                } else if (part.isMimeType("multipart/*")) {
                    collectText(part.getContent(), builder);
                }
            }
        }
    }

    private static Part findAttachment(Object content, String suffix) throws Exception {
        if (content instanceof MimeMultipart multipart) {
            for (int index = 0; index < multipart.getCount(); index++) {
                Part part = multipart.getBodyPart(index);
                if (part.getFileName() != null && part.getFileName().endsWith(suffix)) {
                    return part;
                }
                if (part.isMimeType("multipart/*")) {
                    Part nested = findAttachment(part.getContent(), suffix);
                    if (nested != null) {
                        return nested;
                    }
                }
            }
        }
        return null;
    }

    private static byte[] sha256(String value) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
    }
}
