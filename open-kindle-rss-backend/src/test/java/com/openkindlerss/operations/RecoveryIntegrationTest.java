package com.openkindlerss.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

import com.openkindlerss.mail.application.MailSender;
import com.openkindlerss.operations.application.RecoveryReport;
import com.openkindlerss.operations.application.RecoveryService;
import com.openkindlerss.support.PostgresIntegrationTest;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * 阶段 7.2 恢复作业应用服务集成测试。
 *
 * <p>验证仅过期或缺失租约的 SENDING 批次被保守核对为 UNCERTAIN（尝试记录为 UNKNOWN），
 * 不自动重发；过期 POLLING/FETCHING/BUILDING 租约只统计报告；每轮发送核对受配置批量上限
 * 约束且可跨用户隔离处理。
 */
@SpringBootTest
class RecoveryIntegrationTest extends PostgresIntegrationTest {

    @DynamicPropertySource
    static void registerRecoveryProperties(DynamicPropertyRegistry registry) {
        registry.add("operations.recovery.batch-size", () -> "2");
    }

    @Autowired
    private RecoveryService recoveryService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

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
    void reconcilesStaleSendingAcrossUsersAndReportsOtherStaleLeasesWithoutResending() {
        UUID alice = createUser("recovery-alice");
        UUID bob = createUser("recovery-bob");
        Instant now = Instant.parse("2026-06-15T10:00:00Z");

        UUID aliceStale = insertBatch(alice, "SENDING", "send-worker-a",
            now.minusSeconds(60), null);
        insertAttempt(aliceStale, 1, "SENDING");
        UUID bobStale = insertBatch(bob, "SENDING", null, null, null);
        insertAttempt(bobStale, 1, "SENDING");
        UUID aliceActive = insertBatch(alice, "SENDING", "send-worker-active",
            now.plusSeconds(3600), null);
        insertAttempt(aliceActive, 1, "SENDING");
        UUID staleBuilding = insertBatch(alice, "BUILDING", "build-worker",
            now.minusSeconds(30), null);

        UUID staleSource = insertSource("POLLING", "poll-worker", now.minusSeconds(30));
        UUID activeSource = insertSource("POLLING", "poll-worker-active", now.plusSeconds(300));
        UUID staleEntry = insertEntry(staleSource, "Stale Content");
        insertContent(staleEntry, "FETCHING", "content-worker", now.minusSeconds(10));
        UUID activeEntry = insertEntry(activeSource, "Active Content");
        insertContent(activeEntry, "FETCHING", "content-worker-active", now.plusSeconds(600));

        RecoveryReport first = recoveryService.run(now);
        assertThat(first).isEqualTo(new RecoveryReport(now, 1, 1, 1, 2, 2, 0));

        assertReconciled(aliceStale, alice, now);
        assertReconciled(bobStale, bob, now);
        assertThat(batchStatus(aliceActive)).isEqualTo("SENDING");
        assertThat(batchStatus(staleBuilding)).isEqualTo("BUILDING");
        assertThat(batchLeaseOwner(staleBuilding)).isEqualTo("build-worker");
        assertThat(attemptStatus(aliceActive)).isEqualTo("SENDING");
        assertThat(sourcePollStatus(staleSource)).isEqualTo("POLLING");
        assertThat(sourcePollStatus(activeSource)).isEqualTo("POLLING");
        assertThat(contentStatus(staleEntry)).isEqualTo("FETCHING");
        assertThat(contentStatus(activeEntry)).isEqualTo("FETCHING");
        verifyNoInteractions(mailSender);

        // 再次运行不再重复核对已转 UNCERTAIN 的批次，仍报告其它过期租约。
        RecoveryReport second = recoveryService.run(now);
        assertThat(second).isEqualTo(new RecoveryReport(now, 1, 1, 1, 0, 0, 0));
        assertThat(batchStatus(aliceStale)).isEqualTo("UNCERTAIN");
        assertThat(attemptCount(aliceStale, "UNKNOWN")).isEqualTo(1);
        verifyNoInteractions(mailSender);
    }

    @Test
    void limitsSendingReconciliationPerRunAndContinuesOnNextRun() {
        UUID userId = createUser("recovery-limit");
        Instant now = Instant.parse("2026-06-15T10:00:00Z");
        List<UUID> stale = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            UUID batchId = insertBatch(userId, "SENDING", "worker-" + index,
                now.minusSeconds(120 - index), null);
            insertAttempt(batchId, 1, "SENDING");
            stale.add(batchId);
        }

        RecoveryReport first = recoveryService.run(now);
        assertThat(first).isEqualTo(new RecoveryReport(now, 0, 0, 0, 2, 2, 0));
        assertThat(statuses(stale)).containsExactlyInAnyOrder("UNCERTAIN", "UNCERTAIN", "SENDING");

