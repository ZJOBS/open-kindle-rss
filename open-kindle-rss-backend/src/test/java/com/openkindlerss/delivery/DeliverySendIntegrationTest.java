package com.openkindlerss.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.openkindlerss.delivery.adapter.web.DeliveryController;
import com.openkindlerss.delivery.application.DeliveryBatchBuildService;
import com.openkindlerss.delivery.domain.DeliveryBatch;
import com.openkindlerss.delivery.domain.DeliveryBatchStatus;
import com.openkindlerss.identity.adapter.web.AuthController;
import com.openkindlerss.mail.application.MailDeliveryException;
import com.openkindlerss.mail.application.MailMessage;
import com.openkindlerss.mail.application.MailSender;
import com.openkindlerss.support.PostgresIntegrationTest;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 阶段 6 发送端点与投递状态机集成测试（嵌入式 PostgreSQL 17 + MockMvc，邮件发送器使用 mock，
 * 不访问外部 SMTP、不发送真实 Kindle 邮件）。
 */
@SpringBootTest
@AutoConfigureMockMvc
class DeliverySendIntegrationTest extends PostgresIntegrationTest {

    private static final String PREVIEW_AT = "2026-06-15T11:00:00Z";
    private static final Instant BUILD_TIME = Instant.parse("2026-12-21T12:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private DeliveryBatchBuildService buildService;

    @MockitoBean
    private MailSender mailSender;

    @BeforeEach
    void cleanTables() {
        jdbcTemplate.update(
            "UPDATE app.delivery_batch SET resent_from_batch_id = NULL");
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
    void readyBatchSendsOnceWithAttemptAuditOwnershipAndNoSensitiveEcho() throws Exception {
        UserSession alice = createUserWithSession("send-alice");
        UserSession bob = createUserWithSession("send-bob");
        String csrf = csrfTokenFor(alice);
        String bobCsrf = csrfTokenFor(bob);
        String aliceKindle = alice.email().replace("@example.com", "@kindle.example");
        putPlan(alice, csrf, aliceKindle)
            .andExpect(status().isOk());
        putPlan(bob, bobCsrf, "bob@kindle.example")
            .andExpect(status().isOk());
        UUID source = insertSource("Send Source");
        subscribe(alice.userId(), source, true);
        UUID entry = insertEntry(
            source,
            "不应出现在邮件正文的标题",
            "作者",
            "摘要",
            "https://example.test/article?secret=should-not-leak",
            "2026-06-15T10:00:00Z");
        insertContent(entry, "READY", "<p>完整正文不应出现在邮件正文</p>", "完整正文不应出现在邮件正文");
        UUID batchId = createManualBatch(alice, csrf, UUID.randomUUID().toString());
        buildReady(alice, batchId);

        doAnswer(invocation -> {
            MailMessage message = invocation.getArgument(0);
            message.recordSmtpMessageId("<accepted@test>");
            return null;
        }).when(mailSender).send(any(MailMessage.class));

        // 未登录 401，缺少 CSRF 403，跨用户 404。
        mockMvc.perform(post("/api/v1/delivery/batches/" + batchId + "/send"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));
        mockMvc.perform(post("/api/v1/delivery/batches/" + batchId + "/send")
                .cookie(alice.cookie()))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));
        mockMvc.perform(post("/api/v1/delivery/batches/" + batchId + "/send")
                .cookie(bob.cookie())
                .header(AuthController.CSRF_HEADER_NAME, bobCsrf))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_BATCH_NOT_FOUND"));
        verifyNoInteractions(mailSender);

        MvcResult sent = mockMvc.perform(post("/api/v1/delivery/batches/" + batchId + "/send")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.batch.status").value("SENT"))
            .andExpect(jsonPath("$.batch.sentAt").isNotEmpty())
            .andExpect(jsonPath("$.batch.lastErrorCode").value(nullValue()))
            .andExpect(jsonPath("$.attempts.length()").value(1))
            .andExpect(jsonPath("$.attempts[0].attemptNo").value(1))
            .andExpect(jsonPath("$.attempts[0].status").value("ACCEPTED"))
            .andExpect(jsonPath("$.attempts[0].smtpMessageId").value("<accepted@test>"))
            .andExpect(jsonPath("$.attempts[0].errorCode").value(nullValue()))
            .andReturn();
        String body = sent.getResponse().getContentAsString();
        assertThat(body)
            .doesNotContain(aliceKindle)
            .doesNotContain("artifactLocation")
            .doesNotContain("recipient_hash")
            .doesNotContain("完整正文不应出现在邮件正文");

        ArgumentCaptor<MailMessage> captor = ArgumentCaptor.forClass(MailMessage.class);
        verify(mailSender, times(1)).send(captor.capture());
        MailMessage delivered = captor.getValue();
        assertThat(delivered.to()).isEqualTo(aliceKindle);
        assertThat(delivered.from()).isEqualTo("no-reply@example.invalid");
        assertThat(delivered.subject()).contains("2026-06-15").contains("1 item");
        assertThat(delivered.text())
            .contains("Batch:")
            .contains("Items: 1")
            .doesNotContain("不应出现在邮件正文的标题")
            .doesNotContain("完整正文不应出现在邮件正文");
        assertThat(delivered.attachment()).isNotNull();
        assertThat(delivered.attachment().fileName()).endsWith(".epub");
        assertThat(delivered.attachment().contentType()).isEqualTo("application/epub+zip");
        assertThat(delivered.attachment().bytes()).startsWith("PK".getBytes(StandardCharsets.US_ASCII));

        byte[] recipientHash = jdbcTemplate.queryForObject(
            "SELECT recipient_hash FROM app.delivery_attempt WHERE batch_id = ?",
            byte[].class,
            batchId);
        assertThat(recipientHash).hasSize(32);
        assertThat(recipientHash).isNotEqualTo(aliceKindle.getBytes(StandardCharsets.UTF_8));
        assertThat(jdbcTemplate.queryForObject(
            "SELECT lease_owner FROM app.delivery_batch WHERE id = ?", String.class, batchId))
            .isNull();

        // 已 SENT 的批次不隐式重发，必须显式确认。
        mockMvc.perform(post("/api/v1/delivery/batches/" + batchId + "/send")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_BATCH_RESEND_CONFIRMATION_REQUIRED"));
        verify(mailSender, times(1)).send(any(MailMessage.class));
    }

    @Test
    void smtpRejectionUnconfiguredAndUncertainResultsMapToStableStates() throws Exception {
        UserSession user = createUserWithSession("send-outcomes");
        String csrf = csrfTokenFor(user);
        putPlan(user, csrf, "outcome@kindle.example").andExpect(status().isOk());
        UUID source = insertSource("Outcome Source");
        subscribe(user.userId(), source, true);
        UUID entry = insertEntry(
            source, "Entry", null, "Summary", "https://example.test/outcome",
            "2026-06-15T10:00:00Z");
        insertContent(entry, "READY", "<p>Body</p>", "Body");

        UUID rejectedBatch = createReadyBatch(user, csrf);
        doThrow(new MailDeliveryException("MAIL_SEND_REJECTED", new RuntimeException("secret-smtp-detail")))
            .when(mailSender).send(any(MailMessage.class));
        MvcResult rejected = mockMvc.perform(post("/api/v1/delivery/batches/" + rejectedBatch + "/send")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.batch.status").value("FAILED"))
            .andExpect(jsonPath("$.batch.lastErrorCode").value("MAIL_SEND_REJECTED"))
            .andExpect(jsonPath("$.attempts[0].status").value("REJECTED"))
            .andExpect(jsonPath("$.attempts[0].errorCode").value("MAIL_SEND_REJECTED"))
            .andReturn();
        assertThat(rejected.getResponse().getContentAsString())
            .doesNotContain("secret-smtp-detail")
            .doesNotContain("outcome@kindle.example");

        UUID uncertainBatch = createReadyBatch(user, csrf);
        doThrow(new MailDeliveryException("MAIL_SEND_UNCERTAIN"))
            .when(mailSender).send(any(MailMessage.class));
        mockMvc.perform(post("/api/v1/delivery/batches/" + uncertainBatch + "/send")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.batch.status").value("UNCERTAIN"))
            .andExpect(jsonPath("$.batch.lastErrorCode").value("MAIL_SEND_UNCERTAIN"))
            .andExpect(jsonPath("$.attempts[0].status").value("UNKNOWN"))
            .andExpect(jsonPath("$.attempts[0].errorCode").value("MAIL_SEND_UNCERTAIN"));

        UUID notConfiguredBatch = createReadyBatch(user, csrf);
        doThrow(new MailDeliveryException("MAIL_NOT_CONFIGURED"))
            .when(mailSender).send(any(MailMessage.class));
        mockMvc.perform(post("/api/v1/delivery/batches/" + notConfiguredBatch + "/send")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.batch.status").value("FAILED"))
            .andExpect(jsonPath("$.batch.lastErrorCode").value("MAIL_NOT_CONFIGURED"))
            .andExpect(jsonPath("$.attempts[0].status").value("REJECTED"))
            .andExpect(jsonPath("$.attempts[0].errorCode").value("MAIL_NOT_CONFIGURED"));
    }

    @Test
    void staleSendingLeaseBecomesUncertainWithoutBlindResendAndExplicitResendAudited()
        throws Exception {
        UserSession user = createUserWithSession("send-stale");
        String csrf = csrfTokenFor(user);
        putPlan(user, csrf, "stale@kindle.example").andExpect(status().isOk());
        UUID source = insertSource("Stale Source");
        subscribe(user.userId(), source, true);
        UUID entry = insertEntry(
            source, "Stale Entry", null, "Summary", "https://example.test/stale",
            "2026-06-15T10:00:00Z");
        insertContent(entry, "READY", "<p>Body</p>", "Body");
        UUID batchId = createManualBatch(user, csrf, UUID.randomUUID().toString());
        // 模拟发送进程在 SMTP 前后崩溃：批次停在 SENDING 且租约已过期。
        jdbcTemplate.update(
            "UPDATE app.delivery_batch SET status = 'SENDING', lease_owner = 'dead-sender', "
                + "lease_until = ? WHERE id = ?",
            Timestamp.from(Instant.now().minusSeconds(30)),
            batchId);
        jdbcTemplate.update(
            "INSERT INTO app.delivery_attempt "
                + "(id, batch_id, attempt_no, status, started_at, recipient_hash) "
                + "VALUES (?, ?, 1, 'SENDING', ?, ?)",
            UUID.randomUUID(),
            batchId,
            Timestamp.from(Instant.now().minusSeconds(60)),
            new byte[32]);

        mockMvc.perform(post("/api/v1/delivery/batches/" + batchId + "/send")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_BATCH_SEND_UNCERTAIN"));
        verifyNoInteractions(mailSender);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM app.delivery_batch WHERE id = ?", String.class, batchId))
            .isEqualTo("UNCERTAIN");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM app.delivery_attempt WHERE batch_id = ?", String.class, batchId))
            .isEqualTo("UNKNOWN");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT error_code FROM app.delivery_attempt WHERE batch_id = ?", String.class, batchId))
            .isEqualTo("SMTP_RESULT_UNKNOWN");

        // 仍不隐式重发；显式 confirmResend 才创建带来源的新批次。
        mockMvc.perform(post("/api/v1/delivery/batches/" + batchId + "/send")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_BATCH_RESEND_CONFIRMATION_REQUIRED"));
        verifyNoInteractions(mailSender);

        MvcResult resent = mockMvc.perform(
                post("/api/v1/delivery/batches/" + batchId + "/send")
                    .cookie(user.cookie())
                    .header(AuthController.CSRF_HEADER_NAME, csrf)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"confirmResend\":true}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.batch.status").value("SENT"))
            .andExpect(jsonPath("$.batch.resentFromBatchId").value(batchId.toString()))
            .andExpect(jsonPath("$.attempts[0].status").value("ACCEPTED"))
            .andReturn();
        UUID newBatchId = UUID.fromString(
            json(resent).path("batch").path("id").asText());
        assertThat(newBatchId).isNotEqualTo(batchId);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM app.delivery_batch WHERE id = ?", String.class, batchId))
            .isEqualTo("UNCERTAIN");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_batch", Long.class))
            .isEqualTo(2L);
        verify(mailSender, times(1)).send(any(MailMessage.class));
    }

    @Test
    void activeSendingLeaseReturnsInProgressAndResendClonesImmutableSnapshot() throws Exception {
        UserSession user = createUserWithSession("send-resend");
        String csrf = csrfTokenFor(user);
        putPlan(user, csrf, "resend@kindle.example").andExpect(status().isOk());
        UUID source = insertSource("Resend Source");
        subscribe(user.userId(), source, true);
        UUID entry = insertEntry(
            source, "Resend Entry", "Author", "Summary", "https://example.test/resend",
            "2026-06-15T10:00:00Z");
        insertContent(
            entry, "READY",
            "<p>Body</p><img src=\"https://images.example.test/resend.png\" alt=\"图\"/>",
            "Body");
        byte[] payload = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        String hash = java.util.HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(payload));
        jdbcTemplate.update(
            "INSERT INTO app.article_image ("
                + "feed_entry_id, image_ordinal, source_url, content_hash, media_type, "
                + "width, height, size_bytes, payload, created_at) "
                + "VALUES (?, 0, 'https://images.example.test/resend.png', ?, 'image/png', "
                + "1, 1, ?, ?, now())",
            entry,
            hash,
            payload.length,
            payload);
        UUID batchId = createReadyBatch(user, csrf);

        // 活跃的 SENDING 租约不允许并发发送，也不改变状态。
        jdbcTemplate.update(
            "UPDATE app.delivery_batch SET status = 'SENDING', lease_owner = 'active-sender', "
                + "lease_until = ? WHERE id = ?",
            Timestamp.from(Instant.now().plusSeconds(60)),
            batchId);
        mockMvc.perform(post("/api/v1/delivery/batches/" + batchId + "/send")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_BATCH_SEND_IN_PROGRESS"));
        verifyNoInteractions(mailSender);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM app.delivery_batch WHERE id = ?", String.class, batchId))
            .isEqualTo("SENDING");

        // 恢复到 READY 后正常发送一次。
        jdbcTemplate.update(
            "UPDATE app.delivery_batch SET status = 'READY', lease_owner = NULL, lease_until = NULL "
                + "WHERE id = ?",
            batchId);
        mockMvc.perform(post("/api/v1/delivery/batches/" + batchId + "/send")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.batch.status").value("SENT"));

        // 显式重发克隆原快照并创建新批次；原批次保持已发送。
        MvcResult resent = mockMvc.perform(
                post("/api/v1/delivery/batches/" + batchId + "/send")
                    .cookie(user.cookie())
                    .header(AuthController.CSRF_HEADER_NAME, csrf)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"confirmResend\":true}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.batch.status").value("SENT"))
            .andExpect(jsonPath("$.batch.resentFromBatchId").value(batchId.toString()))
            .andExpect(jsonPath("$.items[0].title").value("Resend Entry"))
            .andExpect(jsonPath("$.items[0].contentSource").value("FULL_TEXT"))
            .andReturn();
        UUID newBatchId = UUID.fromString(json(resent).path("batch").path("id").asText());
        assertThat(newBatchId).isNotEqualTo(batchId);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM app.delivery_batch WHERE id = ?", String.class, batchId))
            .isEqualTo("SENT");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_batch_item WHERE batch_id = ?", Long.class, newBatchId))
            .isEqualTo(1L);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_batch_item_image WHERE batch_id = ?",
            Long.class,
            newBatchId)).isEqualTo(1L);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT content_hash FROM app.delivery_batch_item_image WHERE batch_id = ?",
            String.class,
            newBatchId)).isEqualTo(hash);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM app.delivery_batch WHERE id = ?", String.class, newBatchId))
            .isEqualTo("SENT");
        verify(mailSender, times(2)).send(any(MailMessage.class));
    }

    @Test
    void missingOrTamperedArtifactFailsWithoutSmtpAndNotReadyIsRejected() throws Exception {
        UserSession user = createUserWithSession("send-artifact");
        String csrf = csrfTokenFor(user);
        putPlan(user, csrf, "artifact@kindle.example").andExpect(status().isOk());
        UUID source = insertSource("Artifact Send Source");
        subscribe(user.userId(), source, true);
        UUID entry = insertEntry(
            source, "Artifact Send Entry", null, "Summary", "https://example.test/artifact",
            "2026-06-15T10:00:00Z");
        insertContent(entry, "READY", "<p>Body</p>", "Body");

        UUID planned = createManualBatch(user, csrf, UUID.randomUUID().toString());
        mockMvc.perform(post("/api/v1/delivery/batches/" + planned + "/send")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_BATCH_NOT_SENDABLE"));

        UUID batchId = createReadyBatch(user, csrf);
        String artifactLocation = jdbcTemplate.queryForObject(
            "SELECT artifact_location FROM app.delivery_batch WHERE id = ?",
            String.class,
            batchId);
        Path artifact = artifactDirectory().resolve(artifactLocation);
        Files.write(artifact, "tampered".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(post("/api/v1/delivery/batches/" + batchId + "/send")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.batch.status").value("FAILED"))
            .andExpect(jsonPath("$.batch.lastErrorCode").value("DELIVERY_EPUB_UNAVAILABLE"))
            .andExpect(jsonPath("$.attempts[0].status").value("REJECTED"))
            .andExpect(jsonPath("$.attempts[0].errorCode").value("DELIVERY_EPUB_UNAVAILABLE"));
        verify(mailSender, never()).send(any(MailMessage.class));
    }

    private UUID createReadyBatch(UserSession user, String csrf) throws Exception {
        UUID batchId = createManualBatch(user, csrf, UUID.randomUUID().toString());
        buildReady(user, batchId);
        return batchId;
    }

    private void buildReady(UserSession user, UUID batchId) {
        DeliveryBatch built = buildService.buildOwnedNow(
                batchId, user.userId(), "send-test-build-" + batchId, BUILD_TIME)
            .orElseThrow();
        assertThat(built.id()).isEqualTo(batchId);
        assertThat(built.status()).isEqualTo(DeliveryBatchStatus.READY);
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

    private org.springframework.test.web.servlet.ResultActions putPlan(
        UserSession user, String csrf, String kindleEmail) throws Exception {
        return mockMvc.perform(put("/api/v1/delivery-plan")
            .cookie(user.cookie())
            .header(AuthController.CSRF_HEADER_NAME, csrf)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"enabled\":true,\"kindleEmail\":\"" + kindleEmail + "\","
                + "\"timezone\":\"America/New_York\",\"localTime\":\"08:00\"}"));
    }

    private UUID createManualBatch(UserSession user, String csrf, String idempotencyKey)
        throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/delivery/batches")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .header(DeliveryController.IDEMPOTENCY_KEY_HEADER, idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"at\":\"" + PREVIEW_AT + "\"}"))
            .andExpect(status().isCreated())
            .andReturn();
        return UUID.fromString(json(result).path("batch").path("id").asText());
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

    private void subscribe(UUID userId, UUID sourceId, boolean enabled) {
        jdbcTemplate.update(
            "INSERT INTO app.subscription "
                + "(id, user_id, feed_source_id, enabled, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, now(), now())",
            UUID.randomUUID(),
            userId,
            sourceId,
            enabled);
    }

    private UUID insertEntry(
        UUID sourceId,
        String title,
        String author,
        String summary,
        String canonicalUrl,
        String publishedAt) {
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
            Timestamp.from(Instant.parse(publishedAt)),
            Timestamp.from(Instant.parse(publishedAt)),
            Timestamp.from(Instant.parse(publishedAt)));
        return entryId;
    }

    private void insertContent(
        UUID entryId, String status, String sanitizedHtml, String plainText) {
        jdbcTemplate.update(
            "INSERT INTO app.article_content ("
                + "feed_entry_id, status, sanitized_html, plain_text, extractor_name, "
                + "processor_version, fetched_at, attempt_count, updated_at"
                + ") VALUES (?, ?, ?, ?, 'readability4j+jsoup', 'v1', now(), 0, now())",
            entryId,
            status,
            sanitizedHtml,
            plainText);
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

    private static byte[] sha256(String value) {
        try {
            return java.security.MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private record UserSession(UUID userId, String email, Cookie cookie) {
    }
}
