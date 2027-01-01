package com.openkindlerss.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.openkindlerss.identity.adapter.web.AuthController;
import com.openkindlerss.support.PostgresIntegrationTest;
import jakarta.servlet.http.Cookie;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 阶段 7.2 自动投递安全门控与人工核查恢复 API 集成测试。
 *
 * <p>验证接口需要有效会话与 CSRF；默认暂停状态必须显式确认核查积压后才能恢复；
 * 存在 SENDING 批次时拒绝恢复；暂停/恢复写入审计事件与 UNCERTAIN/SENDING 快照，
 * 且不发送任何邮件。持久恢复检测与作业扫描见其它集成测试。
 */
@SpringBootTest
@AutoConfigureMockMvc
class DeliverySafetyIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void resetDeliveryDataAndSafetyState() {
        jdbcTemplate.update("DELETE FROM app.delivery_attempt");
        jdbcTemplate.update("DELETE FROM app.delivery_schedule_run");
        jdbcTemplate.update("UPDATE app.delivery_batch SET resent_from_batch_id = NULL");
        jdbcTemplate.update("DELETE FROM app.delivery_batch_item_image");
        jdbcTemplate.update("DELETE FROM app.delivery_batch_item");
        jdbcTemplate.update("DELETE FROM app.delivery_batch");
        jdbcTemplate.update("DELETE FROM app.delivery_backlog_release");
        jdbcTemplate.update("DELETE FROM app.delivery_plan");
        jdbcTemplate.update(
            "UPDATE app.delivery_safety_state SET auto_delivery_paused = true, "
                + "pause_reason = 'INITIAL_SAFE_DEFAULT', paused_at = now(), updated_at = now(), "
                + "last_resumed_at = NULL, last_resumed_by_user_id = NULL WHERE id = 1");
    }

    @Test
    void safetyApiRequiresAuthAndCsrfAndResumesOnlyAfterConfirmedBacklogReview()
        throws Exception {
        UserSession user = createUserWithSession("safety-api");
        String csrf = csrfTokenFor(user);

        mockMvc.perform(get("/api/v1/operations/delivery-safety"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));
        mockMvc.perform(post("/api/v1/operations/delivery-safety/pause")
                .cookie(user.cookie()))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));
        mockMvc.perform(post("/api/v1/operations/recovery/run")
                .cookie(user.cookie()))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));

        MvcResult initial = mockMvc.perform(get("/api/v1/operations/delivery-safety")
                .cookie(user.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.autoDeliveryPaused").value(true))
            .andExpect(jsonPath("$.pauseReason").value("INITIAL_SAFE_DEFAULT"))
            .andExpect(jsonPath("$.pausedAt").isNotEmpty())
            .andExpect(jsonPath("$.lastResumedAt").value(nullValue()))
            .andExpect(jsonPath("$.batchCounts.uncertain").value(0))
            .andReturn();
        assertThat(initial.getResponse().getContentAsString()).doesNotContain(user.email());

        insertBatch(user.userId(), "UNCERTAIN", null, null, "SMTP_RESULT_UNKNOWN");
        mockMvc.perform(get("/api/v1/operations/delivery-safety")
                .cookie(user.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.batchCounts.uncertain").value(1));

        // 未显式确认积压核查时返回 409，状态保持暂停。
        mockMvc.perform(post("/api/v1/operations/delivery-safety/resume")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_SAFETY_CONFIRMATION_REQUIRED"));
        mockMvc.perform(post("/api/v1/operations/delivery-safety/resume")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmBacklogReviewed\":false}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_SAFETY_CONFIRMATION_REQUIRED"));
        assertThat(safetyState().get("auto_delivery_paused")).isEqualTo(true);

        // 存在活跃 SENDING 批次时即使确认也返回 409，不允许静默恢复。
        UUID sendingBatch = insertBatch(
            user.userId(),
            "SENDING",
            "safety-send-worker",
            Instant.now().plusSeconds(300),
            null);
        mockMvc.perform(post("/api/v1/operations/delivery-safety/resume")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmBacklogReviewed\":true}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_SAFETY_SENDING_IN_PROGRESS"));
        assertThat(safetyState().get("auto_delivery_paused")).isEqualTo(true);

        jdbcTemplate.update("DELETE FROM app.delivery_batch WHERE id = ?", sendingBatch);
        MvcResult resumed = mockMvc.perform(post("/api/v1/operations/delivery-safety/resume")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmBacklogReviewed\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.autoDeliveryPaused").value(false))
            .andExpect(jsonPath("$.pauseReason").value(nullValue()))
            .andExpect(jsonPath("$.pausedAt").value(nullValue()))
            .andExpect(jsonPath("$.lastResumedAt").isNotEmpty())
            .andExpect(jsonPath("$.batchCounts.uncertain").value(1))
            .andReturn();
        assertThat(resumed.getResponse().getContentAsString()).doesNotContain(user.email());
        Map<String, Object> resumedRow = safetyState();
        assertThat(resumedRow.get("auto_delivery_paused")).isEqualTo(false);
        assertThat(resumedRow.get("pause_reason")).isNull();
        assertThat(resumedRow.get("last_resumed_by_user_id")).isEqualTo(user.userId());

        List<Map<String, Object>> resumeEvents = events("MANUAL_RESUME", user.userId());
        assertThat(resumeEvents).hasSize(1);
        assertThat(resumeEvents.get(0).get("actor_user_id")).isEqualTo(user.userId());
        assertThat(resumeEvents.get(0).get("pause_reason")).isNull();
        assertThat(resumeEvents.get(0).get("uncertain_batch_count")).isEqualTo(1);
        assertThat(resumeEvents.get(0).get("sending_batch_count")).isEqualTo(0);

        // 已恢复时重复恢复幂等，不再追加审计事件。
        mockMvc.perform(post("/api/v1/operations/delivery-safety/resume")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmBacklogReviewed\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.autoDeliveryPaused").value(false));
        assertThat(events("MANUAL_RESUME", user.userId())).hasSize(1);

        mockMvc.perform(post("/api/v1/operations/delivery-safety/pause")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.autoDeliveryPaused").value(true))
            .andExpect(jsonPath("$.pauseReason").value("MANUAL_PAUSE"))
            .andExpect(jsonPath("$.pausedAt").isNotEmpty())
            .andExpect(jsonPath("$.lastResumedAt").isNotEmpty())
            .andExpect(jsonPath("$.batchCounts.uncertain").value(1));
        mockMvc.perform(post("/api/v1/operations/delivery-safety/pause")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.pauseReason").value("MANUAL_PAUSE"));

        List<Map<String, Object>> pauseEvents = events("MANUAL_PAUSE", user.userId());
        assertThat(pauseEvents).hasSize(1);
        assertThat(pauseEvents.get(0).get("pause_reason")).isEqualTo("MANUAL_PAUSE");
        assertThat(pauseEvents.get(0).get("uncertain_batch_count")).isEqualTo(1);
        assertThat(pauseEvents.get(0).get("sending_batch_count")).isEqualTo(0);
    }

    private UUID insertBatch(
        UUID userId, String status, String leaseOwner, Instant leaseUntil, String errorCode) {
        UUID batchId = UUID.randomUUID();
        Instant now = Instant.now();
        jdbcTemplate.update(
            "INSERT INTO app.delivery_batch ("
                + "id, user_id, trigger_type, trigger_request_id, window_start, window_end, "
                + "timezone, plan_version, status, created_at, last_error_code, lease_owner, "
                + "lease_until) VALUES (?, ?, 'MANUAL', ?, ?, ?, 'UTC', 1, ?, ?, ?, ?, ?)",
            batchId,
            userId,
            UUID.randomUUID(),
            Timestamp.from(now.minusSeconds(3600)),
            Timestamp.from(now),
            status,
            Timestamp.from(now),
            errorCode,
            leaseOwner,
            leaseUntil == null ? null : Timestamp.from(leaseUntil));
        return batchId;
    }

    private Map<String, Object> safetyState() {
        return jdbcTemplate.queryForMap(
            "SELECT auto_delivery_paused, pause_reason, paused_at, last_resumed_at, "
                + "last_resumed_by_user_id FROM app.delivery_safety_state WHERE id = 1");
    }

    private List<Map<String, Object>> events(String eventType, UUID actorUserId) {
        return jdbcTemplate.queryForList(
            "SELECT actor_user_id, pause_reason, uncertain_batch_count, sending_batch_count "
                + "FROM app.delivery_safety_event "
                + "WHERE event_type = ? AND actor_user_id = ? ORDER BY occurred_at",
            eventType,
            actorUserId);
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

    private String csrfTokenFor(UserSession user) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/auth/me").cookie(user.cookie()))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        String token = body.path("csrfToken").asText();
        assertThat(token).isNotBlank();
        return token;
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
