package com.openkindlerss.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.openkindlerss.identity.adapter.web.AuthController;
import com.openkindlerss.operations.application.CleanupMode;
import com.openkindlerss.operations.application.CleanupRunReport;
import com.openkindlerss.operations.application.CleanupTrigger;
import com.openkindlerss.operations.application.OperationsCleanupService;
import com.openkindlerss.support.PostgresIntegrationTest;
import jakarta.servlet.http.Cookie;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Duration;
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
 * 阶段 7.3 数据与 EPUB artifact 保留期清理集成测试（OPS-03）。
 *
 * <p>验证 dry-run 列出候选对象但不删除；apply 必须显式确认且重新校验保护条件；
 * 收藏、进行中正文、任何批次快照引用条目、未完成/UNCERTAIN 批次引用正文与产物不被误删；
 * 终态批次 artifact 删除文件后清空存储位置并记录清理时间；全部运行写入清理审计表。
 * 周期触发仅 dry-run 且不删除任何数据。
 */
@SpringBootTest(properties = "operations.cleanup.batch-size=2")
@AutoConfigureMockMvc
class CleanupIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OperationsCleanupService cleanupService;

    @BeforeEach
    void cleanCleanupData() {
        jdbcTemplate.update("DELETE FROM app.cleanup_run");
        jdbcTemplate.update("DELETE FROM app.delivery_attempt");
        jdbcTemplate.update("DELETE FROM app.delivery_schedule_run");
        jdbcTemplate.update("UPDATE app.delivery_batch SET resent_from_batch_id = NULL");
        jdbcTemplate.update("DELETE FROM app.delivery_batch_item_image");
        jdbcTemplate.update("DELETE FROM app.delivery_batch_item");
        jdbcTemplate.update("DELETE FROM app.delivery_batch");
        jdbcTemplate.update("DELETE FROM app.favorite");
        jdbcTemplate.update("DELETE FROM app.article_image");
        jdbcTemplate.update("DELETE FROM app.article_content");
        jdbcTemplate.update("DELETE FROM app.filter_rule");
        jdbcTemplate.update("DELETE FROM app.subscription");
        jdbcTemplate.update("DELETE FROM app.poll_run");
        jdbcTemplate.update("DELETE FROM app.feed_entry");
        jdbcTemplate.update("DELETE FROM app.feed_source");
        jdbcTemplate.update("DELETE FROM app.login_token");
        jdbcTemplate.update("DELETE FROM app.user_session");
    }

    @Test
    void dryRunListsCandidatesWithoutDeletingAndApplyRequiresConfirmationAndProtectsReferences()
        throws Exception {
        UserSession user = createUserWithSession("cleanup-api");
        String csrf = csrfTokenFor(user);
        Instant now = Instant.now();
        Instant old = now.minus(Duration.ofDays(1000));
        UUID sourceId = insertSource();

        // 过期登录令牌 3 个（受 batch-size=2 截断），以及 1 个未过期令牌。
        UUID expiredToken1 = insertLoginToken(user.userId(), old);
        insertLoginToken(user.userId(), old.plusSeconds(10));
        insertLoginToken(user.userId(), old.plusSeconds(20));
        insertLoginToken(user.userId(), now.plusSeconds(3600));
        // 过期与已撤销会话各 1 个；当前有效会话保留。
        insertSession(user.userId(), old, null);
        insertSession(user.userId(), now.plusSeconds(86400), old);
        // 已完成轮询记录 1 个、未完成轮询记录 1 个、新完成记录 1 个。
        insertPollRun(sourceId, old, old.plusSeconds(60), "SUCCESS");
        insertPollRun(sourceId, old, null, "SUCCESS");
        insertPollRun(sourceId, now.minusSeconds(60), now.minusSeconds(30), "SUCCESS");

        // A：无收藏/批次引用，正文与条目均可清理。
        UUID entryA = insertEntry(sourceId, "A", old, "hash-a");
        insertContent(entryA, "READY", old, "<p>secret article body A</p>", "secret body A");
        insertArticleImage(entryA);
        // B：收藏引用，正文与条目均不可清理。
        UUID entryB = insertEntry(sourceId, "B", old, "hash-b");
        insertContent(entryB, "READY", old, "<p>secret article body B</p>", "secret body B");
        insertArticleImage(entryB);
        jdbcTemplate.update(
            "INSERT INTO app.favorite (user_id, feed_entry_id, created_at) VALUES (?, ?, ?)",
            user.userId(),
            entryB,
            Timestamp.from(old));
        // C：被终态批次引用，条目不可删除，但正文清理允许（批次有独立不可变快照）。
        UUID entryC = insertEntry(sourceId, "C", old, "hash-c");
        insertContent(entryC, "READY", old, "<p>secret article body C</p>", "secret body C");
        insertArticleImage(entryC);
        // D：被 UNCERTAIN 批次引用，正文与条目均不可清理。
        UUID entryD = insertEntry(sourceId, "D", old, "hash-d");
        insertContent(entryD, "READY", old, "<p>secret article body D</p>", "secret body D");
        // E：仍有进行中的正文抓取，条目不可清理。
        UUID entryE = insertEntry(sourceId, "E", old, "hash-e");
        insertContent(entryE, "PENDING", old, null, null);
        // F：无正文、无引用，条目可清理。
        UUID entryF = insertEntry(sourceId, "F", old, "hash-f");
        // G：新条目及新正文，均不在保留期之外。
        UUID entryG = insertEntry(sourceId, "G", now, "hash-g");
        insertContent(entryG, "READY", now, "<p>fresh body G</p>", "fresh body G");

        Instant oldSent = old.minusSeconds(300);
        ArtifactFile artifactSent = insertBatchWithArtifact(
            user.userId(), "SENT", oldSent, oldSent.minusSeconds(60), old);
        insertBatchItem(artifactSent.batchId(), entryC, 0);
        ArtifactFile artifactFailed = insertBatchWithArtifact(
            user.userId(), "FAILED", null, old.minusSeconds(200), old);
        ArtifactFile artifactCancelled = insertBatchWithArtifact(
            user.userId(), "CANCELLED", null, old.minusSeconds(100), old);
        ArtifactFile artifactUncertain = insertBatchWithArtifact(
            user.userId(), "UNCERTAIN", null, old.minusSeconds(400), old);
        insertBatchItem(artifactUncertain.batchId(), entryD, 0);
        ArtifactFile artifactSending = insertBatchWithArtifact(
            user.userId(), "SENDING", null, old.minusSeconds(400), old);
        ArtifactFile artifactReady = insertBatchWithArtifact(
            user.userId(), "READY", null, old.minusSeconds(400), old);
        ArtifactFile artifactFresh = insertBatchWithArtifact(
            user.userId(), "SENT", now, now.minusSeconds(10), now);

        mockMvc.perform(post("/api/v1/operations/cleanup/dry-run"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));
        mockMvc.perform(post("/api/v1/operations/cleanup/dry-run").cookie(user.cookie()))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));
        mockMvc.perform(post("/api/v1/operations/cleanup/apply").cookie(user.cookie()))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));

        MvcResult dryRunResult = mockMvc.perform(post("/api/v1/operations/cleanup/dry-run")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.mode").value("DRY_RUN"))
            .andExpect(jsonPath("$.triggerType").value("MANUAL"))
            .andExpect(jsonPath("$.batchSize").value(2))
            .andExpect(jsonPath("$.loginTokens.candidateCount").value(3))
            .andExpect(jsonPath("$.loginTokens.candidateIds.length()").value(2))
            .andExpect(jsonPath("$.loginTokens.truncated").value(true))
            .andExpect(jsonPath("$.loginTokens.affectedCount").value(0))
            .andExpect(jsonPath("$.sessions.candidateCount").value(2))
            .andExpect(jsonPath("$.sessions.candidateIds.length()").value(2))
            .andExpect(jsonPath("$.sessions.truncated").value(false))
            .andExpect(jsonPath("$.pollRuns.candidateCount").value(1))
            .andExpect(jsonPath("$.pollRuns.candidateIds.length()").value(1))
            .andExpect(jsonPath("$.articleContents.candidateCount").value(2))
            .andExpect(jsonPath("$.articleContents.candidateIds.length()").value(2))
            .andExpect(jsonPath("$.feedEntries.candidateCount").value(2))
            .andExpect(jsonPath("$.feedEntries.candidateIds.length()").value(2))
            .andExpect(jsonPath("$.artifacts.candidateCount").value(3))
            .andExpect(jsonPath("$.artifacts.candidateIds.length()").value(2))
            .andExpect(jsonPath("$.artifacts.truncated").value(true))
            .andExpect(jsonPath("$.totalCandidates").value(13))
            .andExpect(jsonPath("$.totalAffected").value(0))
            .andExpect(jsonPath("$.failures").value(0))
            .andReturn();
        String dryRunJson = dryRunResult.getResponse().getContentAsString();
        assertThat(dryRunJson)
            .doesNotContain(user.email())
            .doesNotContain(artifactDirectory().toString())
            .doesNotContain(".epub")
            .doesNotContain("secret article body");
        JsonNode dryRunBody = objectMapper.readTree(dryRunJson);
        List<String> artifactCandidates = new java.util.ArrayList<>();
        dryRunBody.path("artifacts").path("candidateIds").forEach(node -> artifactCandidates.add(node.asText()));
        assertThat(artifactCandidates).containsExactly(
            artifactSent.batchId().toString(), artifactFailed.batchId().toString());
        List<String> entryCandidates = new java.util.ArrayList<>();
        dryRunBody.path("feedEntries").path("candidateIds").forEach(node -> entryCandidates.add(node.asText()));
        assertThat(entryCandidates)
            .containsExactlyInAnyOrder(entryA.toString(), entryF.toString());

        // dry-run 后数据库和文件均保持原样，且已写入 DRY_RUN 审计。
        assertThat(countExpiredTokens(old)).isEqualTo(3);
        assertThat(entryExists(entryA)).isTrue();
        assertThat(Files.exists(artifactSent.file())).isTrue();
        Map<String, Object> dryRunAudit = jdbcTemplate.queryForMap(
            "SELECT mode, trigger_type, actor_user_id, login_token_candidates, "
                + "login_token_affected, artifact_candidates, artifact_affected, failures "
                + "FROM app.cleanup_run");
        assertThat(dryRunAudit.get("mode")).isEqualTo("DRY_RUN");
        assertThat(dryRunAudit.get("trigger_type")).isEqualTo("MANUAL");
        assertThat(dryRunAudit.get("actor_user_id")).isEqualTo(user.userId());
        assertThat(dryRunAudit.get("login_token_candidates")).isEqualTo(3);
        assertThat(dryRunAudit.get("login_token_affected")).isEqualTo(0);
        assertThat(dryRunAudit.get("artifact_candidates")).isEqualTo(3);
        assertThat(dryRunAudit.get("artifact_affected")).isEqualTo(0);
        assertThat(dryRunAudit.get("failures")).isEqualTo(0);

        // apply 未显式确认时返回 409，不产生任何修改或审计。
        mockMvc.perform(post("/api/v1/operations/cleanup/apply")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.code").value("CLEANUP_CONFIRMATION_REQUIRED"));
        mockMvc.perform(post("/api/v1/operations/cleanup/apply")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmApply\":false}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.code").value("CLEANUP_CONFIRMATION_REQUIRED"));
        assertThat(countAuditRows()).isEqualTo(1);
        assertThat(countExpiredTokens(old)).isEqualTo(3);
        assertThat(entryExists(entryA)).isTrue();
        assertThat(Files.exists(artifactSent.file())).isTrue();

        MvcResult applyResult = mockMvc.perform(post("/api/v1/operations/cleanup/apply")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmApply\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.mode").value("APPLY"))
            .andExpect(jsonPath("$.triggerType").value("MANUAL"))
            .andExpect(jsonPath("$.loginTokens.candidateCount").value(3))
            .andExpect(jsonPath("$.loginTokens.affectedCount").value(2))
            .andExpect(jsonPath("$.sessions.candidateCount").value(2))
            .andExpect(jsonPath("$.sessions.affectedCount").value(2))
            .andExpect(jsonPath("$.pollRuns.candidateCount").value(1))
            .andExpect(jsonPath("$.pollRuns.affectedCount").value(1))
            .andExpect(jsonPath("$.articleContents.candidateCount").value(2))
            .andExpect(jsonPath("$.articleContents.affectedCount").value(2))
            .andExpect(jsonPath("$.feedEntries.candidateCount").value(2))
            .andExpect(jsonPath("$.feedEntries.affectedCount").value(2))
            .andExpect(jsonPath("$.artifacts.candidateCount").value(3))
            .andExpect(jsonPath("$.artifacts.candidateIds.length()").value(2))
            .andExpect(jsonPath("$.artifacts.truncated").value(true))
            .andExpect(jsonPath("$.artifacts.affectedCount").value(2))
            .andExpect(jsonPath("$.totalAffected").value(11))
            .andExpect(jsonPath("$.failures").value(0))
            .andReturn();
        assertThat(applyResult.getResponse().getContentAsString())
            .doesNotContain(user.email())
            .doesNotContain(artifactDirectory().toString())
            .doesNotContain(".epub")
            .doesNotContain("secret article body");

        // 批量上限导致剩余 1 个过期令牌、1 个 artifact 候选留待后续运行。
        assertThat(countExpiredTokens(old)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.login_token WHERE expires_at > ?",
            Integer.class,
            Timestamp.from(now))).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.user_session WHERE user_id = ?",
            Integer.class,
            user.userId())).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.poll_run", Integer.class)).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.poll_run WHERE finished_at IS NULL", Integer.class)).isEqualTo(1);

        // 条目 A/F 被删除，引用条目 B/C/D/E/G 保留。
        assertThat(entryExists(entryA)).isFalse();
        assertThat(entryExists(entryF)).isFalse();
        assertThat(entryExists(entryB)).isTrue();
        assertThat(entryExists(entryC)).isTrue();
        assertThat(entryExists(entryD)).isTrue();
        assertThat(entryExists(entryE)).isTrue();
        assertThat(entryExists(entryG)).isTrue();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.article_content WHERE feed_entry_id = ?",
            Integer.class,
            entryA)).isZero();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.article_image WHERE feed_entry_id = ?",
            Integer.class,
            entryA)).isZero();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.article_image WHERE feed_entry_id = ?",
            Integer.class,
            entryB)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.article_image WHERE feed_entry_id = ?",
            Integer.class,
            entryC)).isZero();
        // C 正文被清空载荷并标记保留期过期，feed_entry.content_hash 清空。
        Map<String, Object> contentC = jdbcTemplate.queryForMap(
            "SELECT status, sanitized_html, plain_text, last_error_code "
                + "FROM app.article_content WHERE feed_entry_id = ?",
            entryC);
        assertThat(contentC.get("status")).isEqualTo("UNAVAILABLE");
        assertThat(contentC.get("sanitized_html")).isNull();
        assertThat(contentC.get("plain_text")).isNull();
        assertThat(contentC.get("last_error_code")).isEqualTo("CONTENT_RETENTION_EXPIRED");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT content_hash FROM app.feed_entry WHERE id = ?",
            byte[].class,
            entryC)).isNull();
        // B（收藏）、D（UNCERTAIN 批次）、G（未到期）正文保持不变。
        assertThat(contentStatus(entryB)).isEqualTo("READY");
        assertThat(contentStatus(entryD)).isEqualTo("READY");
        assertThat(contentStatus(entryG)).isEqualTo("READY");

        // 终态批次 artifact 文件删除并清空位置、写入清理时间；受保护/超批量批次保持不变。
        assertArtifactPurged(artifactSent);
        assertArtifactPurged(artifactFailed);
        assertThat(Files.exists(artifactFailed.file())).isFalse();
        assertArtifactUntouched(artifactCancelled);
        assertArtifactUntouched(artifactUncertain);
        assertArtifactUntouched(artifactSending);
        assertArtifactUntouched(artifactReady);
        assertArtifactUntouched(artifactFresh);

        assertThat(countAuditRows()).isEqualTo(2);
        Map<String, Object> applyAudit = jdbcTemplate.queryForMap(
            "SELECT mode, trigger_type, actor_user_id, batch_size, login_token_candidates, "
                + "login_token_affected, session_candidates, session_affected, "
                + "poll_run_candidates, poll_run_affected, article_content_candidates, "
                + "article_content_affected, feed_entry_candidates, feed_entry_affected, "
                + "artifact_candidates, artifact_affected, failures "
                + "FROM app.cleanup_run WHERE mode = 'APPLY'");
        assertThat(applyAudit.get("trigger_type")).isEqualTo("MANUAL");
        assertThat(applyAudit.get("actor_user_id")).isEqualTo(user.userId());
        assertThat(applyAudit.get("batch_size")).isEqualTo(2);
        assertThat(applyAudit.get("login_token_candidates")).isEqualTo(3);
        assertThat(applyAudit.get("login_token_affected")).isEqualTo(2);
        assertThat(applyAudit.get("session_candidates")).isEqualTo(2);
        assertThat(applyAudit.get("session_affected")).isEqualTo(2);
        assertThat(applyAudit.get("poll_run_candidates")).isEqualTo(1);
        assertThat(applyAudit.get("poll_run_affected")).isEqualTo(1);
        assertThat(applyAudit.get("article_content_candidates")).isEqualTo(2);
        assertThat(applyAudit.get("article_content_affected")).isEqualTo(2);
        assertThat(applyAudit.get("feed_entry_candidates")).isEqualTo(2);
        assertThat(applyAudit.get("feed_entry_affected")).isEqualTo(2);
        assertThat(applyAudit.get("artifact_candidates")).isEqualTo(3);
        assertThat(applyAudit.get("artifact_affected")).isEqualTo(2);
        assertThat(applyAudit.get("failures")).isEqualTo(0);
    }

    @Test
    void scheduledDryRunNeverDeletesAndRecordsSystemAudit() {
        UserSession user = createUserWithSession("cleanup-scheduled");
        Instant now = Instant.now();
        Instant old = now.minus(Duration.ofDays(1000));
        UUID sourceId = insertSource();
        insertLoginToken(user.userId(), old);
        UUID entry = insertEntry(sourceId, "Scheduled", old, "hash-scheduled");
        insertContent(entry, "READY", old, "<p>scheduled body</p>", "scheduled body");
        ArtifactFile artifact = insertBatchWithArtifact(
            user.userId(), "SENT", old, old, old.minusSeconds(60));

        CleanupRunReport report = cleanupService.dryRunScheduled();

        assertThat(report.mode()).isEqualTo(CleanupMode.DRY_RUN);
        assertThat(report.triggerType()).isEqualTo(CleanupTrigger.SCHEDULED);
        assertThat(report.totalAffected()).isZero();
        assertThat(report.loginTokens().affectedCount()).isZero();
        assertThat(report.articleContents().affectedCount()).isZero();
        assertThat(report.feedEntries().affectedCount()).isZero();
        assertThat(report.artifacts().affectedCount()).isZero();
        assertThat(report.loginTokens().candidateCount()).isEqualTo(1);
        assertThat(report.articleContents().candidateCount()).isEqualTo(1);
        assertThat(report.feedEntries().candidateCount()).isEqualTo(1);
        assertThat(report.artifacts().candidateCount()).isEqualTo(1);

        // 周期触发只做 dry-run：令牌、正文、条目与 artifact 文件全部保留。
        assertThat(countExpiredTokens(old)).isEqualTo(1);
        assertThat(entryExists(entry)).isTrue();
        assertThat(contentStatus(entry)).isEqualTo("READY");
        assertArtifactUntouched(artifact);
        assertThat(Files.exists(artifact.file())).isTrue();
        Map<String, Object> audit = jdbcTemplate.queryForMap(
            "SELECT mode, trigger_type, actor_user_id, total_affected_dummy FROM ("
                + "SELECT mode, trigger_type, actor_user_id, "
                + "(login_token_affected + session_affected + poll_run_affected "
                + "+ article_content_affected + feed_entry_affected + artifact_affected) "
                + "AS total_affected_dummy FROM app.cleanup_run) t");
        assertThat(audit.get("mode")).isEqualTo("DRY_RUN");
        assertThat(audit.get("trigger_type")).isEqualTo("SCHEDULED");
        assertThat(audit.get("actor_user_id")).isNull();
        assertThat(audit.get("total_affected_dummy")).isEqualTo(0);
    }

    @Test
    void tempFileCleanupDryRunApplyProtectsUnrelatedFilesRespectsBatchLimitAndHidesPaths()
        throws Exception {
        UserSession user = createUserWithSession("cleanup-temp-files");
        String csrf = csrfTokenFor(user);
        Instant now = Instant.now();
        UUID batchId = UUID.randomUUID();
        Path batchDir = Files.createDirectory(artifactDirectory().resolve(batchId.toString()));
        Path markerDir = instanceMarkerPath().getParent();
        Files.createDirectories(markerDir);
        UUID tempSuffix = UUID.randomUUID();
        Path artifactOldest = batchDir.resolve(".tmp-oldest-" + tempSuffix + ".epub");
        Path artifactThird = batchDir.resolve(".tmp-third-" + tempSuffix + ".epub");
        Path artifactFresh = batchDir.resolve(".tmp-fresh-" + tempSuffix + ".epub");
        Path artifactRegular = batchDir.resolve("keep.epub");
        Path artifactNonMatching = batchDir.resolve(".tmp-unrelated.bin");
        Path artifactDirectory = batchDir.resolve(".tmp-directory.epub");
        Path markerOld = markerDir.resolve("instance-token-old-" + tempSuffix + ".tmp");
        Path markerFresh = markerDir.resolve("instance-token-fresh-" + tempSuffix + ".tmp");
        Path outside = artifactDirectory().getParent()
            .resolve("outside-temp-" + tempSuffix + ".epub");
        try {
            writeTemporaryFile(artifactOldest, now.minus(Duration.ofDays(4)));
            writeTemporaryFile(artifactThird, now.minus(Duration.ofDays(2)));
            writeTemporaryFile(artifactFresh, now);
            writeTemporaryFile(artifactRegular, now.minus(Duration.ofDays(5)));
            writeTemporaryFile(artifactNonMatching, now.minus(Duration.ofDays(5)));
            Files.createDirectory(artifactDirectory);
            writeTemporaryFile(outside, now.minus(Duration.ofDays(5)));
            Files.createSymbolicLink(batchDir.resolve(".tmp-symlink.epub"), outside);
            writeTemporaryFile(markerOld, now.minus(Duration.ofDays(3)));
            writeTemporaryFile(markerFresh, now);

            String dryRunJson = mockMvc.perform(post("/api/v1/operations/cleanup/dry-run")
                    .cookie(user.cookie())
                    .header(AuthController.CSRF_HEADER_NAME, csrf))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("DRY_RUN"))
                .andExpect(jsonPath("$.tempFiles.candidateCount").value(3))
                .andExpect(jsonPath("$.tempFiles.candidateIds.length()").value(2))
                .andExpect(jsonPath("$.tempFiles.truncated").value(true))
                .andExpect(jsonPath("$.tempFiles.affectedCount").value(0))
                .andExpect(jsonPath("$.totalCandidates").value(3))
                .andExpect(jsonPath("$.totalAffected").value(0))
                .andExpect(jsonPath("$.failures").value(0))
                .andReturn()
                .getResponse()
                .getContentAsString();
            assertThat(dryRunJson)
                .doesNotContain(artifactDirectory().toString())
                .doesNotContain(markerDir.toString())
                .doesNotContain(batchId.toString())
                .doesNotContain(".tmp-")
                .doesNotContain("instance-token-");
            assertThat(List.of(
                artifactOldest, artifactThird, artifactFresh, artifactRegular,
                artifactNonMatching, markerOld, markerFresh, outside))
                .allMatch(Files::exists);
            assertThat(Files.isDirectory(artifactDirectory)).isTrue();
            Map<String, Object> dryRunAudit = jdbcTemplate.queryForMap(
                "SELECT temp_file_candidates, temp_file_affected FROM app.cleanup_run "
                    + "WHERE mode = 'DRY_RUN'");
            assertThat(dryRunAudit.get("temp_file_candidates")).isEqualTo(3);
            assertThat(dryRunAudit.get("temp_file_affected")).isEqualTo(0);

            // batch-size=2 按修改时间升序处理最早的 2 个；响应与审计不泄露路径或文件名。
            String applyJson = mockMvc.perform(post("/api/v1/operations/cleanup/apply")
                    .cookie(user.cookie())
                    .header(AuthController.CSRF_HEADER_NAME, csrf)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"confirmApply\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("APPLY"))
                .andExpect(jsonPath("$.tempFiles.candidateCount").value(3))
                .andExpect(jsonPath("$.tempFiles.candidateIds.length()").value(2))
                .andExpect(jsonPath("$.tempFiles.truncated").value(true))
                .andExpect(jsonPath("$.tempFiles.affectedCount").value(2))
                .andExpect(jsonPath("$.totalAffected").value(2))
                .andExpect(jsonPath("$.failures").value(0))
                .andReturn()
                .getResponse()
                .getContentAsString();
            assertThat(applyJson)
                .doesNotContain(artifactDirectory().toString())
                .doesNotContain(markerDir.toString())
                .doesNotContain(batchId.toString())
                .doesNotContain(".tmp-")
                .doesNotContain("instance-token-");
            assertThat(Files.exists(artifactOldest)).isFalse();
            assertThat(Files.exists(markerOld)).isFalse();
            assertThat(Files.exists(artifactThird)).isTrue();
            assertThat(Files.exists(artifactFresh)).isTrue();
            assertThat(Files.exists(artifactRegular)).isTrue();
            assertThat(Files.exists(artifactNonMatching)).isTrue();
            assertThat(Files.exists(markerFresh)).isTrue();
            assertThat(Files.isDirectory(artifactDirectory)).isTrue();
            assertThat(Files.exists(outside)).isTrue();
            Map<String, Object> applyAudit = jdbcTemplate.queryForMap(
                "SELECT temp_file_candidates, temp_file_affected FROM app.cleanup_run "
                    + "WHERE mode = 'APPLY'");
            assertThat(applyAudit.get("temp_file_candidates")).isEqualTo(3);
            assertThat(applyAudit.get("temp_file_affected")).isEqualTo(2);

            mockMvc.perform(post("/api/v1/operations/cleanup/apply")
                    .cookie(user.cookie())
                    .header(AuthController.CSRF_HEADER_NAME, csrf)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"confirmApply\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tempFiles.candidateCount").value(1))
                .andExpect(jsonPath("$.tempFiles.affectedCount").value(1))
                .andExpect(jsonPath("$.failures").value(0));
            assertThat(Files.exists(artifactThird)).isFalse();
            assertThat(Files.exists(artifactFresh)).isTrue();
            assertThat(Files.exists(outside)).isTrue();
        } finally {
            deleteRecursively(batchDir);
            Files.deleteIfExists(outside);
            Files.deleteIfExists(markerOld);
            Files.deleteIfExists(markerFresh);
        }
    }

    private static void writeTemporaryFile(Path file, Instant modifiedAt) throws Exception {
        Files.writeString(file, "temporary-frame");
        Files.setLastModifiedTime(file, FileTime.from(modifiedAt));
    }

    private static void deleteRecursively(Path path) throws Exception {
        if (!Files.exists(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        if (Files.isDirectory(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            try (var children = Files.list(path)) {
                for (Path child : children.toList()) {
                    deleteRecursively(child);
                }
            }
        }
        Files.deleteIfExists(path);
    }

    private void assertArtifactPurged(ArtifactFile artifact) {
        Map<String, Object> row = jdbcTemplate.queryForMap(
            "SELECT artifact_location, artifact_purged_at FROM app.delivery_batch WHERE id = ?",
            artifact.batchId());
        assertThat(row.get("artifact_location")).isNull();
        assertThat(row.get("artifact_purged_at")).isNotNull();
        assertThat(Files.exists(artifact.file())).isFalse();
    }

    private void assertArtifactUntouched(ArtifactFile artifact) {
        Map<String, Object> row = jdbcTemplate.queryForMap(
            "SELECT artifact_location, artifact_purged_at FROM app.delivery_batch WHERE id = ?",
            artifact.batchId());
        assertThat(row.get("artifact_location")).isEqualTo(artifact.location());
        assertThat(row.get("artifact_purged_at")).isNull();
        assertThat(Files.exists(artifact.file())).isTrue();
    }

    private int countAuditRows() {
        Integer count = jdbcTemplate.queryForObject("SELECT count(*) FROM app.cleanup_run", Integer.class);
        return count == null ? 0 : count;
    }

    private boolean entryExists(UUID entryId) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.feed_entry WHERE id = ?", Integer.class, entryId);
        return count != null && count == 1;
    }

    private String contentStatus(UUID entryId) {
        return jdbcTemplate.queryForObject(
            "SELECT status FROM app.article_content WHERE feed_entry_id = ?",
            String.class,
            entryId);
    }

    private int countExpiredTokens(Instant before) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.login_token WHERE expires_at < ?",
            Integer.class,
            Timestamp.from(before.plusSeconds(60)));
        return count == null ? 0 : count;
    }

    private UUID insertLoginToken(UUID userId, Instant expiresAt) {
        UUID tokenId = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.login_token ("
                + "id, user_id, token_hash, expires_at, consumed_at, created_at, "
                + "request_ip_hash, delivery_status) "
                + "VALUES (?, ?, ?, ?, NULL, ?, NULL, 'ACCEPTED')",
            tokenId,
            userId,
            randomBytes(),
            Timestamp.from(expiresAt),
            Timestamp.from(expiresAt.minusSeconds(900)));
        return tokenId;
    }

    private void insertSession(UUID userId, Instant expiresAt, Instant revokedAt) {
        jdbcTemplate.update(
            "INSERT INTO app.user_session ("
                + "id, user_id, session_hash, created_at, expires_at, last_seen_at, revoked_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)",
            UUID.randomUUID(),
            userId,
            randomBytes(),
            Timestamp.from(Instant.now().minus(Duration.ofDays(1000))),
            Timestamp.from(expiresAt),
            Timestamp.from(Instant.now().minus(Duration.ofDays(1000))),
            revokedAt == null ? null : Timestamp.from(revokedAt));
    }

    private UUID insertSource() {
        UUID sourceId = UUID.randomUUID();
        Instant now = Instant.now();
        jdbcTemplate.update(
            "INSERT INTO app.feed_source ("
                + "id, feed_url, site_url, title, description, language, status, poll_status, "
                + "failure_count, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, 'zh', 'ACTIVE', 'IDLE', 0, ?, ?)",
            sourceId,
            "https://cleanup.example.test/" + sourceId,
            "https://cleanup.example.test/",
            "Cleanup Source",
            "Cleanup Source 描述",
            Timestamp.from(now),
            Timestamp.from(now));
        return sourceId;
    }

    private UUID insertEntry(UUID sourceId, String title, Instant firstSeenAt, String contentHash) {
        UUID entryId = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.feed_entry ("
                + "id, feed_source_id, dedupe_key, external_id, canonical_url, title, author, "
                + "summary, published_at, first_seen_at, last_seen_at, content_hash) "
                + "VALUES (?, ?, ?, ?, ?, ?, '清理作者', '清理摘要', ?, ?, ?, ?)",
            entryId,
            sourceId,
            "cleanup:" + entryId,
            "ext-" + entryId,
            "https://cleanup.example.test/" + entryId,
            title,
            Timestamp.from(firstSeenAt),
            Timestamp.from(firstSeenAt),
            Timestamp.from(firstSeenAt),
            sha256(contentHash));
        return entryId;
    }

    private void insertContent(
        UUID entryId, String status, Instant updatedAt, String html, String plainText) {
        jdbcTemplate.update(
            "INSERT INTO app.article_content ("
                + "feed_entry_id, status, sanitized_html, plain_text, extractor_name, "
                + "processor_version, fetched_at, attempt_count, next_attempt_at, "
                + "last_error_code, lease_owner, lease_until, updated_at) "
                + "VALUES (?, ?, ?, ?, 'test', 'v1', ?, 1, NULL, NULL, NULL, NULL, ?)",
            entryId,
            status,
            html,
            plainText,
            "READY".equals(status) ? Timestamp.from(updatedAt) : null,
            Timestamp.from(updatedAt));
    }

    private void insertArticleImage(UUID entryId) {
        byte[] payload = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        String hash = java.util.HexFormat.of().formatHex(sha256(payload));
        jdbcTemplate.update(
            "INSERT INTO app.article_image ("
                + "feed_entry_id, image_ordinal, source_url, content_hash, media_type, "
                + "width, height, size_bytes, payload, created_at) "
                + "VALUES (?, 0, ?, ?, 'image/png', 1, 1, ?, ?, now())",
            entryId,
            "https://cleanup.example/image-" + entryId + ".png",
            hash,
            payload.length,
            payload);
    }

    private static byte[] sha256(byte[] value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private void insertPollRun(
        UUID sourceId, Instant startedAt, Instant finishedAt, String status) {
        jdbcTemplate.update(
            "INSERT INTO app.poll_run ("
                + "id, feed_source_id, started_at, finished_at, status, http_status, "
                + "entries_seen, entries_inserted, duration_ms) "
                + "VALUES (?, ?, ?, ?, ?, 200, 1, 1, 100)",
            UUID.randomUUID(),
            sourceId,
            Timestamp.from(startedAt),
            finishedAt == null ? null : Timestamp.from(finishedAt),
            status);
    }

    private ArtifactFile insertBatchWithArtifact(
        UUID userId,
        String status,
        Instant sentAt,
        Instant readyAt,
        Instant createdAt) {
        UUID batchId = UUID.randomUUID();
        String filename = batchId + "-artifact.epub";
        String location = batchId + "/" + filename;
        Path file = artifactDirectory().resolve(batchId.toString()).resolve(filename);
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, new byte[] {1, 2, 3, 4});
        } catch (java.io.IOException exception) {
            throw new java.io.UncheckedIOException(exception);
        }
        Instant windowEnd = createdAt;
        jdbcTemplate.update(
            "INSERT INTO app.delivery_batch ("
                + "id, user_id, trigger_type, trigger_request_id, window_start, window_end, "
                + "timezone, plan_version, status, created_at, ready_at, sent_at, "
                + "artifact_location, epub_filename, epub_sha256, epub_size_bytes, "
                + "epub_generator_version, epub_template_version) "
                + "VALUES (?, ?, 'MANUAL', ?, ?, ?, 'UTC', 1, ?, ?, ?, ?, ?, ?, ?, 4, 'test', 'v1')",
            batchId,
            userId,
            UUID.randomUUID(),
            Timestamp.from(windowEnd.minusSeconds(3600)),
            Timestamp.from(windowEnd),
            status,
            Timestamp.from(createdAt),
            readyAt == null ? null : Timestamp.from(readyAt),
            sentAt == null ? null : Timestamp.from(sentAt),
            location,
            filename,
            sha256("epub-" + batchId));
        return new ArtifactFile(batchId, location, file);
    }

    private void insertBatchItem(UUID batchId, UUID entryId, int ordinal) {
        jdbcTemplate.update(
            "INSERT INTO app.delivery_batch_item ("
                + "batch_id, feed_entry_id, ordinal, title_snapshot, author_snapshot, "
                + "source_title_snapshot, url_snapshot, published_at_snapshot, "
                + "sanitized_content_snapshot, content_source) "
                + "VALUES (?, ?, ?, 'Snapshot Title', '作者', 'Source', "
                + "'https://cleanup.example.test/item', now(), '<p>snapshot</p>', 'FULL_TEXT')",
            batchId,
            entryId,
            ordinal);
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
