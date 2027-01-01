package com.openkindlerss.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.openkindlerss.delivery.application.DeliveryAutomationRunResult;
import com.openkindlerss.delivery.application.DeliveryAutomationService;
import com.openkindlerss.delivery.application.DeliveryBatchCreateOutcome;
import com.openkindlerss.delivery.application.DeliveryBatchService;
import com.openkindlerss.delivery.application.DeliveryBatchStore;
import com.openkindlerss.delivery.application.DeliveryPlanDraft;
import com.openkindlerss.delivery.application.DeliveryPlanStore;
import com.openkindlerss.delivery.domain.DeliveryBatch;
import com.openkindlerss.delivery.domain.DeliveryBatchStatus;
import com.openkindlerss.delivery.domain.DeliveryPlan;
import com.openkindlerss.delivery.domain.DeliveryWindowPolicy;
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
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * 阶段 7.1 自动投递计划调度集成测试（嵌入式 PostgreSQL 17.12.0，自动发送保持关闭）。
 *
 * <p>验证计划窗口游标持久化语义、关机/misfire 后按原计划窗口逐窗口补处理、空窗口显式记录、
 * 既有自动批次不重复创建，以及自动构建不触发任何邮件发送。
 */
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class DeliveryAutomationIntegrationTest extends PostgresIntegrationTest {

    private static final LocalTime DELIVERY_TIME = LocalTime.of(8, 0);

    @DynamicPropertySource
    static void registerAutomationProperties(DynamicPropertyRegistry registry) {
        registry.add("delivery.automation.enabled", () -> "true");
        registry.add("delivery.automation.auto-send-enabled", () -> "false");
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
    void planCursorPersistsAndResetsOnlyWhenScheduleRulesChange() {
        UUID userId = createUser("automation-cursor");

        DeliveryPlan initial = plans.upsert(draft(
            userId, true, "UTC", DELIVERY_TIME, Instant.parse("2026-06-14T07:00:00Z")));
        assertThat(initial.planVersion()).isEqualTo(1);
        assertThat(initial.nextWindowStart()).isEqualTo(Instant.parse("2026-06-13T08:00:00Z"));
        assertThat(initial.nextWindowEnd()).isEqualTo(Instant.parse("2026-06-14T08:00:00Z"));

        // 仅更新收件邮箱/其他非调度字段时保留尚未处理的窗口游标。
        DeliveryPlan emailUpdated = plans.upsert(draft(
            userId, true, "UTC", DELIVERY_TIME, Instant.parse("2026-06-14T07:30:00Z")));
        assertThat(emailUpdated.planVersion()).isEqualTo(2);
        assertThat(emailUpdated.nextWindowStart())
            .isEqualTo(Instant.parse("2026-06-13T08:00:00Z"));
        assertThat(emailUpdated.nextWindowEnd())
            .isEqualTo(Instant.parse("2026-06-14T08:00:00Z"));

        // 本地投递时间变化视为新调度规则，从保存时刻之后的下一个日边界开始。
        DeliveryPlan timeChanged = plans.upsert(new DeliveryPlanDraft(
            userId, true, "cursor-" + userId + "@kindle.example", "UTC",
            LocalTime.of(9, 0), DeliveryWindowPolicy.DAILY_V1,
            Instant.parse("2026-06-14T08:30:00Z")));
        assertThat(timeChanged.planVersion()).isEqualTo(3);
        // 08:30 UTC 尚未到新设定的 09:00 日边界，下一窗口结束于当天 09:00、起点为前一天 09:00。
        assertThat(timeChanged.nextWindowStart()).isEqualTo(Instant.parse("2026-06-13T09:00:00Z"));
        assertThat(timeChanged.nextWindowEnd()).isEqualTo(Instant.parse("2026-06-14T09:00:00Z"));

        DeliveryPlan disabled = plans.upsert(new DeliveryPlanDraft(
            userId, false, "cursor-" + userId + "@kindle.example", "UTC",
            LocalTime.of(9, 0), DeliveryWindowPolicy.DAILY_V1,
            Instant.parse("2026-06-14T10:00:00Z")));
        assertThat(disabled.planVersion()).isEqualTo(4);
        assertThat(disabled.nextWindowStart()).isNull();
        assertThat(disabled.nextWindowEnd()).isNull();

        // 恰好位于本地日边界时，重新启用后的窗口从下一日开始。
        DeliveryPlan reenabled = plans.upsert(new DeliveryPlanDraft(
            userId, true, "cursor-" + userId + "@kindle.example", "UTC",
            LocalTime.of(9, 0), DeliveryWindowPolicy.DAILY_V1,
            Instant.parse("2026-06-15T09:00:00Z")));
        assertThat(reenabled.planVersion()).isEqualTo(5);
        assertThat(reenabled.nextWindowStart()).isEqualTo(Instant.parse("2026-06-15T09:00:00Z"));
        assertThat(reenabled.nextWindowEnd()).isEqualTo(Instant.parse("2026-06-16T09:00:00Z"));
    }

    @Test
    void missedWindowsPreserveOriginalOrderRecordEmptyDecisionsAndBuildWithoutSending(
        CapturedOutput output) {
        UUID userId = createUser("automation-missed");
        plans.upsert(draft(
            userId, true, "UTC", DELIVERY_TIME, Instant.parse("2026-06-13T07:00:00Z")));
        UUID source = insertSource("Missed Source");
        subscribe(userId, source);
        insertEntry(source, "Missed Entry", Instant.parse("2026-06-13T06:00:00Z"));

        // 模拟应用关机 2 天后恢复：原游标仍停留在 6 月 12 日 08:00 至 6 月 13 日 08:00。
        Instant now = Instant.parse("2026-06-15T10:00:00Z");
        DeliveryAutomationRunResult first = automationService.run(now);
        assertThat(first)
            .isEqualTo(new DeliveryAutomationRunResult(0, 1, 1, 0, 0, 1, 0, 0));

        List<Map<String, Object>> runs = jdbcTemplate.queryForList(
            "SELECT window_start, window_end, plan_version, outcome, batch_id "
                + "FROM app.delivery_schedule_run ORDER BY window_end ASC");
        assertThat(runs).hasSize(1);
        assertThat(timestamp(runs.get(0).get("window_start")))
            .isEqualTo(Instant.parse("2026-06-12T08:00:00Z"));
        assertThat(timestamp(runs.get(0).get("window_end")))
            .isEqualTo(Instant.parse("2026-06-13T08:00:00Z"));
        assertThat(runs.get(0).get("outcome")).isEqualTo("BATCH_CREATED");
        UUID batchId = (UUID) runs.get(0).get("batch_id");

        DeliveryBatch batch = batches.findOwned(batchId, userId).orElseThrow();
        assertThat(batch.status()).isEqualTo(DeliveryBatchStatus.READY);
        assertThat(batch.windowStart()).isEqualTo(Instant.parse("2026-06-12T08:00:00Z"));
        assertThat(batch.windowEnd()).isEqualTo(Instant.parse("2026-06-13T08:00:00Z"));
        assertThat(batch.planVersion()).isEqualTo(1);
        assertThat(batch.epubFilename()).isNotBlank();
        DeliveryPlan cursorAfterFirst = plans.findByUserId(userId).orElseThrow();
        assertThat(cursorAfterFirst.nextWindowStart())
            .isEqualTo(Instant.parse("2026-06-13T08:00:00Z"));
        assertThat(cursorAfterFirst.nextWindowEnd())
            .isEqualTo(Instant.parse("2026-06-14T08:00:00Z"));
        verifyNoInteractions(mailSender);

        // 后续窗口逐一推进：空窗口也显式落库，不静默跳过。
        DeliveryAutomationRunResult second = automationService.run(now);
        assertThat(second)
            .isEqualTo(new DeliveryAutomationRunResult(0, 1, 0, 0, 1, 0, 0, 0));
        DeliveryAutomationRunResult third = automationService.run(now);
        assertThat(third)
            .isEqualTo(new DeliveryAutomationRunResult(0, 1, 0, 0, 1, 0, 0, 0));
        DeliveryAutomationRunResult fourth = automationService.run(now);
        assertThat(fourth).isEqualTo(DeliveryAutomationRunResult.none());

        runs = jdbcTemplate.queryForList(
            "SELECT window_start, window_end, plan_version, outcome, batch_id "
                + "FROM app.delivery_schedule_run ORDER BY window_end ASC");
        assertThat(runs).extracting(row -> row.get("outcome"))
            .containsExactly("BATCH_CREATED", "WINDOW_EMPTY", "WINDOW_EMPTY");
        assertThat(runs).extracting(row -> row.get("batch_id"))
            .containsExactly(batchId, null, null);
        assertThat(runs).extracting(row -> timestamp(row.get("window_end")))
            .containsExactly(
                Instant.parse("2026-06-13T08:00:00Z"),
                Instant.parse("2026-06-14T08:00:00Z"),
                Instant.parse("2026-06-15T08:00:00Z"));
        assertThat(batches.findOwned(batchId, userId).orElseThrow().status())
            .isEqualTo(DeliveryBatchStatus.READY);
        DeliveryPlan finalCursor = plans.findByUserId(userId).orElseThrow();
        assertThat(finalCursor.nextWindowStart())
            .isEqualTo(Instant.parse("2026-06-15T08:00:00Z"));
        assertThat(finalCursor.nextWindowEnd())
            .isEqualTo(Instant.parse("2026-06-16T08:00:00Z"));
        assertThat(batchCount()).isEqualTo(1);
        assertThat(scheduleRunCount()).isEqualTo(3);

        // 日志保留原计划窗口、迟到秒数与 misfire 决策，但不输出收件邮箱/条目标题。
        assertThat(output.getOut())
            .contains("decision=PRESERVE_PLANNED_WINDOW")
            .contains("misfireRecovery=true")
            .contains("lateSeconds=")
            .contains("userId=" + userId)
            .doesNotContain("cursor-" + userId + "@kindle.example")
            .doesNotContain("Missed Entry");
        verifyNoInteractions(mailSender);
    }

    @Test
    void existingScheduledBatchIsRecordedWithoutDuplicatingSnapshotAndWindowIsValidated() {
        UUID userId = createUser("automation-existing");
        plans.upsert(draft(
            userId, true, "UTC", DELIVERY_TIME, Instant.parse("2026-06-13T07:00:00Z")));
        UUID source = insertSource("Existing Source");
        subscribe(userId, source);
        insertEntry(source, "Existing Entry", Instant.parse("2026-06-13T05:00:00Z"));

        Instant windowStart = Instant.parse("2026-06-12T08:00:00Z");
        Instant windowEnd = Instant.parse("2026-06-13T08:00:00Z");
        assertThatThrownBy(() -> batchService.createScheduledForWindow(
            userId, windowStart.plusSeconds(1), windowEnd))
            .isInstanceOf(IllegalArgumentException.class);

        DeliveryBatchCreateOutcome created = batchService
            .createScheduledForWindow(userId, windowStart, windowEnd)
            .orElseThrow();
        assertThat(created.created()).isTrue();
        UUID batchId = created.batch().id();
        assertThat(itemCount(batchId)).isEqualTo(1);

        DeliveryAutomationRunResult result = automationService.run(
            Instant.parse("2026-06-13T08:00:30Z"));
        assertThat(result).isEqualTo(new DeliveryAutomationRunResult(0, 1, 0, 1, 0, 1, 0, 0));
        Map<String, Object> run = jdbcTemplate.queryForMap(
            "SELECT outcome, batch_id FROM app.delivery_schedule_run");
        assertThat(run.get("outcome")).isEqualTo("BATCH_EXISTING");
        assertThat(run.get("batch_id")).isEqualTo(batchId);
        assertThat(batchCount()).isEqualTo(1);
        assertThat(itemCount(batchId)).isEqualTo(1);
        assertThat(batches.findOwned(batchId, userId).orElseThrow().status())
            .isEqualTo(DeliveryBatchStatus.READY);
        verifyNoInteractions(mailSender);
    }

    @Test
    void scheduleCursorUpdatesAreConditionalAndInitializeOnlyWhenMissing() {
        UUID userId = createUser("automation-conditional");
        Instant initialStart = Instant.parse("2026-06-13T08:00:00Z");
        Instant initialEnd = Instant.parse("2026-06-14T08:00:00Z");
        DeliveryPlan created = plans.upsert(draft(
            userId, true, "UTC", DELIVERY_TIME, Instant.parse("2026-06-14T07:00:00Z")));
        assertThat(created.nextWindowStart()).isEqualTo(initialStart);
        assertThat(created.nextWindowEnd()).isEqualTo(initialEnd);

        assertThat(plans.initializeSchedule(
            userId, Instant.parse("2026-06-15T08:00:00Z"), Instant.parse("2026-06-16T08:00:00Z")))
            .isFalse();
        assertThat(plans.advanceSchedule(
            userId,
            created.planVersion() + 1,
            initialEnd,
            Instant.parse("2026-06-14T08:00:00Z"),
            Instant.parse("2026-06-15T08:00:00Z")))
            .isFalse();
        assertThat(plans.advanceSchedule(
            userId,
            created.planVersion(),
            initialEnd.minusSeconds(1),
            Instant.parse("2026-06-14T08:00:00Z"),
            Instant.parse("2026-06-15T08:00:00Z")))
            .isFalse();
        DeliveryPlan unchanged = plans.findByUserId(userId).orElseThrow();
        assertThat(unchanged.nextWindowStart()).isEqualTo(initialStart);
        assertThat(unchanged.nextWindowEnd()).isEqualTo(initialEnd);

        // 模拟升级前已存在但缺少游标的计划，仅在游标为空时初始化一次。
        jdbcTemplate.update(
            "UPDATE app.delivery_plan SET next_window_start = NULL, next_window_end = NULL "
                + "WHERE user_id = ?",
            userId);
        Instant initializedStart = Instant.parse("2026-06-14T08:00:00Z");
        Instant initializedEnd = Instant.parse("2026-06-15T08:00:00Z");
        assertThat(plans.initializeSchedule(userId, initializedStart, initializedEnd)).isTrue();
        assertThat(plans.initializeSchedule(
            userId, Instant.parse("2026-06-15T08:00:00Z"), Instant.parse("2026-06-16T08:00:00Z")))
            .isFalse();
        DeliveryPlan initialized = plans.findByUserId(userId).orElseThrow();
        assertThat(initialized.planVersion()).isEqualTo(created.planVersion());
        assertThat(initialized.nextWindowStart()).isEqualTo(initializedStart);
        assertThat(initialized.nextWindowEnd()).isEqualTo(initializedEnd);

        Instant advancedStart = Instant.parse("2026-06-15T08:00:00Z");
        Instant advancedEnd = Instant.parse("2026-06-16T08:00:00Z");
        assertThat(plans.advanceSchedule(
            userId, initialized.planVersion(), initializedEnd, advancedStart, advancedEnd))
            .isTrue();
        DeliveryPlan advanced = plans.findByUserId(userId).orElseThrow();
        assertThat(advanced.nextWindowStart()).isEqualTo(advancedStart);
        assertThat(advanced.nextWindowEnd()).isEqualTo(advancedEnd);
        assertThat(advanced.planVersion()).isEqualTo(initialized.planVersion());
    }

    @Test
    void duePlansForMultipleUsersAreIsolatedAndDisabledPlansAreSkipped() {
        UUID alice = createUser("automation-alice");
        UUID bob = createUser("automation-bob");
        UUID paused = createUser("automation-paused");
        plans.upsert(draft(alice, true, "UTC", DELIVERY_TIME, Instant.parse("2026-06-13T07:00:00Z")));
        plans.upsert(draft(bob, true, "UTC", DELIVERY_TIME, Instant.parse("2026-06-13T07:00:00Z")));
        plans.upsert(draft(paused, true, "UTC", DELIVERY_TIME, Instant.parse("2026-06-13T07:00:00Z")));
        DeliveryPlan disabled = plans.upsert(draft(
            paused, false, "UTC", DELIVERY_TIME, Instant.parse("2026-06-13T07:30:00Z")));
        assertThat(disabled.nextWindowStart()).isNull();
        assertThat(disabled.nextWindowEnd()).isNull();

        UUID aliceSource = insertSource("Alice Source");
        UUID bobSource = insertSource("Bob Source");
        UUID pausedSource = insertSource("Paused Source");
        subscribe(alice, aliceSource);
        subscribe(bob, bobSource);
        subscribe(paused, pausedSource);
        UUID aliceEntry = insertEntry(
            aliceSource, "Alice Entry", Instant.parse("2026-06-13T06:00:00Z"));
        UUID bobEntry = insertEntry(
            bobSource, "Bob Entry", Instant.parse("2026-06-13T05:00:00Z"));
        insertEntry(pausedSource, "Paused Entry", Instant.parse("2026-06-13T05:00:00Z"));

        DeliveryAutomationRunResult result = automationService.run(
            Instant.parse("2026-06-15T10:00:00Z"));
        assertThat(result)
            .isEqualTo(new DeliveryAutomationRunResult(0, 2, 2, 0, 0, 2, 0, 0));

        Map<String, Object> aliceBatch = jdbcTemplate.queryForMap(
            "SELECT b.id, b.user_id, b.status FROM app.delivery_batch b "
                + "JOIN app.delivery_batch_item i ON i.batch_id = b.id WHERE i.feed_entry_id = ?",
            aliceEntry);
        assertThat(aliceBatch.get("user_id")).isEqualTo(alice);
        assertThat(aliceBatch.get("status")).isEqualTo("READY");
        Map<String, Object> bobBatch = jdbcTemplate.queryForMap(
            "SELECT b.id, b.user_id, b.status FROM app.delivery_batch b "
                + "JOIN app.delivery_batch_item i ON i.batch_id = b.id WHERE i.feed_entry_id = ?",
            bobEntry);
        assertThat(bobBatch.get("user_id")).isEqualTo(bob);
        assertThat(bobBatch.get("status")).isEqualTo("READY");
        assertThat(batchCount()).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_schedule_run WHERE user_id IN (?, ?)",
            Integer.class,
            alice,
            bob)).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_schedule_run WHERE user_id = ?",
            Integer.class,
            paused)).isZero();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_batch WHERE user_id = ?",
            Integer.class,
            paused)).isZero();
        verifyNoInteractions(mailSender);
    }

    private DeliveryPlanDraft draft(
        UUID userId, boolean enabled, String timezone, LocalTime localTime, Instant updatedAt) {
        return new DeliveryPlanDraft(
            userId,
            enabled,
            "cursor-" + userId + "@kindle.example",
            timezone,
            localTime,
            DeliveryWindowPolicy.DAILY_V1,
            updatedAt);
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

    private int itemCount(UUID batchId) {
        return jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_batch_item WHERE batch_id = ?",
            Integer.class,
            batchId);
    }

    private static Instant timestamp(Object value) {
        return ((Timestamp) value).toInstant();
    }
}
