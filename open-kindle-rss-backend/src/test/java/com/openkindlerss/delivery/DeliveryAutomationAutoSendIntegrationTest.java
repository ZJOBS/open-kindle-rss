package com.openkindlerss.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.openkindlerss.delivery.application.DeliveryAutomationRunResult;
import com.openkindlerss.delivery.application.DeliveryAutomationService;
import com.openkindlerss.delivery.application.DeliveryBatchBuildService;
import com.openkindlerss.delivery.application.DeliveryBatchService;
import com.openkindlerss.delivery.application.DeliveryBatchStore;
import com.openkindlerss.delivery.application.DeliveryPlanDraft;
import com.openkindlerss.delivery.application.DeliveryPlanStore;
import com.openkindlerss.delivery.domain.DeliveryBatch;
import com.openkindlerss.delivery.domain.DeliveryBatchStatus;
import com.openkindlerss.delivery.domain.DeliveryPlan;
import com.openkindlerss.delivery.domain.DeliveryWindowPolicy;
import com.openkindlerss.mail.application.MailDeliveryException;
import com.openkindlerss.mail.application.MailMessage;
import com.openkindlerss.mail.application.MailSender;
import com.openkindlerss.support.PostgresIntegrationTest;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * 阶段 7.1 自动发送集成测试（嵌入式 PostgreSQL 17.12.0，mock {@link MailSender}，不访问外网）。
 *
 * <p>验证显式开启 {@code delivery.automation.auto-send-enabled=true} 时仅发送
 * {@code SCHEDULED/READY} 批次、发送数量受 {@code send-batch-size} 限制、暂停计划不自动发送，
 * 且 {@code UNCERTAIN}/{@code FAILED} 终态批次不会在后续轮次被自动重发。
 */
@SpringBootTest
class DeliveryAutomationAutoSendIntegrationTest extends PostgresIntegrationTest {

    private static final LocalTime DELIVERY_TIME = LocalTime.of(8, 0);
    private static final Instant BUILD_TIME = Instant.parse("2026-12-27T12:00:00Z");

    @DynamicPropertySource
    static void registerAutomationProperties(DynamicPropertyRegistry registry) {
        registry.add("delivery.automation.enabled", () -> "true");
        registry.add("delivery.automation.auto-send-enabled", () -> "true");
        registry.add("delivery.automation.send-batch-size", () -> "1");
        registry.add("spring.quartz.auto-startup", () -> "false");
    }

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DeliveryPlanStore plans;

    @Autowired
    private DeliveryBatchStore batches;

    @Autowired
    private DeliveryBatchService batchService;

    @Autowired
    private DeliveryBatchBuildService buildService;

