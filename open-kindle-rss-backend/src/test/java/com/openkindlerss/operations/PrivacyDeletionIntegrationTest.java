package com.openkindlerss.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.openkindlerss.identity.adapter.web.AuthController;
import com.openkindlerss.support.PostgresIntegrationTest;

import jakarta.servlet.http.Cookie;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalTime;
import java.util.Map;
import java.util.UUID;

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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 阶段 7.6 用户隐私删除集成测试（嵌入式 PostgreSQL 17）。
 *
 * <p>验证当前用户删除预检只读且仅返回计数、删除端点受会话/CSRF 与显式确认保护、
 * 存在进行中批次或 artifact 无法安全删除时拒绝且不修改数据库、确认后仅清理当前用户的
 * 个人数据与受控 artifact、匿名停用账号并保留实例审计外键、解除跨用户重发关联、
 * 保留共享来源/条目/正文与其他用户数据，且响应/日志不泄露敏感值。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class PrivacyDeletionIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void cleanPrivacyData() {
        jdbcTemplate.update("DELETE FROM app.privacy_deletion_audit");
        jdbcTemplate.update("DELETE FROM app.cleanup_run");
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
        jdbcTemplate.update("DELETE FROM app.user_feed_group");
        jdbcTemplate.update("DELETE FROM app.poll_run");
        jdbcTemplate.update("DELETE FROM app.article_image");
        jdbcTemplate.update("DELETE FROM app.feed_entry");
        jdbcTemplate.update("DELETE FROM app.feed_source");
        jdbcTemplate.update("DELETE FROM app.login_token");
        jdbcTemplate.update("DELETE FROM app.user_session");
    }

    @Test
    void privacyEndpointsRequireSessionCsrfAndExplicitConfirmation() throws Exception {
        mockMvc.perform(get("/api/v1/operations/privacy/deletion-preview"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));
        mockMvc.perform(post("/api/v1/operations/privacy/delete")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmDelete\":true}"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));

        UserSession user = createUserWithSession("privacy-contract");
        String csrf = csrfTokenFor(user);

        mockMvc.perform(post("/api/v1/operations/privacy/delete")
                .cookie(user.cookie())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmDelete\":true}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));

        MvcResult previewResult = mockMvc.perform(get("/api/v1/operations/privacy/deletion-preview")
                .cookie(user.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.observedAt").isNotEmpty())
            .andExpect(jsonPath("$.loginTokens").value(0))
            .andExpect(jsonPath("$.sessions").value(1))
            .andExpect(jsonPath("$.subscriptions").value(0))
            .andExpect(jsonPath("$.feedGroups").value(0))
            .andExpect(jsonPath("$.filterRules").value(0))
            .andExpect(jsonPath("$.favorites").value(0))
            .andExpect(jsonPath("$.deliveryPlans").value(0))
            .andExpect(jsonPath("$.deliveryBatches").value(0))
            .andExpect(jsonPath("$.deliveryBatchItems").value(0))
            .andExpect(jsonPath("$.deliveryAttempts").value(0))
            .andExpect(jsonPath("$.deliveryScheduleRuns").value(0))
            .andExpect(jsonPath("$.deliveryBacklogReleases").value(0))
            .andExpect(jsonPath("$.deliveryResendLinksToUnlink").value(0))
            .andExpect(jsonPath("$.artifactFiles").value(0))
            .andReturn();
        assertThat(previewResult.getResponse().getContentAsString()).doesNotContain(user.email());

        // 缺失请求体、false、null 与空对象均必须返回 409，且不修改数据、不写审计。
        mockMvc.perform(post("/api/v1/operations/privacy/delete")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.code").value("PRIVACY_DELETION_CONFIRMATION_REQUIRED"));
        for (String body : new String[] {
            "{\"confirmDelete\":false}",
            "{\"confirmDelete\":null}",
            "{}"
        }) {
            mockMvc.perform(post("/api/v1/operations/privacy/delete")
                    .cookie(user.cookie())
                    .header(AuthController.CSRF_HEADER_NAME, csrf)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("PRIVACY_DELETION_CONFIRMATION_REQUIRED"));
        }
        assertThat(auditCount()).isZero();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.user_session WHERE user_id = ?",
            Integer.class,
            user.userId())).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM app.app_user WHERE id = ?",
            String.class,
            user.userId())).isEqualTo("ACTIVE");
    }

    @Test
    void deletionRejectsInProgressBatchesAndUnsafeArtifactsWithoutChangingData() throws Exception {
        UserSession user = createUserWithSession("privacy-reject");
        String csrf = csrfTokenFor(user);
        UUID sourceId = insertSource("https://privacy-reject.example/feed.xml", "Reject Source");
        UUID entryId = insertEntry(sourceId, "Reject Entry", "secret reject body");
        insertContent(entryId, "secret reject body");
        insertSubscription(user.userId(), sourceId, null);
        insertLoginToken(user.userId());
        insertPlan(user.userId());
        UUID batchId = insertBatch(user.userId(), "BUILDING", null, null);

        // 进行中的 BUILDING / SENDING 批次优先于 artifact 校验被拒绝，数据库与文件保持不变。
        for (String status : new String[] {"BUILDING", "SENDING"}) {
            jdbcTemplate.update(
                "UPDATE app.delivery_batch SET status = ? WHERE id = ?", status, batchId);
            mockMvc.perform(post("/api/v1/operations/privacy/delete")
                    .cookie(user.cookie())
                    .header(AuthController.CSRF_HEADER_NAME, csrf)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"confirmDelete\":true}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("PRIVACY_DELETION_IN_PROGRESS"));
            assertUnchangedAfterRejection(user, sourceId, batchId);
        }
        // 结束进行中状态，避免后续 artifact 校验场景被 IN_PROGRESS 优先拦截。
        jdbcTemplate.update(
            "UPDATE app.delivery_batch SET status = 'FAILED' WHERE id = ?", batchId);

        // READY 批次的受控目录位置若是符号链接，deleteIfPresent 返回 false，拒绝且不删数据库记录，
        // 也不删除符号链接指向的外部文件。
        UUID safeBatchId = insertBatch(user.userId(), "READY", null, null);
        String location = safeBatchId + "/escaped.epub";
        Path link = artifactDirectory().resolve(safeBatchId.toString()).resolve("escaped.epub");
        Path outside = artifactDirectory().getParent().resolve("outside-" + UUID.randomUUID() + ".epub");
        Files.createDirectories(link.getParent());
        Files.writeString(outside, "do-not-delete");
        Files.createSymbolicLink(link, outside);
        jdbcTemplate.update(
            "UPDATE app.delivery_batch SET artifact_location = ?, epub_filename = 'escaped.epub' "
                + "WHERE id = ?",
            location,
            safeBatchId);

        mockMvc.perform(get("/api/v1/operations/privacy/deletion-preview")
                .cookie(user.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.subscriptions").value(1))
            .andExpect(jsonPath("$.loginTokens").value(1))
            .andExpect(jsonPath("$.deliveryPlans").value(1))
            .andExpect(jsonPath("$.deliveryBatches").value(2))
            .andExpect(jsonPath("$.artifactFiles").value(1));

        mockMvc.perform(post("/api/v1/operations/privacy/delete")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmDelete\":true}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.code").value("PRIVACY_DELETION_ARTIFACT_FAILED"));
        assertThat(Files.readString(outside)).isEqualTo("do-not-delete");
        assertThat(Files.isSymbolicLink(link)).isTrue();
        assertThat(auditCount()).isZero();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM app.app_user WHERE id = ?",
            String.class,
            user.userId())).isEqualTo("ACTIVE");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.privacy_deletion_audit WHERE user_id = ?",
            Integer.class,
            user.userId())).isZero();
        assertThat(countForUser("subscription", user.userId())).isEqualTo(1);
        assertThat(countForUser("delivery_plan", user.userId())).isEqualTo(1);
        assertThat(countForUser("delivery_batch", user.userId())).isEqualTo(2);
        assertThat(countForUser("login_token", user.userId())).isEqualTo(1);
        assertThat(countForUser("user_session", user.userId())).isEqualTo(1);

        Files.deleteIfExists(link);
        Files.deleteIfExists(outside);
    }

    @Test
    void confirmedDeletionRemovesOnlyCurrentUserPersonalDataAndKeepsSharedRows(
        CapturedOutput output) throws Exception {
        UserSession alice = createUserWithSession("privacy-alice");
        UserSession bob = createUserWithSession("privacy-bob");
        Instant now = Instant.now();
        UUID sourceA = insertSource("https://privacy.example/a.xml", "Shared A");
        UUID sourceB = insertSource("https://privacy.example/b.xml", "Shared B");
        UUID entryA = insertEntry(sourceA, "Secret Alice Title A", "secret alice body A");
        UUID entryB = insertEntry(sourceA, "Shared Entry B", "shared body B");
        insertContent(entryA, "secret alice body A");
        insertContent(entryB, "shared body B");
        insertArticleImage(entryA);

        // Alice 的各类个人数据。
        insertLoginToken(alice.userId());
        insertLoginToken(alice.userId());
        insertSession(alice.userId());
        UUID groupId = insertGroup(alice.userId(), "Alice Group");
        UUID subA = insertSubscription(alice.userId(), sourceA, groupId);
        UUID subB = insertSubscription(alice.userId(), sourceB, null);
        insertFavorite(alice.userId(), entryA);
        insertFilterRule(alice.userId(), subA, "alice scoped rule");
        insertFilterRule(alice.userId(), null, "alice global rule");
        insertPlanWithKindleEmail(alice.userId(), "alice-kindle@example.invalid");
        ArtifactFile aliceSentArtifact = insertBatchWithArtifact(alice.userId(), "SENT", null);
        UUID aliceSent = aliceSentArtifact.batchId();
        ArtifactFile aliceUncertainArtifact =
            insertBatchWithArtifact(alice.userId(), "UNCERTAIN", aliceSent);
        UUID aliceUncertain = aliceUncertainArtifact.batchId();
        UUID aliceReady = insertBatch(alice.userId(), "READY", null, null);
        UUID aliceCancelled = insertBatch(alice.userId(), "CANCELLED", null, null);
        insertBatchItem(aliceSent, entryA, 0);
        insertBatchItem(aliceUncertain, entryA, 0);
        insertBatchItem(aliceReady, entryB, 0);
        insertBatchItemImage(aliceSent, entryA, 0);
        insertAttempt(aliceSent, 1, "ACCEPTED");
        insertAttempt(aliceUncertain, 1, "UNKNOWN");
        insertScheduleRun(alice.userId(), 1, 1, "BATCH_CREATED", aliceSent);
        insertScheduleRun(alice.userId(), 1, 2, "WINDOW_EMPTY", null);
        insertBacklogRelease(alice.userId(), alice.userId());

        // Bob 的个人数据（含一个指向 Alice 批次的跨用户重发关联，用于验证 NO ACTION 解除）。
        insertLoginToken(bob.userId());
        UUID bobPlan = insertPlan(bob.userId());
        insertSubscription(bob.userId(), sourceA, null);
        insertFavorite(bob.userId(), entryA);
        insertFilterRule(bob.userId(), null, "bob global rule");
        ArtifactFile bobArtifact = insertBatchWithArtifact(bob.userId(), "SENT", aliceSent);
        UUID bobBatch = bobArtifact.batchId();
        insertBatchItem(bobBatch, entryA, 0);
        insertBatchItemImage(bobBatch, entryA, 0);
        insertAttempt(bobBatch, 1, "ACCEPTED");

        // 预检只读，仅返回当前用户计数。
        MvcResult previewResult = mockMvc.perform(get("/api/v1/operations/privacy/deletion-preview")
                .cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.loginTokens").value(2))
            .andExpect(jsonPath("$.sessions").value(2))
            .andExpect(jsonPath("$.subscriptions").value(2))
            .andExpect(jsonPath("$.feedGroups").value(1))
            .andExpect(jsonPath("$.filterRules").value(2))
            .andExpect(jsonPath("$.favorites").value(1))
            .andExpect(jsonPath("$.deliveryPlans").value(1))
            .andExpect(jsonPath("$.deliveryBatches").value(4))
            .andExpect(jsonPath("$.deliveryBatchItems").value(3))
            .andExpect(jsonPath("$.deliveryAttempts").value(2))
            .andExpect(jsonPath("$.deliveryScheduleRuns").value(2))
            .andExpect(jsonPath("$.deliveryBacklogReleases").value(1))
            .andExpect(jsonPath("$.deliveryResendLinksToUnlink").value(1))
            .andExpect(jsonPath("$.artifactFiles").value(2))
            .andReturn();
        String previewJson = previewResult.getResponse().getContentAsString();
        assertThat(previewJson)
            .doesNotContain(alice.email())
            .doesNotContain("alice-kindle@example.invalid")
            .doesNotContain("secret alice body A")
            .doesNotContain("Secret Alice Title A")
            .doesNotContain(artifactDirectory().toString())
            .doesNotContain(".epub");
        assertThat(countForUser("subscription", alice.userId())).isEqualTo(2);
        assertThat(countForUser("delivery_batch", alice.userId())).isEqualTo(4);
        assertThat(auditCount()).isZero();
        assertThat(Files.exists(bobArtifact.file())).isTrue();

        String csrf = csrfTokenFor(alice);
        MvcResult deleteResult = mockMvc.perform(post("/api/v1/operations/privacy/delete")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmDelete\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.deletedAt").isNotEmpty())
            .andExpect(jsonPath("$.accountAnonymized").value(true))
            .andExpect(jsonPath("$.loginTokens").value(2))
            .andExpect(jsonPath("$.sessions").value(2))
            .andExpect(jsonPath("$.subscriptions").value(2))
            .andExpect(jsonPath("$.feedGroups").value(1))
            .andExpect(jsonPath("$.filterRules").value(2))
            .andExpect(jsonPath("$.favorites").value(1))
            .andExpect(jsonPath("$.deliveryPlans").value(1))
            .andExpect(jsonPath("$.deliveryBatches").value(4))
            .andExpect(jsonPath("$.deliveryBatchItems").value(3))
            .andExpect(jsonPath("$.deliveryAttempts").value(2))
            .andExpect(jsonPath("$.deliveryScheduleRuns").value(2))
            .andExpect(jsonPath("$.deliveryBacklogReleases").value(1))
            .andExpect(jsonPath("$.deliveryResendLinksUnlinked").value(1))
            .andExpect(jsonPath("$.artifactFiles").value(2))
            .andReturn();
        String deleteJson = deleteResult.getResponse().getContentAsString();
        JsonNode deleteBody = objectMapper.readTree(deleteJson);
        Instant deletedAt = Instant.parse(deleteBody.path("deletedAt").asText());
        assertThat(deleteJson)
            .doesNotContain(alice.email())
            .doesNotContain(bob.email())
            .doesNotContain("alice-kindle@example.invalid")
            .doesNotContain("secret alice body A")
            .doesNotContain("Secret Alice Title A")
            .doesNotContain(artifactDirectory().toString())
            .doesNotContain(".epub");

        // Alice 的个人数据与受控 artifact 全部清理，账号匿名停用但 UUID 行保留供审计外键引用。
        for (String table : new String[] {
            "login_token", "user_session", "subscription", "user_feed_group", "filter_rule",
            "favorite", "delivery_plan", "delivery_batch", "delivery_schedule_run",
            "delivery_backlog_release"
        }) {
            assertThat(countForUser(table, alice.userId())).as("table %s", table).isZero();
        }
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_batch_item WHERE batch_id IN (?, ?, ?, ?)",
            Integer.class,
            aliceSent,
            aliceUncertain,
            aliceReady,
            aliceCancelled)).isZero();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_batch_item_image WHERE batch_id IN (?, ?, ?, ?)",
            Integer.class,
            aliceSent,
            aliceUncertain,
            aliceReady,
            aliceCancelled)).isZero();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_batch_item_image WHERE batch_id = ?",
            Integer.class,
            bobBatch)).isEqualTo(1);
        // 共享正文图片属于共享内容，不随单个用户隐私删除删除。
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.article_image WHERE feed_entry_id = ?",
            Integer.class,
            entryA)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_attempt WHERE batch_id IN (?, ?, ?, ?)",
            Integer.class,
            aliceSent,
            aliceUncertain,
            aliceReady,
            aliceCancelled)).isZero();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.feed_source WHERE id = ?", Integer.class, sourceA))
            .isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.feed_entry WHERE id IN (?, ?)", Integer.class, entryA, entryB))
            .isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.article_content WHERE feed_entry_id = ?",
            Integer.class,
            entryA)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT plain_text FROM app.article_content WHERE feed_entry_id = ?",
            String.class,
            entryA)).isEqualTo("secret alice body A");

        Map<String, Object> userRow = jdbcTemplate.queryForMap(
            "SELECT email_normalized, display_name, status FROM app.app_user WHERE id = ?",
            alice.userId());
        assertThat(userRow.get("email_normalized"))
            .isEqualTo("deleted+" + alice.userId() + "@deleted.invalid");
        assertThat(userRow.get("display_name")).isNull();
        assertThat(userRow.get("status")).isEqualTo("DISABLED");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.app_user WHERE email_normalized = ?",
            Integer.class,
            alice.email())).isZero();

        Map<String, Object> audit = jdbcTemplate.queryForMap(
            "SELECT * FROM app.privacy_deletion_audit WHERE user_id = ?", alice.userId());
        assertThat(audit.get("deleted_at")).isNotNull();
        assertThat(audit.get("login_tokens")).isEqualTo(2);
        assertThat(audit.get("sessions")).isEqualTo(2);
        assertThat(audit.get("subscriptions")).isEqualTo(2);
        assertThat(audit.get("feed_groups")).isEqualTo(1);
        assertThat(audit.get("filter_rules")).isEqualTo(2);
        assertThat(audit.get("favorites")).isEqualTo(1);
        assertThat(audit.get("delivery_plans")).isEqualTo(1);
        assertThat(audit.get("delivery_batches")).isEqualTo(4);
        assertThat(audit.get("delivery_batch_items")).isEqualTo(3);
        assertThat(audit.get("delivery_attempts")).isEqualTo(2);
        assertThat(audit.get("delivery_schedule_runs")).isEqualTo(2);
        assertThat(audit.get("delivery_backlog_releases")).isEqualTo(1);
        assertThat(audit.get("delivery_resend_links_unlinked")).isEqualTo(1);
        assertThat(audit.get("artifact_files")).isEqualTo(2);
        assertThat(deletedAt).isNotNull();

        // Alice 的受控 artifact 已删除，Bob 的 artifact、数据与重发关联处理结果符合预期。
        assertThat(Files.exists(aliceSentArtifact.file())).isFalse();
        assertThat(Files.exists(aliceUncertainArtifact.file())).isFalse();
        assertThat(Files.exists(bobArtifact.file())).isTrue();
        assertThat(countForUser("subscription", bob.userId())).isEqualTo(1);
        assertThat(countForUser("filter_rule", bob.userId())).isEqualTo(1);
        assertThat(countForUser("favorite", bob.userId())).isEqualTo(1);
        assertThat(countForUser("delivery_plan", bob.userId())).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_plan WHERE id = ?", Integer.class, bobPlan))
            .isEqualTo(1);
        Map<String, Object> bobBatchRow = jdbcTemplate.queryForMap(
            "SELECT user_id, status, resent_from_batch_id, artifact_location "
                + "FROM app.delivery_batch WHERE id = ?",
            bobBatch);
        assertThat(bobBatchRow.get("user_id")).isEqualTo(bob.userId());
        assertThat(bobBatchRow.get("status")).isEqualTo("SENT");
        assertThat(bobBatchRow.get("resent_from_batch_id")).isNull();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_batch_item WHERE batch_id = ?",
            Integer.class,
            bobBatch)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_attempt WHERE batch_id = ?",
            Integer.class,
            bobBatch)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM app.app_user WHERE id = ?",
            String.class,
            bob.userId())).isEqualTo("ACTIVE");
        mockMvc.perform(get("/api/v1/auth/me").cookie(bob.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.user.id").value(bob.userId().toString()));

        // Alice 原会话随删除失效，重复删除也无法再通过认证。
        mockMvc.perform(get("/api/v1/auth/me").cookie(alice.cookie()))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));
        mockMvc.perform(post("/api/v1/operations/privacy/delete")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmDelete\":true}"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));

        // 当前测试配置允许登录邮箱为空：原邮箱再次请求 magic link 仍返回统一 202，
        // 不创建新用户/不使用已删除用户/不写入令牌（若部署者仍把原邮箱列入允许列表，
        // 则按既有允许邮箱语义创建全新账号，旧账号不会被恢复）。
        mockMvc.perform(post("/api/v1/auth/magic-link")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + alice.email() + "\"}"))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.message")
                .value("If the address is allowed, a sign-in link has been sent."));
        assertThat(countForUser("login_token", alice.userId())).isZero();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.app_user WHERE email_normalized = ?",
            Integer.class,
            alice.email())).isZero();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM app.app_user WHERE id = ?",
            String.class,
            alice.userId())).isEqualTo("DISABLED");

        assertThat(output.getAll())
            .doesNotContain(alice.email())
            .doesNotContain(bob.email())
            .doesNotContain("alice-kindle@example.invalid")
            .doesNotContain("secret alice body A")
            .doesNotContain("Secret Alice Title A")
            .doesNotContain(artifactDirectory().toString())
            .doesNotContain(".epub");
        assertThat(deletedAt).isAfterOrEqualTo(now.minusSeconds(5));
    }

    private void assertUnchangedAfterRejection(
        UserSession user, UUID sourceId, UUID batchId) {
        assertThat(auditCount()).isZero();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM app.app_user WHERE id = ?",
            String.class,
            user.userId())).isEqualTo("ACTIVE");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.subscription WHERE user_id = ? AND feed_source_id = ?",
            Integer.class,
            user.userId(),
            sourceId)).isEqualTo(1);
        assertThat(countForUser("delivery_plan", user.userId())).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_batch WHERE id = ?", Integer.class, batchId))
            .isEqualTo(1);
        assertThat(countForUser("login_token", user.userId())).isEqualTo(1);
        assertThat(countForUser("user_session", user.userId())).isEqualTo(1);
    }

    private int auditCount() {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.privacy_deletion_audit", Integer.class);
        return count == null ? 0 : count;
    }

    private int countForUser(String table, UUID userId) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app." + table + " WHERE user_id = ?",
            Integer.class,
            userId);
        return count == null ? 0 : count;
    }

    private UUID insertSource(String feedUrl, String title) {
        UUID sourceId = UUID.randomUUID();
        Instant now = Instant.now();
        jdbcTemplate.update(
            "INSERT INTO app.feed_source ("
                + "id, feed_url, site_url, title, description, language, status, poll_status, "
                + "failure_count, created_at, updated_at) "
                + "VALUES (?, ?, 'https://privacy.example/', ?, 'Privacy Source 描述', 'zh', "
                + "'ACTIVE', 'IDLE', 0, ?, ?)",
            sourceId,
            feedUrl,
            title,
            Timestamp.from(now),
            Timestamp.from(now));
        return sourceId;
    }

    private UUID insertEntry(UUID sourceId, String title, String body) {
        UUID entryId = UUID.randomUUID();
        Instant now = Instant.now();
        jdbcTemplate.update(
            "INSERT INTO app.feed_entry ("
                + "id, feed_source_id, dedupe_key, external_id, canonical_url, title, author, "
                + "summary, published_at, first_seen_at, last_seen_at, content_hash) "
                + "VALUES (?, ?, ?, ?, ?, ?, 'Privacy Author', ?, ?, ?, ?, ?)",
            entryId,
            sourceId,
            "privacy:" + entryId,
            "ext-" + entryId,
            "https://privacy.example/" + entryId,
            title,
            body,
            Timestamp.from(now),
            Timestamp.from(now),
            Timestamp.from(now),
            sha256(body));
        return entryId;
    }

    private void insertContent(UUID entryId, String plainText) {
        jdbcTemplate.update(
            "INSERT INTO app.article_content ("
                + "feed_entry_id, status, sanitized_html, plain_text, extractor_name, "
                + "processor_version, fetched_at, attempt_count, next_attempt_at, "
                + "last_error_code, lease_owner, lease_until, updated_at) "
                + "VALUES (?, 'READY', ?, ?, 'test', 'v1', now(), 1, NULL, NULL, NULL, NULL, now())",
            entryId,
            "<p>" + plainText + "</p>",
            plainText);
    }

    private void insertLoginToken(UUID userId) {
        jdbcTemplate.update(
            "INSERT INTO app.login_token ("
                + "id, user_id, token_hash, expires_at, consumed_at, created_at, "
                + "request_ip_hash, delivery_status) "
                + "VALUES (?, ?, ?, ?, NULL, now(), ?, 'ACCEPTED')",
            UUID.randomUUID(),
            userId,
            randomBytes(),
            Timestamp.from(Instant.now().plusSeconds(3600)),
            randomBytes());
    }

    private void insertSession(UUID userId) {
        String rawToken = "second-session-" + UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.user_session ("
                + "id, user_id, session_hash, created_at, expires_at, last_seen_at, revoked_at) "
                + "VALUES (?, ?, ?, now(), ?, now(), NULL)",
            UUID.randomUUID(),
            userId,
            sha256(rawToken),
            Timestamp.from(Instant.now().plusSeconds(86_400)));
    }

    private UUID insertGroup(UUID userId, String name) {
        UUID groupId = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.user_feed_group ("
                + "id, user_id, name, position, created_at, updated_at) "
                + "VALUES (?, ?, ?, 0, now(), now())",
            groupId,
            userId,
            name);
        return groupId;
    }

    private UUID insertSubscription(UUID userId, UUID sourceId, UUID groupId) {
        UUID subscriptionId = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.subscription ("
                + "id, user_id, feed_source_id, enabled, display_name, group_id, "
                + "created_at, updated_at) "
                + "VALUES (?, ?, ?, true, NULL, ?, now(), now())",
            subscriptionId,
            userId,
            sourceId,
            groupId);
        return subscriptionId;
    }

    private void insertFavorite(UUID userId, UUID entryId) {
        jdbcTemplate.update(
            "INSERT INTO app.favorite (user_id, feed_entry_id, created_at) VALUES (?, ?, now())",
            userId,
            entryId);
    }

    private void insertFilterRule(UUID userId, UUID subscriptionId, String name) {
        jdbcTemplate.update(
            "INSERT INTO app.filter_rule ("
                + "id, user_id, subscription_id, name, field, operator, value, enabled, "
                + "position, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, 'TITLE', 'CONTAINS', 'privacy', true, 0, now(), now())",
            UUID.randomUUID(),
            userId,
            subscriptionId,
            name);
    }

    private UUID insertPlan(UUID userId) {
        return insertPlanWithKindleEmail(userId, "kindle-" + userId + "@example.invalid");
    }

    private UUID insertPlanWithKindleEmail(UUID userId, String kindleEmail) {
        UUID planId = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.delivery_plan ("
                + "id, user_id, enabled, kindle_email, timezone, local_time, schedule_config, "
                + "rule_version, plan_version, updated_at) "
                + "VALUES (?, ?, false, ?, 'UTC', ?, '{}'::jsonb, 1, 1, now())",
            planId,
            userId,
            kindleEmail,
            Time.valueOf(LocalTime.of(8, 0)));
        return planId;
    }

    private ArtifactFile insertBatchWithArtifact(UUID userId, String status, UUID resentFrom) {
        UUID batchId = UUID.randomUUID();
        String filename = batchId + "-art.epub";
        String location = batchId + "/" + filename;
        Path file = artifactDirectory().resolve(batchId.toString()).resolve(filename);
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, new byte[] {1, 2, 3, 4});
        } catch (IOException exception) {
            throw new java.io.UncheckedIOException(exception);
        }
        insertBatchRow(batchId, userId, status, location, resentFrom);
        return new ArtifactFile(batchId, location, file);
    }

    private UUID insertBatch(UUID userId, String status, String location, UUID resentFrom) {
        UUID batchId = UUID.randomUUID();
        insertBatchRow(batchId, userId, status, location, resentFrom);
        return batchId;
    }

    private void insertBatchRow(
        UUID batchId, UUID userId, String status, String location, UUID resentFrom) {
        Instant now = Instant.now();
        String filename = location == null ? null : Path.of(location).getFileName().toString();
        Timestamp sentAt = "SENT".equals(status) ? Timestamp.from(now) : null;
        jdbcTemplate.update(
            "INSERT INTO app.delivery_batch ("
                + "id, user_id, trigger_type, trigger_request_id, window_start, window_end, "
                + "timezone, plan_version, status, created_at, ready_at, sent_at, "
                + "epub_filename, epub_sha256, artifact_location, epub_size_bytes, "
                + "epub_generator_version, epub_template_version, resent_from_batch_id) "
                + "VALUES (?, ?, 'MANUAL', ?, ?, ?, 'UTC', 1, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            batchId,
            userId,
            UUID.randomUUID(),
            Timestamp.from(now.minusSeconds(7200)),
            Timestamp.from(now.minusSeconds(3600)),
            status,
            Timestamp.from(now.minusSeconds(3500)),
            Timestamp.from(now.minusSeconds(3400)),
            sentAt,
            filename,
            location == null ? null : sha256("epub-" + batchId),
            location,
            location == null ? null : 4,
            location == null ? null : "test",
            location == null ? null : "v1",
            resentFrom);
    }

    private void insertBatchItem(UUID batchId, UUID entryId, int ordinal) {
        jdbcTemplate.update(
            "INSERT INTO app.delivery_batch_item ("
                + "batch_id, feed_entry_id, ordinal, title_snapshot, author_snapshot, "
                + "source_title_snapshot, url_snapshot, published_at_snapshot, "
                + "sanitized_content_snapshot, content_source) "
                + "VALUES (?, ?, ?, 'Snapshot Title', '作者', 'Source', "
                + "'https://privacy.example/item', now(), '<p>snapshot</p>', 'FULL_TEXT')",
            batchId,
            entryId,
            ordinal);
    }

    private void insertArticleImage(UUID entryId) {
        byte[] payload = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        String hash = java.util.HexFormat.of().formatHex(sha256Bytes(payload));
        jdbcTemplate.update(
            "INSERT INTO app.article_image ("
                + "feed_entry_id, image_ordinal, source_url, content_hash, media_type, "
                + "width, height, size_bytes, payload, created_at) "
                + "VALUES (?, 0, ?, ?, 'image/png', 1, 1, ?, ?, now())",
            entryId,
            "https://privacy.example/image-" + entryId + ".png",
            hash,
            payload.length,
            payload);
    }

    private void insertBatchItemImage(UUID batchId, UUID entryId, int ordinal) {
        byte[] payload = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        String hash = java.util.HexFormat.of().formatHex(sha256Bytes(payload));
        jdbcTemplate.update(
            "INSERT INTO app.delivery_batch_item_image ("
                + "batch_id, feed_entry_id, image_ordinal, source_url, content_hash, media_type, "
                + "width, height, size_bytes, payload, created_at) "
                + "VALUES (?, ?, ?, ?, ?, 'image/png', 1, 1, ?, ?, now())",
            batchId,
            entryId,
            ordinal,
            "https://privacy.example/snapshot-" + batchId + "-" + ordinal + ".png",
            hash,
            payload.length,
            payload);
    }

    private static byte[] sha256Bytes(byte[] value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private void insertAttempt(UUID batchId, int attemptNo, String status) {
        Instant now = Instant.now();
        jdbcTemplate.update(
            "INSERT INTO app.delivery_attempt ("
                + "id, batch_id, attempt_no, status, started_at, finished_at, smtp_message_id, "
                + "recipient_hash, error_code, sanitized_detail) "
                + "VALUES (?, ?, ?, ?, ?, ?, NULL, ?, ?, NULL)",
            UUID.randomUUID(),
            batchId,
            attemptNo,
            status,
            Timestamp.from(now.minusSeconds(300)),
            Timestamp.from(now.minusSeconds(290)),
            randomBytes(),
            "UNKNOWN".equals(status) ? "SMTP_RESULT_UNKNOWN" : null);
    }

    private void insertScheduleRun(
        UUID userId, int planVersion, int windowOffset, String outcome, UUID batchId) {
        Instant base = Instant.now().minusSeconds(86400L * 5);
        Instant start = base.plusSeconds(3600L * windowOffset);
        jdbcTemplate.update(
            "INSERT INTO app.delivery_schedule_run ("
                + "id, user_id, plan_version, window_start, window_end, outcome, batch_id, "
                + "processed_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, now())",
            UUID.randomUUID(),
            userId,
            planVersion,
            Timestamp.from(start),
            Timestamp.from(start.plusSeconds(3600)),
            outcome,
            batchId);
    }

    private void insertBacklogRelease(UUID userId, UUID actorUserId) {
        jdbcTemplate.update(
            "INSERT INTO app.delivery_backlog_release ("
                + "id, user_id, plan_version, released_through, pending_windows, "
                + "actor_user_id, released_at) "
                + "VALUES (?, ?, 1, now(), 4, ?, now())",
            UUID.randomUUID(),
            userId,
            actorUserId);
    }

    private UserSession createUserWithSession(String prefix) {
        String email = prefix + "-" + UUID.randomUUID() + "@example.com";
        UUID userId = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.app_user (id, email_normalized, display_name, status, created_at, updated_at) "
                + "VALUES (?, ?, ?, 'ACTIVE', now(), now())",
            userId,
            email,
            prefix + " display");
        String rawToken = "session-" + UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.user_session ("
                + "id, user_id, session_hash, created_at, expires_at, last_seen_at, revoked_at) "
                + "VALUES (?, ?, ?, now(), ?, now(), NULL)",
            UUID.randomUUID(),
            userId,
            sha256(rawToken),
            Timestamp.from(Instant.now().plusSeconds(86_400)));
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

    private static byte[] randomBytes() {
        return sha256(UUID.randomUUID().toString());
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

    private record ArtifactFile(UUID batchId, String location, Path file) {
    }
}
