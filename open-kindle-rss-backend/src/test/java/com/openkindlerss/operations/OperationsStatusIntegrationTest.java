package com.openkindlerss.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.openkindlerss.identity.adapter.web.AuthController;
import com.openkindlerss.operations.application.CleanupRunReport;
import com.openkindlerss.operations.application.OperationsCleanupService;
import com.openkindlerss.support.PostgresIntegrationTest;
import jakarta.servlet.http.Cookie;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 阶段 7.4 运维状态与指标摘要 API 集成测试。
 *
 * <p>验证只读状态端点要求有效会话、聚合调度器/配置/Feed/正文/投递/邮件/存储/清理摘要、
 * 按当前用户隔离批次计数，且响应不包含邮箱、正文、令牌、SMTP 配置值或存储路径。
 */
@SpringBootTest
@AutoConfigureMockMvc
class OperationsStatusIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OperationsCleanupService cleanupService;

    @BeforeEach
    void resetOperationalData() throws Exception {
        Files.deleteIfExists(backupStatusPath());
        jdbcTemplate.update("DELETE FROM app.cleanup_run");
        jdbcTemplate.update("DELETE FROM app.delivery_attempt");
        jdbcTemplate.update("DELETE FROM app.delivery_schedule_run");
        jdbcTemplate.update("UPDATE app.delivery_batch SET resent_from_batch_id = NULL");
        jdbcTemplate.update("DELETE FROM app.delivery_batch_item_image");
        jdbcTemplate.update("DELETE FROM app.delivery_batch_item");
        jdbcTemplate.update("DELETE FROM app.delivery_batch");
        jdbcTemplate.update("DELETE FROM app.delivery_backlog_release");
        jdbcTemplate.update("DELETE FROM app.delivery_plan");
        jdbcTemplate.update("DELETE FROM app.favorite");
        jdbcTemplate.update("DELETE FROM app.article_image");
        jdbcTemplate.update("DELETE FROM app.article_content");
        jdbcTemplate.update("DELETE FROM app.filter_rule");
        jdbcTemplate.update("DELETE FROM app.subscription");
        jdbcTemplate.update("DELETE FROM app.poll_run");
        jdbcTemplate.update("DELETE FROM app.article_image");
        jdbcTemplate.update("DELETE FROM app.feed_entry");
        jdbcTemplate.update("DELETE FROM app.feed_source");
        jdbcTemplate.update(
            "UPDATE app.delivery_safety_state SET auto_delivery_paused = true, "
                + "pause_reason = 'MANUAL_PAUSE', paused_at = now(), updated_at = now(), "
                + "last_resumed_at = NULL, last_resumed_by_user_id = NULL WHERE id = 1");
    }

    @Test
    void statusRequiresSessionAndSummarizesOperationalStateWithoutSensitiveData()
        throws Exception {
        mockMvc.perform(get("/api/v1/operations/status"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));

        UserSession alice = createUserWithSession("status-alice");
        UserSession bob = createUserWithSession("status-bob");
        Instant now = Instant.now();

        UUID activeIdle = insertSource("https://status.example/active.xml", "ACTIVE", "IDLE", 0,
            null, null);
        UUID activeRetry = insertSource("https://status.example/retry.xml", "ACTIVE", "RETRY_WAIT", 2,
            null, null);
        insertSource("https://status.example/polling.xml", "ACTIVE", "POLLING", 0,
            "poll-worker", now.minusSeconds(60));
        insertSource("https://status.example/invalid.xml", "INVALID", "IDLE", 3, null, null);

        insertContentRow(insertEntry(activeIdle, "pending-a", now), "PENDING", now, null, null);
        insertContentRow(insertEntry(activeIdle, "pending-b", now), "PENDING", now, null, null);
        insertContentRow(insertEntry(activeRetry, "fetching", now), "FETCHING", now,
            "fetch-worker", now.minusSeconds(30));
        insertContentRow(insertEntry(activeIdle, "ready", now), "READY", now, null, null);
        insertContentRow(insertEntry(activeIdle, "unavailable", now), "UNAVAILABLE", now, null, null);
        insertContentRow(insertEntry(activeRetry, "retry", now), "RETRY_WAIT", now, null, null);

        insertBatch(alice.userId(), "READY");
        insertBatch(alice.userId(), "UNCERTAIN");
        insertBatch(alice.userId(), "SENDING");
        // 其他用户的批次不得计入当前会话用户的 batchCounts。
        insertBatch(bob.userId(), "UNCERTAIN");
        insertBatch(bob.userId(), "READY");
        insertBatch(bob.userId(), "READY");

        CleanupRunReport cleanupReport = cleanupService.dryRunManual(alice.userId());

        MvcResult result = mockMvc.perform(get("/api/v1/operations/status")
                .cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.observedAt").isNotEmpty())
            .andExpect(jsonPath("$.scheduler.running").value(true))
            .andExpect(jsonPath("$.scheduler.registeredJobCount").isNumber())
            .andExpect(jsonPath("$.scheduler.registeredTriggerCount").isNumber())
            .andExpect(jsonPath("$.automation.pollingEnabled").value(false))
            .andExpect(jsonPath("$.automation.contentFetchEnabled").value(false))
            .andExpect(jsonPath("$.automation.deliveryAutomationEnabled").value(false))
            .andExpect(jsonPath("$.automation.deliveryAutoSendEnabled").value(false))
            .andExpect(jsonPath("$.automation.recoveryEnabled").value(false))
            .andExpect(jsonPath("$.automation.cleanupEnabled").value(false))
            .andExpect(jsonPath("$.feeds.totalSources").value(4))
            .andExpect(jsonPath("$.feeds.activeSources").value(3))
            .andExpect(jsonPath("$.feeds.disabledSources").value(0))
            .andExpect(jsonPath("$.feeds.invalidSources").value(1))
            .andExpect(jsonPath("$.feeds.idleSources").value(2))
            .andExpect(jsonPath("$.feeds.pollingSources").value(1))
            .andExpect(jsonPath("$.feeds.retryWaitSources").value(1))
            .andExpect(jsonPath("$.feeds.sourcesWithFailures").value(2))
            .andExpect(jsonPath("$.feeds.stalePollingLeases").value(1))
            .andExpect(jsonPath("$.content.totalContents").value(6))
            .andExpect(jsonPath("$.content.pending").value(2))
            .andExpect(jsonPath("$.content.fetching").value(1))
            .andExpect(jsonPath("$.content.ready").value(1))
            .andExpect(jsonPath("$.content.unavailable").value(1))
            .andExpect(jsonPath("$.content.retryWait").value(1))
            .andExpect(jsonPath("$.content.staleFetchingLeases").value(1))
            .andExpect(jsonPath("$.deliverySafety.autoDeliveryPaused").value(true))
            .andExpect(jsonPath("$.deliverySafety.pauseReason").value("MANUAL_PAUSE"))
            .andExpect(jsonPath("$.deliverySafety.batchCounts.ready").value(1))
            .andExpect(jsonPath("$.deliverySafety.batchCounts.sending").value(1))
            .andExpect(jsonPath("$.deliverySafety.batchCounts.uncertain").value(1))
            .andExpect(jsonPath("$.deliverySafety.batchCounts.planned").value(0))
            .andExpect(jsonPath("$.mail.smtpHostConfigured").value(false))
            .andExpect(jsonPath("$.mail.fromAddressConfigured").value(false))
            .andExpect(jsonPath("$.mail.configured").value(false))
            .andExpect(jsonPath("$.storage.artifactVolume.available").value(true))
            .andExpect(jsonPath("$.storage.artifactVolume.totalBytes").isNumber())
            .andExpect(jsonPath("$.storage.temporaryVolume.available").value(true))
            .andExpect(jsonPath("$.backup.available").value(false))
            .andExpect(jsonPath("$.backup.maxAgeSeconds").value(604800))
            .andExpect(jsonPath("$.backup.overdue").value(true))
            .andExpect(jsonPath("$.latestCleanup.runId").value(cleanupReport.runId().toString()))
            .andExpect(jsonPath("$.latestCleanup.mode").value("DRY_RUN"))
            .andExpect(jsonPath("$.latestCleanup.triggerType").value("MANUAL"))
            .andExpect(jsonPath("$.latestCleanup.totalAffected").value(0))
            .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(body.path("backup").path("lastBackupAt").isNull()).isTrue();
        assertThat(body.path("backup").path("ageSeconds").isNull()).isTrue();
        assertThat(Files.exists(backupStatusPath())).isFalse();
        assertThat(body.path("scheduler").path("registeredJobCount").asInt()).isNotNegative();
        assertThat(body.path("scheduler").path("registeredTriggerCount").asInt()).isNotNegative();
        assertThat(body.path("storage").path("artifactVolume").path("totalBytes").asLong())
            .isPositive();
        assertThat(body.path("storage").path("artifactVolume").path("usableBytes").asLong())
            .isBetween(0L, body.path("storage").path("artifactVolume").path("totalBytes").asLong());
        assertThat(body.path("storage").path("temporaryVolume").path("totalBytes").asLong())
            .isPositive();

        String responseText = result.getResponse().getContentAsString();
        assertThat(responseText)
            .doesNotContain(alice.email())
            .doesNotContain(bob.email())
            .doesNotContain("https://status.example/")
            .doesNotContain("secret")
            .doesNotContain(artifactDirectory().toString())
            .doesNotContain(backupStatusPath().toString())
            .doesNotContain("last-backup-at")
            .doesNotContain("smtp.internal");
    }

    @Test
    void reportsRecentAndOverdueBackupFromStatusFileWithoutLeakingPath() throws Exception {
        UserSession alice = createUserWithSession("status-backup");
        Instant now = Instant.now();
        String recentTimestamp = now.minus(Duration.ofHours(2)).toString();
        Files.writeString(backupStatusPath(), recentTimestamp, StandardCharsets.UTF_8);

        MvcResult recentResult = mockMvc.perform(get("/api/v1/operations/status")
                .cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.backup.available").value(true))
            .andExpect(jsonPath("$.backup.lastBackupAt").value(recentTimestamp))
            .andExpect(jsonPath("$.backup.maxAgeSeconds").value(604800))
            .andExpect(jsonPath("$.backup.overdue").value(false))
            .andReturn();
        JsonNode recentBody = objectMapper.readTree(
            recentResult.getResponse().getContentAsString());
        assertThat(recentBody.path("backup").path("ageSeconds").asLong())
            .isBetween(7100L, 7400L);
        assertThat(recentResult.getResponse().getContentAsString())
            .doesNotContain(backupStatusPath().toString())
            .doesNotContain("last-backup-at");
        assertThat(Files.readString(backupStatusPath(), StandardCharsets.UTF_8))
            .isEqualTo(recentTimestamp);

        String overdueTimestamp = now.minus(Duration.ofDays(8)).toString();
        Files.writeString(backupStatusPath(), overdueTimestamp, StandardCharsets.UTF_8);
        mockMvc.perform(get("/api/v1/operations/status").cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.backup.available").value(true))
            .andExpect(jsonPath("$.backup.lastBackupAt").value(overdueTimestamp))
            .andExpect(jsonPath("$.backup.maxAgeSeconds").value(604800))
            .andExpect(jsonPath("$.backup.overdue").value(true));
    }

    @Test
    void batchCountsRemainIsolatedPerSessionUser() throws Exception {
        UserSession alice = createUserWithSession("status-isolation-a");
        UserSession bob = createUserWithSession("status-isolation-b");
        insertBatch(alice.userId(), "UNCERTAIN");
        insertBatch(bob.userId(), "UNCERTAIN");
        insertBatch(bob.userId(), "UNCERTAIN");
        insertBatch(bob.userId(), "FAILED");

        mockMvc.perform(get("/api/v1/operations/status").cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.deliverySafety.batchCounts.uncertain").value(1))
            .andExpect(jsonPath("$.deliverySafety.batchCounts.failed").value(0));

        mockMvc.perform(get("/api/v1/operations/status").cookie(bob.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.deliverySafety.batchCounts.uncertain").value(2))
            .andExpect(jsonPath("$.deliverySafety.batchCounts.failed").value(1));
    }

    private UUID insertSource(
        String url, String status, String pollStatus, int failureCount,
        String leaseOwner, Instant leaseUntil) {
        UUID sourceId = UUID.randomUUID();
        Instant now = Instant.now();
        jdbcTemplate.update(
            "INSERT INTO app.feed_source ("
                + "id, feed_url, status, poll_status, failure_count, lease_owner, lease_until, "
                + "created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
            sourceId,
            url,
            status,
            pollStatus,
            failureCount,
            leaseOwner,
            leaseUntil == null ? null : Timestamp.from(leaseUntil),
            Timestamp.from(now),
            Timestamp.from(now));
        return sourceId;
    }

    private UUID insertEntry(UUID sourceId, String dedupeKey, Instant now) {
        UUID entryId = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.feed_entry ("
                + "id, feed_source_id, dedupe_key, title, first_seen_at, last_seen_at) "
                + "VALUES (?, ?, ?, ?, ?, ?)",
            entryId,
            sourceId,
            dedupeKey,
            "Status entry " + dedupeKey,
            Timestamp.from(now),
            Timestamp.from(now));
        return entryId;
    }

    private void insertContentRow(
        UUID entryId, String status, Instant now, String leaseOwner, Instant leaseUntil) {
        jdbcTemplate.update(
            "INSERT INTO app.article_content ("
                + "feed_entry_id, status, sanitized_html, plain_text, attempt_count, "
                + "lease_owner, lease_until, updated_at) "
                + "VALUES (?, ?, ?, ?, 0, ?, ?, ?)",
            entryId,
            status,
            "READY".equals(status) ? "<p>secret body text</p>" : null,
            "READY".equals(status) ? "secret body text" : null,
            leaseOwner,
            leaseUntil == null ? null : Timestamp.from(leaseUntil),
            Timestamp.from(now));
    }

    private UUID insertBatch(UUID userId, String status) {
        UUID batchId = UUID.randomUUID();
        Instant now = Instant.now();
        jdbcTemplate.update(
            "INSERT INTO app.delivery_batch ("
                + "id, user_id, trigger_type, trigger_request_id, window_start, window_end, "
                + "timezone, plan_version, status, created_at) "
                + "VALUES (?, ?, 'MANUAL', ?, ?, ?, 'UTC', 1, ?, ?)",
            batchId,
            userId,
            UUID.randomUUID(),
            Timestamp.from(now.minusSeconds(3600)),
            Timestamp.from(now),
            status,
            Timestamp.from(now));
        return batchId;
    }

    private UserSession createUserWithSession(String prefix) throws Exception {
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

    private static byte[] sha256(String value) throws Exception {
        return MessageDigest.getInstance("SHA-256")
            .digest(value.getBytes(StandardCharsets.UTF_8));
    }

    private record UserSession(UUID userId, String email, Cookie cookie) {
    }
}