        RecoveryReport second = recoveryService.run(now);
        assertThat(second).isEqualTo(new RecoveryReport(now, 0, 0, 0, 1, 1, 0));
        assertThat(statuses(stale)).containsExactly("UNCERTAIN", "UNCERTAIN", "UNCERTAIN");
        verifyNoInteractions(mailSender);
    }

    private void assertReconciled(UUID batchId, UUID userId, Instant now) {
        Map<String, Object> batch = jdbcTemplate.queryForMap(
            "SELECT user_id, status, last_error_code, lease_owner, lease_until "
                + "FROM app.delivery_batch WHERE id = ?",
            batchId);
        assertThat(batch.get("user_id")).isEqualTo(userId);
        assertThat(batch.get("status")).isEqualTo("UNCERTAIN");
        assertThat(batch.get("last_error_code")).isEqualTo("SMTP_RESULT_UNKNOWN");
        assertThat(batch.get("lease_owner")).isNull();
        assertThat(batch.get("lease_until")).isNull();

        Map<String, Object> attempt = jdbcTemplate.queryForMap(
            "SELECT status, finished_at, error_code, sanitized_detail "
                + "FROM app.delivery_attempt WHERE batch_id = ?",
            batchId);
        assertThat(attempt.get("status")).isEqualTo("UNKNOWN");
        assertThat(((Timestamp) attempt.get("finished_at")).toInstant()).isEqualTo(now);
        assertThat(attempt.get("error_code")).isEqualTo("SMTP_RESULT_UNKNOWN");
        assertThat((String) attempt.get("sanitized_detail")).contains("lease expired");
    }

    private List<String> statuses(List<UUID> batchIds) {
        return batchIds.stream().map(this::batchStatus).toList();
    }

    private String batchStatus(UUID batchId) {
        return jdbcTemplate.queryForObject(
            "SELECT status FROM app.delivery_batch WHERE id = ?", String.class, batchId);
    }

    private String batchLeaseOwner(UUID batchId) {
        return jdbcTemplate.queryForObject(
            "SELECT lease_owner FROM app.delivery_batch WHERE id = ?", String.class, batchId);
    }

    private String attemptStatus(UUID batchId) {
        return jdbcTemplate.queryForObject(
            "SELECT status FROM app.delivery_attempt WHERE batch_id = ? ORDER BY attempt_no DESC LIMIT 1",
            String.class,
            batchId);
    }

    private int attemptCount(UUID batchId, String status) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_attempt WHERE batch_id = ? AND status = ?",
            Integer.class,
            batchId,
            status);
        return count == null ? 0 : count;
    }

    private String sourcePollStatus(UUID sourceId) {
        return jdbcTemplate.queryForObject(
            "SELECT poll_status FROM app.feed_source WHERE id = ?", String.class, sourceId);
    }

    private String contentStatus(UUID entryId) {
        return jdbcTemplate.queryForObject(
            "SELECT status FROM app.article_content WHERE feed_entry_id = ?",
            String.class,
            entryId);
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

    private UUID insertBatch(
        UUID userId, String status, String leaseOwner, Instant leaseUntil, String errorCode) {
        UUID batchId = UUID.randomUUID();
        Instant now = Instant.parse("2026-06-15T10:00:00Z");
        jdbcTemplate.update(
            "INSERT INTO app.delivery_batch ("
                + "id, user_id, trigger_type, trigger_request_id, window_start, window_end, "
                + "timezone, plan_version, status, created_at, last_error_code, lease_owner, "
                + "lease_until) VALUES (?, ?, 'MANUAL', ?, ?, ?, 'UTC', 1, ?, ?, ?, ?, ?)",
            batchId,
            userId,
            UUID.randomUUID(),
            Timestamp.from(now.minusSeconds(7200)),
            Timestamp.from(now.minusSeconds(3600)),
            status,
            Timestamp.from(now.minusSeconds(600)),
            errorCode,
            leaseOwner,
            leaseUntil == null ? null : Timestamp.from(leaseUntil));
        return batchId;
    }

    private void insertAttempt(UUID batchId, int attemptNo, String status) {
        jdbcTemplate.update(
            "INSERT INTO app.delivery_attempt ("
                + "id, batch_id, attempt_no, status, recipient_hash, started_at) "
                + "VALUES (?, ?, ?, ?, ?, ?)",
            UUID.randomUUID(),
            batchId,
            attemptNo,
            status,
            new byte[32],
            Timestamp.from(Instant.parse("2026-06-15T09:50:00Z")));
    }

    private UUID insertSource(String pollStatus, String leaseOwner, Instant leaseUntil) {
        UUID sourceId = UUID.randomUUID();
        Instant now = Instant.parse("2026-06-15T10:00:00Z");
        jdbcTemplate.update(
            "INSERT INTO app.feed_source ("
                + "id, feed_url, site_url, title, description, language, status, poll_status, "
                + "failure_count, lease_owner, lease_until, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, 'zh', 'ACTIVE', ?, 0, ?, ?, ?, ?)",
            sourceId,
            "https://recovery.example.test/" + sourceId,
            "https://example.test/",
            "Recovery Source",
            "Recovery Source 描述",
            pollStatus,
            leaseOwner,
            Timestamp.from(leaseUntil),
            Timestamp.from(now.minusSeconds(3600)),
            Timestamp.from(now));
        return sourceId;
    }

    private UUID insertEntry(UUID sourceId, String title) {
        UUID entryId = UUID.randomUUID();
        Instant now = Instant.parse("2026-06-15T10:00:00Z");
        jdbcTemplate.update(
            "INSERT INTO app.feed_entry ("
                + "id, feed_source_id, dedupe_key, external_id, canonical_url, title, author, "
                + "summary, published_at, first_seen_at, last_seen_at"
                + ") VALUES (?, ?, ?, ?, ?, ?, '作者', '摘要', ?, ?, ?)",
            entryId,
            sourceId,
            "recovery:" + entryId,
            "ext-" + entryId,
            "https://example.test/" + entryId,
            title,
            Timestamp.from(now.minusSeconds(300)),
            Timestamp.from(now.minusSeconds(300)),
            Timestamp.from(now.minusSeconds(300)));
        return entryId;
    }

    private void insertContent(
        UUID entryId, String status, String leaseOwner, Instant leaseUntil) {
        jdbcTemplate.update(
            "INSERT INTO app.article_content ("
                + "feed_entry_id, status, attempt_count, lease_owner, lease_until, updated_at) "
                + "VALUES (?, ?, 1, ?, ?, ?)",
            entryId,
            status,
            leaseOwner,
            Timestamp.from(leaseUntil),
            Timestamp.from(Instant.parse("2026-06-15T09:55:00Z")));
    }
}