    @Autowired
    private DeliveryAutomationService automationService;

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
        // 阶段 7.2 引入持久安全门控且默认暂停；既有自动调度用例先显式恢复门控以验证调度逻辑。
        jdbcTemplate.update(
            "UPDATE app.delivery_safety_state SET auto_delivery_paused = false, "
                + "pause_reason = NULL, paused_at = NULL, updated_at = now(), "
                + "last_resumed_at = NULL, last_resumed_by_user_id = NULL WHERE id = 1");
    }

    @Test
    void readyScheduledBatchIsAutoSentOnceAndNeverResent() {
        UUID userId = createUser("autosend-once");
        String kindleEmail = "auto-" + userId + "@kindle.example";
        plans.upsert(new DeliveryPlanDraft(
            userId,
            true,
            kindleEmail,
            "UTC",
            DELIVERY_TIME,
            DeliveryWindowPolicy.DAILY_V1,
            Instant.parse("2026-06-13T07:00:00Z")));
        UUID source = insertSource("AutoSend Source");
        subscribe(userId, source);
        UUID entry = insertEntry(source, "AutoSend Entry", Instant.parse("2026-06-13T06:00:00Z"));
        insertContent(entry);

        doAnswer(invocation -> {
            MailMessage message = invocation.getArgument(0);
            message.recordSmtpMessageId("<auto@test>");
            return null;
        }).when(mailSender).send(any(MailMessage.class));

        Instant now = Instant.parse("2026-06-15T10:00:00Z");
        DeliveryAutomationRunResult first = automationService.run(now);
        assertThat(first).isEqualTo(new DeliveryAutomationRunResult(0, 1, 1, 0, 0, 1, 1, 0));

        Map<String, Object> batch = jdbcTemplate.queryForMap(
            "SELECT id, status, sent_at, last_error_code FROM app.delivery_batch");
        assertThat(batch.get("status")).isEqualTo("SENT");
        assertThat(batch.get("sent_at")).isNotNull();
        assertThat(batch.get("last_error_code")).isNull();
        Map<String, Object> attempt = jdbcTemplate.queryForMap(
            "SELECT status, smtp_message_id FROM app.delivery_attempt");
        assertThat(attempt.get("status")).isEqualTo("ACCEPTED");
        assertThat(attempt.get("smtp_message_id")).isEqualTo("<auto@test>");

        ArgumentCaptor<MailMessage> captor = ArgumentCaptor.forClass(MailMessage.class);
        verify(mailSender, times(1)).send(captor.capture());
        MailMessage message = captor.getValue();
        assertThat(message.to()).isEqualTo(kindleEmail);
        assertThat(message.attachment()).isNotNull();
        assertThat(message.attachment().fileName()).endsWith(".epub");
        assertThat(message.toString())
            .doesNotContain(kindleEmail)
            .doesNotContain("AutoSend Entry");

        // 后续调度轮次继续补处理计划窗口，但不会重发已 SENT 的批次。
        DeliveryAutomationRunResult second = automationService.run(now);
        assertThat(second).isEqualTo(new DeliveryAutomationRunResult(0, 1, 0, 0, 1, 0, 0, 0));
        DeliveryAutomationRunResult third = automationService.run(now);
        assertThat(third).isEqualTo(new DeliveryAutomationRunResult(0, 1, 0, 0, 1, 0, 0, 0));
        assertThat(automationService.run(now)).isEqualTo(DeliveryAutomationRunResult.none());
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM app.delivery_batch", String.class)).isEqualTo("SENT");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_attempt", Integer.class)).isEqualTo(1);
        verify(mailSender, times(1)).send(any(MailMessage.class));
    }

    @Test
    void uncertainBatchIsNeverAutomaticallyResent() {
        UUID userId = createUser("autosend-uncertain");
        plans.upsert(new DeliveryPlanDraft(
            userId,
            true,
            "uncertain-" + userId + "@kindle.example",
            "UTC",
            DELIVERY_TIME,
            DeliveryWindowPolicy.DAILY_V1,
            Instant.parse("2026-06-13T07:00:00Z")));
        UUID source = insertSource("Uncertain Source");
        subscribe(userId, source);
        UUID entry = insertEntry(source, "Uncertain Entry", Instant.parse("2026-06-13T06:00:00Z"));
        insertContent(entry);

        doThrow(new MailDeliveryException("MAIL_SEND_UNCERTAIN"))
            .when(mailSender).send(any(MailMessage.class));

        Instant now = Instant.parse("2026-06-15T10:00:00Z");
        DeliveryAutomationRunResult first = automationService.run(now);
        assertThat(first).isEqualTo(new DeliveryAutomationRunResult(0, 1, 1, 0, 0, 1, 1, 0));
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM app.delivery_batch", String.class)).isEqualTo("UNCERTAIN");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT last_error_code FROM app.delivery_batch", String.class))
            .isEqualTo("MAIL_SEND_UNCERTAIN");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM app.delivery_attempt", String.class)).isEqualTo("UNKNOWN");
        assertThat(batches.findReadyScheduledForAutoSend(10)).isEmpty();

        DeliveryAutomationRunResult second = automationService.run(now);
        assertThat(second.autoSendAttempts()).isZero();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM app.delivery_batch", String.class)).isEqualTo("UNCERTAIN");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_attempt", Integer.class)).isEqualTo(1);
        verify(mailSender, times(1)).send(any(MailMessage.class));
    }

    @Test
    void rejectedBatchIsMarkedFailedAndNotAutomaticallyRetried() {
        UUID userId = createUser("autosend-rejected");
        plans.upsert(new DeliveryPlanDraft(
            userId,
            true,
            "rejected-" + userId + "@kindle.example",
            "UTC",
            DELIVERY_TIME,
            DeliveryWindowPolicy.DAILY_V1,
            Instant.parse("2026-06-13T07:00:00Z")));
        UUID source = insertSource("Rejected Source");
        subscribe(userId, source);
        UUID entry = insertEntry(source, "Rejected Entry", Instant.parse("2026-06-13T06:00:00Z"));
        insertContent(entry);

        doThrow(new MailDeliveryException("MAIL_SEND_REJECTED", new RuntimeException("secret-smtp")))
            .when(mailSender).send(any(MailMessage.class));

        Instant now = Instant.parse("2026-06-15T10:00:00Z");
        assertThat(automationService.run(now))
            .isEqualTo(new DeliveryAutomationRunResult(0, 1, 1, 0, 0, 1, 1, 0));
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM app.delivery_batch", String.class)).isEqualTo("FAILED");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM app.delivery_attempt", String.class)).isEqualTo("REJECTED");

        assertThat(automationService.run(now).autoSendAttempts()).isZero();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM app.delivery_batch", String.class)).isEqualTo("FAILED");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_attempt", Integer.class)).isEqualTo(1);
        verify(mailSender, times(1)).send(any(MailMessage.class));
    }

    @Test
    void pausedPlanPreventsAutoSendOfReadyScheduledBatch() {
        UUID userId = createUser("autosend-paused");
        plans.upsert(new DeliveryPlanDraft(
            userId,
            true,
            "paused-" + userId + "@kindle.example",
            "UTC",
            DELIVERY_TIME,
            DeliveryWindowPolicy.DAILY_V1,
            Instant.parse("2026-06-13T07:00:00Z")));
        UUID source = insertSource("Paused AutoSend Source");
        subscribe(userId, source);
        UUID entry = insertEntry(source, "Paused Entry", Instant.parse("2026-06-13T06:00:00Z"));
        insertContent(entry);

        Instant windowStart = Instant.parse("2026-06-12T08:00:00Z");
        Instant windowEnd = Instant.parse("2026-06-13T08:00:00Z");
        UUID batchId = batchService
            .createScheduledForWindow(userId, windowStart, windowEnd)
            .orElseThrow()
            .batch()
            .id();
        DeliveryBatch built = buildService
            .buildOwnedNow(batchId, userId, "autosend-paused-build", BUILD_TIME)
            .orElseThrow();
        assertThat(built.status()).isEqualTo(DeliveryBatchStatus.READY);

        DeliveryPlan disabled = plans.upsert(new DeliveryPlanDraft(
            userId,
            false,
            "paused-" + userId + "@kindle.example",
            "UTC",
            DELIVERY_TIME,
            DeliveryWindowPolicy.DAILY_V1,
            Instant.parse("2026-06-13T07:30:00Z")));
        assertThat(disabled.nextWindowStart()).isNull();
        assertThat(disabled.nextWindowEnd()).isNull();
        assertThat(batches.findReadyScheduledForAutoSend(10)).isEmpty();

        DeliveryAutomationRunResult result = automationService.run(
            Instant.parse("2026-06-15T10:00:00Z"));
        assertThat(result).isEqualTo(DeliveryAutomationRunResult.none());
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM app.delivery_batch WHERE id = ?", String.class, batchId))
            .isEqualTo("READY");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_attempt", Integer.class)).isZero();
        verifyNoInteractions(mailSender);
    }

    @Test
    void autoSendIsBoundedBySendBatchSizeAcrossUsers() {
        UUID alice = createUser("autosend-bound-alice");
        UUID bob = createUser("autosend-bound-bob");
        for (UUID userId : List.of(alice, bob)) {
            plans.upsert(new DeliveryPlanDraft(
                userId,
                true,
                "bound-" + userId + "@kindle.example",
                "UTC",
                DELIVERY_TIME,
                DeliveryWindowPolicy.DAILY_V1,
                Instant.parse("2026-06-13T07:00:00Z")));
            UUID source = insertSource("Bound Source " + userId);
            subscribe(userId, source);
            UUID entry = insertEntry(
                source, "Bound Entry " + userId, Instant.parse("2026-06-13T06:00:00Z"));
            insertContent(entry);
        }

        Instant now = Instant.parse("2026-06-15T10:00:00Z");
        DeliveryAutomationRunResult first = automationService.run(now);
        assertThat(first).isEqualTo(new DeliveryAutomationRunResult(0, 2, 2, 0, 0, 2, 1, 0));
        assertThat(jdbcTemplate.queryForList(
            "SELECT status FROM app.delivery_batch", String.class))
            .containsExactlyInAnyOrder("SENT", "READY");
        verify(mailSender, times(1)).send(any(MailMessage.class));

        DeliveryAutomationRunResult second = automationService.run(now);
        assertThat(second).isEqualTo(new DeliveryAutomationRunResult(0, 2, 0, 0, 2, 0, 1, 0));
        assertThat(jdbcTemplate.queryForList(
            "SELECT status FROM app.delivery_batch", String.class))
            .containsExactly("SENT", "SENT");
        verify(mailSender, times(2)).send(any(MailMessage.class));
    }

    @Test
    void pausedSafetyGateBlocksScheduledWindowsBuildAndAutoSend() {
        UUID userId = createUser("autosend-gate");
        plans.upsert(new DeliveryPlanDraft(
            userId,
            true,
            "gate-" + userId + "@kindle.example",
            "UTC",
            DELIVERY_TIME,
            DeliveryWindowPolicy.DAILY_V1,
            Instant.parse("2026-06-13T07:00:00Z")));
        UUID source = insertSource("Gate Source");
        subscribe(userId, source);
        UUID entry = insertEntry(source, "Gate Entry", Instant.parse("2026-06-13T06:00:00Z"));
        insertContent(entry);

        // 模拟备份恢复后持久门控暂停：即使自动调度与自动发送显式开启，整轮也不产生副作用。
        jdbcTemplate.update(
            "UPDATE app.delivery_safety_state SET auto_delivery_paused = true, "
                + "pause_reason = 'BACKUP_RESTORE_SUSPECTED', paused_at = now(), "
                + "updated_at = now(), last_resumed_at = NULL, "
                + "last_resumed_by_user_id = NULL WHERE id = 1");

        DeliveryAutomationRunResult result = automationService.run(
            Instant.parse("2026-06-15T10:00:00Z"));
        assertThat(result).isEqualTo(DeliveryAutomationRunResult.none());
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_batch", Integer.class)).isZero();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_schedule_run", Integer.class)).isZero();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_attempt", Integer.class)).isZero();
        DeliveryPlan unchanged = plans.findByUserId(userId).orElseThrow();
        assertThat(unchanged.nextWindowEnd()).isEqualTo(Instant.parse("2026-06-13T08:00:00Z"));
        verifyNoInteractions(mailSender);
    }

    private UUID createUser(String prefix) {
        UUID userId = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.app_user (id, email_normalized, status, created_at, updated_at) "
                + "VALUES (?, ?, 'ACTIVE', now(), now())",
            userId,
            prefix + "-" + userId + "@example.com");
        return userId;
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

    private UUID insertEntry(UUID sourceId, String title, Instant publishedAt) {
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
            "https://example.test/" + entryId,
            title,
            "作者",
            "摘要",
            Timestamp.from(publishedAt),
            Timestamp.from(publishedAt),
            Timestamp.from(publishedAt));
        return entryId;
    }

    private void insertContent(UUID entryId) {
        jdbcTemplate.update(
            "INSERT INTO app.article_content ("
                + "feed_entry_id, status, sanitized_html, plain_text, extractor_name, "
                + "processor_version, fetched_at, attempt_count, updated_at"
                + ") VALUES (?, 'READY', '<p>Body</p>', 'Body', 'readability4j+jsoup', 'v1', now(), 0, now())",
            entryId);
    }
}
