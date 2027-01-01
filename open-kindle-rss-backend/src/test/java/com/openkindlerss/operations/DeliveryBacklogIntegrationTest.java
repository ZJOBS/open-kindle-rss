package com.openkindlerss.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.openkindlerss.delivery.application.DeliveryAutomationRunResult;
import com.openkindlerss.delivery.application.DeliveryAutomationService;
import com.openkindlerss.delivery.application.DeliveryPlanDraft;
import com.openkindlerss.delivery.application.DeliveryPlanStore;
import com.openkindlerss.delivery.domain.DeliveryPlan;
import com.openkindlerss.delivery.domain.DeliveryWindowPolicy;
import com.openkindlerss.identity.adapter.web.AuthController;
import com.openkindlerss.mail.application.MailSender;
import com.openkindlerss.support.PostgresIntegrationTest;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 阶段 7.5 跨窗口积压限速与人工释放集成测试（嵌入式 PostgreSQL 17）。
 *
 * <p>验证计划到期未处理窗口数超过 {@code delivery.automation.max-backlog-windows} 时自动调度挂起
 * 该计划：保留原窗口游标、不创建批次、不记录窗口处理、不静默跳过且不再占用后续扫描；人工释放必须
 * 受会话/CSRF 保护并显式确认，追加审计后仍按原计划窗口逐窗口补处理；释放不绕过实例级安全门控，
 * 不影响其他用户，且日志与响应不包含邮箱、标题或正文。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class DeliveryBacklogIntegrationTest extends PostgresIntegrationTest {

    @DynamicPropertySource
    static void registerAutomationProperties(DynamicPropertyRegistry registry) {
        registry.add("delivery.automation.enabled", () -> "true");
        registry.add("delivery.automation.auto-send-enabled", () -> "false");
        registry.add("spring.quartz.auto-startup", () -> "false");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private DeliveryPlanStore plans;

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
        jdbcTemplate.update(
            "UPDATE app.delivery_safety_state SET auto_delivery_paused = false, "
                + "pause_reason = NULL, paused_at = NULL, updated_at = now(), "
                + "last_resumed_at = NULL, last_resumed_by_user_id = NULL WHERE id = 1");
    }

    @Test
    void backlogEndpointsRequireAuthAndCsrfAndReleaseNeedsExplicitConfirmation() throws Exception {
        UserSession user = createUserWithSession("backlog-api");
        String csrf = csrfTokenFor(user);

        mockMvc.perform(get("/api/v1/operations/delivery-backlog"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));
        mockMvc.perform(post("/api/v1/operations/delivery-backlog/release")
                .cookie(user.cookie())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmBacklogReviewed\":true}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));

        MvcResult empty = mockMvc.perform(get("/api/v1/operations/delivery-backlog")
                .cookie(user.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.observedAt").isNotEmpty())
            .andExpect(jsonPath("$.planConfigured").value(false))
            .andExpect(jsonPath("$.planEnabled").value(false))
            .andExpect(jsonPath("$.nextWindowStart").doesNotExist())
            .andExpect(jsonPath("$.nextWindowEnd").doesNotExist())
            .andExpect(jsonPath("$.maxBacklogWindows").value(3))
            .andExpect(jsonPath("$.pendingWindows").value(0))
            .andExpect(jsonPath("$.backlogHeld").value(false))
            .andExpect(jsonPath("$.backlogHoldSince").doesNotExist())
            .andExpect(jsonPath("$.backlogReleasedThrough").doesNotExist())
            .andExpect(jsonPath("$.lastReleasedAt").doesNotExist())
            .andReturn();
        assertThat(empty.getResponse().getContentAsString()).doesNotContain(user.email());

        // 未提交确认或明确 false 时均返回 409，且先于计划存在性校验。
        mockMvc.perform(post("/api/v1/operations/delivery-backlog/release")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmBacklogReviewed\":false}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_BACKLOG_CONFIRMATION_REQUIRED"));
        mockMvc.perform(post("/api/v1/operations/delivery-backlog/release")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_BACKLOG_CONFIRMATION_REQUIRED"));

        // 已确认但尚未配置计划返回 404。
        mockMvc.perform(post("/api/v1/operations/delivery-backlog/release")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmBacklogReviewed\":true}"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_PLAN_NOT_FOUND"));
        assertThat(auditCount(user.userId())).isZero();
    }

    @Test
    void backlogHoldBlocksAutomationUntilConfirmedReleaseThenResumesOriginalWindows(
        CapturedOutput output) throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant boundary = now.minusSeconds(60);
        LocalTime localTime = boundary.atZone(ZoneOffset.UTC).toLocalTime();
        Instant firstWindowStart = boundary.minus(Duration.ofDays(5));
        Instant firstWindowEnd = boundary.minus(Duration.ofDays(4));
        Instant lastDueWindowEnd = boundary;

        UserSession user = createUserWithSession("backlog-hold");
        DeliveryPlan initial = plans.upsert(new DeliveryPlanDraft(
            user.userId(),
            true,
            "backlog-" + user.userId() + "@kindle.example",
            "UTC",
            localTime,
            DeliveryWindowPolicy.DAILY_V1,
            firstWindowStart));
        assertThat(initial.planVersion()).isEqualTo(1);
        assertThat(initial.nextWindowStart()).isEqualTo(firstWindowStart);
        assertThat(initial.nextWindowEnd()).isEqualTo(firstWindowEnd);
        assertThat(initial.backlogHoldSince()).isNull();
        assertThat(initial.backlogReleasedThrough()).isNull();

        UUID source = insertSource("Backlog Source");
        subscribe(user.userId(), source);
        insertEntry(source, "Backlog Entry Title", firstWindowStart.plusSeconds(3600));

        // 5 个到期窗口 > 默认阈值 3：挂起计划，不推进游标、不建批次、不记录窗口处理。
        DeliveryAutomationRunResult heldResult = automationService.run(now);
        assertThat(heldResult)
            .isEqualTo(new DeliveryAutomationRunResult(0, 0, 0, 0, 0, 0, 0, 1, 0));

        DeliveryPlan heldPlan = plans.findByUserId(user.userId()).orElseThrow();
        assertThat(heldPlan.nextWindowStart()).isEqualTo(firstWindowStart);
        assertThat(heldPlan.nextWindowEnd()).isEqualTo(firstWindowEnd);
        assertThat(heldPlan.backlogHoldSince()).isEqualTo(now);
        assertThat(heldPlan.backlogReleasedThrough()).isNull();
        assertThat(scheduleRunCount()).isZero();
        assertThat(batchCount()).isZero();
        assertThat(auditCount(user.userId())).isZero();
        verifyNoInteractions(mailSender);

        // 已挂起计划被到期扫描排除，不与正常计划竞争扫描配额，也不重复写挂起日志。
        DeliveryAutomationRunResult second = automationService.run(now);
        assertThat(second).isEqualTo(DeliveryAutomationRunResult.none());
        assertThat(plans.findByUserId(user.userId()).orElseThrow().backlogHoldSince())
            .isEqualTo(now);
        assertThat(scheduleRunCount()).isZero();

        String csrf = csrfTokenFor(user);
        MvcResult statusBeforeRelease = mockMvc.perform(
                get("/api/v1/operations/delivery-backlog").cookie(user.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.planConfigured").value(true))
            .andExpect(jsonPath("$.planEnabled").value(true))
            .andExpect(jsonPath("$.nextWindowStart").value(firstWindowStart.toString()))
            .andExpect(jsonPath("$.nextWindowEnd").value(firstWindowEnd.toString()))
            .andExpect(jsonPath("$.maxBacklogWindows").value(3))
            .andExpect(jsonPath("$.pendingWindows").value(5))
            .andExpect(jsonPath("$.backlogHeld").value(true))
            .andExpect(jsonPath("$.backlogHoldSince").value(now.toString()))
            .andExpect(jsonPath("$.backlogReleasedThrough").doesNotExist())
            .andExpect(jsonPath("$.lastReleasedAt").doesNotExist())
            .andReturn();
        assertThat(statusBeforeRelease.getResponse().getContentAsString())
            .doesNotContain(user.email())
            .doesNotContain("kindle.example")
            .doesNotContain("Backlog Entry Title");

        mockMvc.perform(post("/api/v1/operations/delivery-backlog/release")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmBacklogReviewed\":false}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_BACKLOG_CONFIRMATION_REQUIRED"));
        assertThat(plans.findByUserId(user.userId()).orElseThrow().backlogHoldSince())
            .isEqualTo(now);
        assertThat(auditCount(user.userId())).isZero();

        MvcResult released = mockMvc.perform(post("/api/v1/operations/delivery-backlog/release")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmBacklogReviewed\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.planConfigured").value(true))
            .andExpect(jsonPath("$.nextWindowEnd").value(firstWindowEnd.toString()))
            .andExpect(jsonPath("$.maxBacklogWindows").value(3))
            .andExpect(jsonPath("$.pendingWindows").value(5))
            .andExpect(jsonPath("$.backlogHeld").value(false))
            .andExpect(jsonPath("$.backlogHoldSince").doesNotExist())
            .andExpect(jsonPath("$.backlogReleasedThrough").isNotEmpty())
            .andExpect(jsonPath("$.lastReleasedAt").isNotEmpty())
            .andReturn();
        assertThat(released.getResponse().getContentAsString())
            .doesNotContain(user.email())
            .doesNotContain("kindle.example")
            .doesNotContain("Backlog Entry Title");

        DeliveryPlan releasedPlan = plans.findByUserId(user.userId()).orElseThrow();
        assertThat(releasedPlan.backlogHoldSince()).isNull();
        assertThat(releasedPlan.backlogReleasedThrough()).isNotNull();
        assertThat(releasedPlan.nextWindowStart()).isEqualTo(firstWindowStart);
        assertThat(releasedPlan.nextWindowEnd()).isEqualTo(firstWindowEnd);
        List<Map<String, Object>> audits = audits(user.userId());
        assertThat(audits).hasSize(1);
        assertThat(audits.get(0).get("plan_version")).isEqualTo(1);
        assertThat(audits.get(0).get("pending_windows")).isEqualTo(5);
        assertThat(audits.get(0).get("actor_user_id")).isEqualTo(user.userId());
        assertThat(((Timestamp) audits.get(0).get("released_through")).toInstant())
            .isEqualTo(((Timestamp) audits.get(0).get("released_at")).toInstant());

        // 未处于积压挂起时重复释放幂等，不追加审计。
        mockMvc.perform(post("/api/v1/operations/delivery-backlog/release")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmBacklogReviewed\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.backlogHeld").value(false));
        assertThat(auditCount(user.userId())).isEqualTo(1);

        // 释放后自动调度仍按原窗口逐轮逐窗口补处理，不跳过、不改写窗口。
        DeliveryAutomationRunResult firstAfterRelease = automationService.run(now);
        assertThat(firstAfterRelease)
            .isEqualTo(new DeliveryAutomationRunResult(0, 1, 1, 0, 0, 1, 0, 0, 0));
        List<Map<String, Object>> runs = scheduleRuns();
        assertThat(runs).hasSize(1);
        assertThat(((Timestamp) runs.get(0).get("window_start")).toInstant())
            .isEqualTo(firstWindowStart);
        assertThat(((Timestamp) runs.get(0).get("window_end")).toInstant())
            .isEqualTo(firstWindowEnd);
        assertThat(runs.get(0).get("outcome")).isEqualTo("BATCH_CREATED");
        UUID batchId = (UUID) runs.get(0).get("batch_id");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM app.delivery_batch WHERE id = ?", String.class, batchId))
            .isEqualTo("READY");
        assertThat(((Timestamp) jdbcTemplate.queryForObject(
            "SELECT window_start FROM app.delivery_batch WHERE id = ?",
            Timestamp.class,
            batchId)).toInstant()).isEqualTo(firstWindowStart);
        assertThat(((Timestamp) jdbcTemplate.queryForObject(
            "SELECT window_end FROM app.delivery_batch WHERE id = ?",
            Timestamp.class,
            batchId)).toInstant()).isEqualTo(firstWindowEnd);
        verifyNoInteractions(mailSender);

        for (int remaining = 0; remaining < 4; remaining++) {
            DeliveryAutomationRunResult next = automationService.run(now);
            assertThat(next)
                .isEqualTo(new DeliveryAutomationRunResult(0, 1, 0, 0, 1, 0, 0, 0, 0));
        }
        DeliveryAutomationRunResult done = automationService.run(now);
        assertThat(done).isEqualTo(DeliveryAutomationRunResult.none());

        runs = scheduleRuns();
        assertThat(runs).hasSize(5);
        assertThat(runs).extracting(row -> ((Timestamp) row.get("window_end")).toInstant())
            .containsExactly(
                firstWindowEnd,
                firstWindowEnd.plus(Duration.ofDays(1)),
                firstWindowEnd.plus(Duration.ofDays(2)),
                firstWindowEnd.plus(Duration.ofDays(3)),
                lastDueWindowEnd);
        assertThat(runs).extracting(row -> row.get("outcome"))
            .containsExactly(
                "BATCH_CREATED",
                "WINDOW_EMPTY",
                "WINDOW_EMPTY",
                "WINDOW_EMPTY",
                "WINDOW_EMPTY");
        assertThat(batchCount()).isEqualTo(1);
        DeliveryPlan finalPlan = plans.findByUserId(user.userId()).orElseThrow();
        assertThat(finalPlan.nextWindowStart()).isEqualTo(boundary);
        assertThat(finalPlan.nextWindowEnd()).isEqualTo(boundary.plus(Duration.ofDays(1)));
        assertThat(finalPlan.backlogHoldSince()).isNull();
        assertThat(finalPlan.backlogReleasedThrough()).isNull();
        verifyNoInteractions(mailSender);

        assertThat(output.getOut())
            .contains("decision=BACKLOG_HOLD")
            .contains("pendingWindows=5")
            .contains("maxBacklogWindows=3")
            .contains("decision=PRESERVE_PLANNED_WINDOW")
            .contains("misfireRecovery=true")
            .doesNotContain(user.email())
            .doesNotContain("kindle.example")
            .doesNotContain("Backlog Entry Title");
    }

    @Test
    void releaseIsIdempotentUserScopedAndDoesNotBypassSafetyGate() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant boundary = now.minusSeconds(60);
        LocalTime localTime = boundary.atZone(ZoneOffset.UTC).toLocalTime();
        Instant firstWindowStart = boundary.minus(Duration.ofDays(5));
        Instant firstWindowEnd = boundary.minus(Duration.ofDays(4));

        UserSession alice = createUserWithSession("backlog-alice");
        UserSession bob = createUserWithSession("backlog-bob");
        plans.upsert(new DeliveryPlanDraft(
            alice.userId(),
            true,
            "alice-" + alice.userId() + "@kindle.example",
            "UTC",
            localTime,
            DeliveryWindowPolicy.DAILY_V1,
            firstWindowStart));
        DeliveryPlan bobPlan = plans.upsert(new DeliveryPlanDraft(
            bob.userId(),
            true,
            "bob-" + bob.userId() + "@kindle.example",
            "UTC",
            localTime,
            DeliveryWindowPolicy.DAILY_V1,
            now));
        assertThat(bobPlan.nextWindowEnd()).isEqualTo(boundary.plus(Duration.ofDays(1)));

        // 仅 Alice 因积压被挂起；随后实例级安全门控处于暂停。
        DeliveryAutomationRunResult held = automationService.run(now);
        assertThat(held.heldBacklogPlans()).isEqualTo(1);
        jdbcTemplate.update(
            "UPDATE app.delivery_safety_state SET auto_delivery_paused = true, "
                + "pause_reason = 'MANUAL_PAUSE', paused_at = now(), updated_at = now() WHERE id = 1");

        String aliceCsrf = csrfTokenFor(alice);
        mockMvc.perform(post("/api/v1/operations/delivery-backlog/release")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmBacklogReviewed\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.backlogHeld").value(false))
            .andExpect(jsonPath("$.backlogReleasedThrough").isNotEmpty());
        assertThat(auditCount(alice.userId())).isEqualTo(1);
        // 释放只解除该计划积压挂起，不解除实例级暂停安全门控。
        Map<String, Object> safety = jdbcTemplate.queryForMap(
            "SELECT auto_delivery_paused, pause_reason FROM app.delivery_safety_state WHERE id = 1");
        assertThat(safety.get("auto_delivery_paused")).isEqualTo(true);
        assertThat(safety.get("pause_reason")).isEqualTo("MANUAL_PAUSE");
        assertThat(scheduleRunCount()).isZero();

        MvcResult bobStatus = mockMvc.perform(get("/api/v1/operations/delivery-backlog")
                .cookie(bob.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.planConfigured").value(true))
            .andExpect(jsonPath("$.planEnabled").value(true))
            .andExpect(jsonPath("$.nextWindowEnd").value(bobPlan.nextWindowEnd().toString()))
            .andExpect(jsonPath("$.pendingWindows").value(0))
            .andExpect(jsonPath("$.backlogHeld").value(false))
            .andExpect(jsonPath("$.backlogHoldSince").doesNotExist())
            .andExpect(jsonPath("$.backlogReleasedThrough").doesNotExist())
            .andExpect(jsonPath("$.lastReleasedAt").doesNotExist())
            .andReturn();
        assertThat(bobStatus.getResponse().getContentAsString())
            .doesNotContain(alice.email())
            .doesNotContain("kindle.example");

        // Bob 未处于积压挂起，确认释放幂等且不写审计；不能读取或影响 Alice 的释放状态。
        String bobCsrf = csrfTokenFor(bob);
        mockMvc.perform(post("/api/v1/operations/delivery-backlog/release")
                .cookie(bob.cookie())
                .header(AuthController.CSRF_HEADER_NAME, bobCsrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmBacklogReviewed\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.backlogHeld").value(false))
            .andExpect(jsonPath("$.backlogReleasedThrough").doesNotExist());
        assertThat(auditCount(bob.userId())).isZero();
        assertThat(auditCount(alice.userId())).isEqualTo(1);
        assertThat(plans.findByUserId(alice.userId()).orElseThrow().backlogReleasedThrough())
            .isNotNull();
        assertThat(plans.findByUserId(bob.userId()).orElseThrow().backlogReleasedThrough())
            .isNull();
        assertThat(firstWindowStart).isBefore(firstWindowEnd);
    }

    @Test
    void planEditsPreserveBacklogStateOnlyWhenScheduleRulesUnchanged() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant boundary = now.minusSeconds(60);
        LocalTime localTime = boundary.atZone(ZoneOffset.UTC).toLocalTime();
        Instant firstWindowStart = boundary.minus(Duration.ofDays(5));
        Instant firstWindowEnd = boundary.minus(Duration.ofDays(4));
        UUID userId = createUser("backlog-edit");

        plans.upsert(new DeliveryPlanDraft(
            userId,
            true,
            "edit-" + userId + "@kindle.example",
            "UTC",
            localTime,
            DeliveryWindowPolicy.DAILY_V1,
            firstWindowStart));
        assertThat(plans.markBacklogHold(userId, now)).isTrue();
        assertThat(plans.releaseBacklog(userId, now.plusSeconds(60))).isTrue();
        assertThat(plans.markBacklogHold(userId, now.plusSeconds(120))).isTrue();

        // 仅修改收件邮箱保留游标与积压挂起/释放状态，不能通过改邮箱绕过人工确认。
        DeliveryPlan emailChanged = plans.upsert(new DeliveryPlanDraft(
            userId,
            true,
            "edit-new-" + userId + "@kindle.example",
            "UTC",
            localTime,
            DeliveryWindowPolicy.DAILY_V1,
            now.plusSeconds(300)));
        assertThat(emailChanged.planVersion()).isEqualTo(2);
        assertThat(emailChanged.nextWindowStart()).isEqualTo(firstWindowStart);
        assertThat(emailChanged.nextWindowEnd()).isEqualTo(firstWindowEnd);
        assertThat(emailChanged.backlogHoldSince()).isEqualTo(now.plusSeconds(120));
        assertThat(emailChanged.backlogReleasedThrough()).isEqualTo(now.plusSeconds(60));

        // 修改日程规则会重算窗口游标，同时清空积压挂起与释放水位。
        DeliveryPlan scheduleChanged = plans.upsert(new DeliveryPlanDraft(
            userId,
            true,
            "edit-new-" + userId + "@kindle.example",
            "UTC",
            localTime.plusHours(1),
            DeliveryWindowPolicy.DAILY_V1,
            now.plusSeconds(600)));
        assertThat(scheduleChanged.planVersion()).isEqualTo(3);
        assertThat(scheduleChanged.backlogHoldSince()).isNull();
        assertThat(scheduleChanged.backlogReleasedThrough()).isNull();
        assertThat(scheduleChanged.nextWindowStart()).isNotNull();
        assertThat(scheduleChanged.nextWindowEnd()).isNotNull();

        // 禁用计划清空游标与积压状态。
        assertThat(plans.markBacklogHold(userId, now.plusSeconds(700))).isTrue();
        DeliveryPlan disabled = plans.upsert(new DeliveryPlanDraft(
            userId,
            false,
            "edit-new-" + userId + "@kindle.example",
            "UTC",
            localTime.plusHours(1),
            DeliveryWindowPolicy.DAILY_V1,
            now.plusSeconds(800)));
        assertThat(disabled.nextWindowStart()).isNull();
        assertThat(disabled.nextWindowEnd()).isNull();
        assertThat(disabled.backlogHoldSince()).isNull();
        assertThat(disabled.backlogReleasedThrough()).isNull();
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

    private int batchCount() {
        return jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_batch", Integer.class);
    }

    private int scheduleRunCount() {
        return jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_schedule_run", Integer.class);
    }

    private List<Map<String, Object>> scheduleRuns() {
        return jdbcTemplate.queryForList(
            "SELECT window_start, window_end, outcome, batch_id "
                + "FROM app.delivery_schedule_run ORDER BY window_end ASC");
    }

    private int auditCount(UUID userId) {
        return jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_backlog_release WHERE user_id = ?",
            Integer.class,
            userId);
    }

    private List<Map<String, Object>> audits(UUID userId) {
        return jdbcTemplate.queryForList(
            "SELECT user_id, plan_version, released_through, pending_windows, actor_user_id, "
                + "released_at FROM app.delivery_backlog_release "
                + "WHERE user_id = ? ORDER BY released_at ASC",
            userId);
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
