package com.openkindlerss.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.adobe.epubcheck.api.EpubCheck;
import com.adobe.epubcheck.api.Report;
import com.adobe.epubcheck.util.WriterReportImpl;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.openkindlerss.delivery.adapter.web.DeliveryController;
import com.openkindlerss.delivery.application.DeliveryBatchBuildService;
import com.openkindlerss.delivery.application.DeliveryBatchService;
import com.openkindlerss.delivery.application.DeliveryBatchStore;
import com.openkindlerss.delivery.domain.DeliveryBatch;
import com.openkindlerss.delivery.domain.DeliveryBatchStatus;
import com.openkindlerss.epub.adapter.DefaultEpubGenerator;
import com.openkindlerss.identity.adapter.web.AuthController;
import com.openkindlerss.mail.application.MailSender;
import com.openkindlerss.support.PostgresIntegrationTest;
import jakarta.servlet.http.Cookie;

import java.io.ByteArrayInputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 阶段 5.3 EPUB 3 构建、artifact 持久化、受保护下载、目录列安全与失败路径集成测试
 * （真实嵌入式 PostgreSQL 17.12.0 + MockMvc，不访问外网、不发送真实邮件）。
 */
@SpringBootTest
@AutoConfigureMockMvc
class DeliveryEpubIntegrationTest extends PostgresIntegrationTest {

    private static final String PREVIEW_AT = "2026-06-15T11:00:00Z";
    private static final Instant BUILD_TIME = Instant.parse("2026-12-21T12:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private DeliveryBatchService batchService;

    @Autowired
    private DeliveryBatchBuildService buildService;

    @Autowired
    private DeliveryBatchStore batchStore;

    @MockitoBean
    private MailSender mailSender;

    @TempDir
    Path tempDir;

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
    void buildsDownloadableEpubWithOwnershipHeaderChecksAndRealEpubCheck() throws Exception {
        UserSession alice = createUserWithSession("epub-alice");
        UserSession bob = createUserWithSession("epub-bob");
        String aliceCsrf = csrfTokenFor(alice);
        String bobCsrf = csrfTokenFor(bob);
        putPlan(alice, aliceCsrf,
            "{\"enabled\":true,\"kindleEmail\":\"alice@kindle.example\","
                + "\"timezone\":\"America/New_York\",\"localTime\":\"08:00\"}")
            .andExpect(status().isOk());
        putPlan(bob, bobCsrf,
            "{\"enabled\":true,\"kindleEmail\":\"bob@kindle.example\","
                + "\"timezone\":\"America/New_York\",\"localTime\":\"08:00\"}")
            .andExpect(status().isOk());

        UUID source = insertSource("EPUB Source");
        subscribe(alice.userId(), source, true);
        UUID fullTextEntry = insertEntry(
            source,
            "中文标题 <测试>",
            "作者甲",
            "摘要回退文本",
            "https://example.test/full?x=1&y=2",
            "2026-06-15T10:00:00Z");
        insertContent(
            fullTextEntry,
            "READY",
            "<h2 onclick=\"evil()\">小节</h2><p style=\"color:red\">正文 "
                + "<a href=\"https://example.test/link\" onmouseover=\"evil()\">链接</a>"
                + "<a href=\"javascript:alert(1)\">坏链接</a>"
                + "<img src=\"https://remote.test/x.png\" alt=\"远程图\"/>"
                + "<iframe src=\"https://evil.test/\">嵌入</iframe>"
                + "<strong>加粗</strong></p>",
            "正文");
        UUID summaryEntry = insertEntry(
            source,
            "待回退标题",
            null,
            "只含摘要的正文",
            null,
            "2026-06-15T09:00:00Z");
        insertContent(summaryEntry, "UNAVAILABLE", "<p>不应读取</p>", "不应读取");

        UUID batchId = createManualBatch(alice, aliceCsrf, UUID.randomUUID().toString());
        // 模拟历史快照中标题为空的情况，生成器必须回退为“无标题”而不是输出空白标题。
        jdbcTemplate.update(
            "UPDATE app.delivery_batch_item SET title_snapshot = '' "
                + "WHERE batch_id = ? AND feed_entry_id = ?",
            batchId,
            summaryEntry);
        mockMvc.perform(get("/api/v1/delivery/batches/" + batchId).cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.batch.status").value("PLANNED"))
            .andExpect(jsonPath("$.batch.epubFilename").value(nullValue()))
            .andExpect(jsonPath("$.batch.epubSizeBytes").value(nullValue()))
            .andExpect(jsonPath("$.batch.epubGeneratorVersion").value(nullValue()))
            .andExpect(jsonPath("$.batch.epubTemplateVersion").value(nullValue()));

        // 未登录 401；他人的 PLANNED 批次 404；自己的未就绪批次 409。
        mockMvc.perform(get("/api/v1/delivery/batches/" + batchId + "/download"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));
        mockMvc.perform(get("/api/v1/delivery/batches/" + batchId + "/download")
                .cookie(bob.cookie()))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_BATCH_NOT_FOUND"));
        mockMvc.perform(get("/api/v1/delivery/batches/" + batchId + "/download")
                .cookie(alice.cookie()))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_EPUB_NOT_READY"));
        assertThat(jdbcTemplate.queryForObject(
            "SELECT artifact_location FROM app.delivery_batch WHERE id = ?",
            String.class,
            batchId)).isNull();

        DeliveryBatch ready = buildService.buildNext("integration-owner-1", BUILD_TIME)
            .orElseThrow();
        assertThat(ready.id()).isEqualTo(batchId);
        assertThat(ready.status()).isEqualTo(DeliveryBatchStatus.READY);
        assertThat(ready.readyAt()).isEqualTo(BUILD_TIME);
        assertThat(ready.buildStartedAt()).isEqualTo(BUILD_TIME);
        assertThat(ready.epubFilename())
            .startsWith("open-kindle-rss-2026-06-14-")
            .endsWith(".epub");
        assertThat(ready.epubSha256()).hasSize(32);
        assertThat(ready.epubSizeBytes()).isPositive();
        assertThat(ready.epubGeneratorVersion()).isEqualTo(DefaultEpubGenerator.GENERATOR_VERSION);
        assertThat(ready.epubTemplateVersion()).isEqualTo(DefaultEpubGenerator.TEMPLATE_VERSION);
        assertThat(ready.artifactLocation()).isNotBlank();
        assertThat(ready.leaseOwner()).isNull();
        assertThat(ready.leaseUntil()).isNull();
        assertThat(buildService.buildNext("integration-owner-1", BUILD_TIME.plusSeconds(1)))
            .isEmpty();

        // API 详情返回 EPUB 元数据但不暴露内部 artifact 路径。
        MvcResult detailResult = mockMvc.perform(
                get("/api/v1/delivery/batches/" + batchId).cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.batch.status").value("READY"))
            .andExpect(jsonPath("$.batch.epubFilename").value(ready.epubFilename()))
            .andExpect(jsonPath("$.batch.epubSha256")
                .value(java.util.HexFormat.of().formatHex(ready.epubSha256())))
            .andExpect(jsonPath("$.batch.epubSizeBytes").value(ready.epubSizeBytes()))
            .andExpect(jsonPath("$.batch.epubGeneratorVersion")
                .value(DefaultEpubGenerator.GENERATOR_VERSION))
            .andExpect(jsonPath("$.batch.epubTemplateVersion")
                .value(DefaultEpubGenerator.TEMPLATE_VERSION))
            .andReturn();
        assertThat(detailResult.getResponse().getContentAsString())
            .doesNotContain("artifactLocation")
            .doesNotContain(ready.artifactLocation());

        MvcResult download = mockMvc.perform(
                get("/api/v1/delivery/batches/" + batchId + "/download")
                    .cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/epub+zip"))
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "private, no-store"))
            .andExpect(header().string(HttpHeaders.CONTENT_LENGTH,
                String.valueOf(ready.epubSizeBytes())))
            .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                org.hamcrest.Matchers.allOf(
                    org.hamcrest.Matchers.startsWith("attachment; filename=\""),
                    org.hamcrest.Matchers.containsString(
                        "filename*=UTF-8''" + ready.epubFilename()))))
            .andReturn();
        byte[] bytes = download.getResponse().getContentAsByteArray();
        assertThat(bytes).hasSize(ready.epubSizeBytes().intValue());
        assertThat(MessageDigest.isEqual(sha256Bytes(bytes), ready.epubSha256())).isTrue();

        Map<String, ZipEntry> zipEntries = readZipEntryMetadata(bytes);
        assertThat(zipEntries.keySet()).containsExactly(
            "mimetype",
            "META-INF/container.xml",
            "EPUB/package.opf",
            "EPUB/nav.xhtml",
            "EPUB/styles/book.css",
            "EPUB/images/cover.png",
            "EPUB/text/cover.xhtml",
            "EPUB/text/chapter-0001.xhtml",
            "EPUB/text/chapter-0002.xhtml");
        ZipEntry mimetype = zipEntries.get("mimetype");
        assertThat(mimetype.getMethod()).isEqualTo(ZipEntry.STORED);
        assertThat(mimetype.getExtra()).isNullOrEmpty();

        Map<String, byte[]> contents = readZip(bytes);
        assertThat(new String(contents.get("mimetype"), StandardCharsets.US_ASCII))
            .isEqualTo("application/epub+zip");
        Map<String, String> chapters = new LinkedHashMap<>();
        for (String name : contents.keySet()) {
            if (name.startsWith("EPUB/text/chapter-")) {
                chapters.put(name, new String(contents.get(name), StandardCharsets.UTF_8));
            }
        }
        assertThat(chapters).hasSize(2);
        String combined = String.join("\n", chapters.values());
        assertThat(combined)
            .contains("中文标题 &lt;测试&gt;")
            .contains("来源：EPUB Source")
            .contains("作者：作者甲")
            .contains("[图片：远程图]")
            .contains("摘要（正文未取得）")
            .contains("无标题")
            .doesNotContain("evil()")
            .doesNotContain("javascript:")
            .doesNotContain("iframe")
            .doesNotContain("remote.test/x.png")
            .doesNotContain("不应读取");

        // 对实际通过 HTTP 下载的产物再次运行固定版本 EPUBCheck。
        Path epubFile = tempDir.resolve(ready.epubFilename());
        Files.write(epubFile, bytes);
        StringWriter checkOutput = new StringWriter();
        Report report = new WriterReportImpl(new PrintWriter(checkOutput));
        int checkResult = new EpubCheck(epubFile.toFile(), report).doValidate();
        assertThat(report.getFatalErrorCount())
            .as("EPUBCheck fatal errors:%n%s", checkOutput)
            .isZero();
        assertThat(report.getErrorCount())
            .as("EPUBCheck errors:%n%s", checkOutput)
            .isZero();
        assertThat(report.getWarningCount())
            .as("EPUBCheck warnings:%n%s", checkOutput)
            .isZero();
        assertThat(checkResult & 0b111)
            .as("EPUBCheck result %s output:%n%s", checkResult, checkOutput)
            .isZero();

        verifyNoInteractions(mailSender);
    }

    @Test
    void downloadRejectsTamperedMissingAndMetadataIncompleteArtifacts() throws Exception {
        UserSession alice = createUserWithSession("epub-corrupt");
        String csrf = csrfTokenFor(alice);
        putPlan(alice, csrf,
            "{\"enabled\":true,\"kindleEmail\":\"alice@kindle.example\","
                + "\"timezone\":\"America/New_York\",\"localTime\":\"08:00\"}")
            .andExpect(status().isOk());
        UUID source = insertSource("Corrupt Source");
        subscribe(alice.userId(), source, true);
        UUID entry = insertEntry(
            source, "Entry", null, "Summary", "https://example.test/e",
            "2026-06-15T10:00:00Z");
        insertContent(entry, "READY", "<p>Body</p>", "Body");
        UUID batchId = createManualBatch(alice, csrf, UUID.randomUUID().toString());

        DeliveryBatch ready = buildService.buildNext("integration-owner-2", BUILD_TIME)
            .orElseThrow();
        Path artifact = artifactDirectory().resolve(ready.artifactLocation());
        assertThat(Files.isRegularFile(artifact)).isTrue();

        // 字节被替换但大小可能不同/哈希不符时返回 410，不泄露内部路径。
        Files.write(artifact, "tampered".getBytes(StandardCharsets.UTF_8));
        MvcResult tampered = mockMvc.perform(
                get("/api/v1/delivery/batches/" + batchId + "/download")
                    .cookie(alice.cookie()))
            .andExpect(status().isGone())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_EPUB_UNAVAILABLE"))
            .andReturn();
        assertThat(tampered.getResponse().getContentAsString())
            .doesNotContain(ready.artifactLocation())
            .doesNotContain(artifactDirectory().toString());

        // 同大小但内容不同也必须被 SHA-256 校验拒绝。
        byte[] sameSize = new byte[ready.epubSizeBytes().intValue()];
        Files.write(artifact, sameSize);
        mockMvc.perform(get("/api/v1/delivery/batches/" + batchId + "/download")
                .cookie(alice.cookie()))
            .andExpect(status().isGone())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_EPUB_UNAVAILABLE"));

        Files.delete(artifact);
        mockMvc.perform(get("/api/v1/delivery/batches/" + batchId + "/download")
                .cookie(alice.cookie()))
            .andExpect(status().isGone())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_EPUB_UNAVAILABLE"));

        // 状态不属于 PLANNED/BUILDING 但未写入完整 EPUB 元数据时仍为 409。
        jdbcTemplate.update(
            "UPDATE app.delivery_batch SET status = 'FAILED', epub_filename = NULL, "
                + "epub_sha256 = NULL, epub_size_bytes = NULL, epub_generator_version = NULL, "
                + "epub_template_version = NULL, artifact_location = NULL WHERE id = ?",
            batchId);
        mockMvc.perform(get("/api/v1/delivery/batches/" + batchId + "/download")
                .cookie(alice.cookie()))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_EPUB_NOT_READY"));

        verifyNoInteractions(mailSender);
    }

    @Test
    void emptySnapshotBuildFailsWithStableCodeAndLeavesNoArtifactOrEpubMetadata() throws Exception {
        UserSession alice = createUserWithSession("epub-empty");
        String csrf = csrfTokenFor(alice);
        putPlan(alice, csrf,
            "{\"enabled\":true,\"kindleEmail\":\"alice@kindle.example\","
                + "\"timezone\":\"America/New_York\",\"localTime\":\"08:00\"}")
            .andExpect(status().isOk());
        UUID source = insertSource("Empty Snapshot Source");
        subscribe(alice.userId(), source, true);
        UUID entry = insertEntry(
            source, "Entry", null, "Summary", null, "2026-06-15T10:00:00Z");
        UUID batchId = createManualBatch(alice, csrf, UUID.randomUUID().toString());
        // 模拟损坏/缺失快照：删除批次条目，构建器必须失败而非生成空的“可发送”EPUB。
        jdbcTemplate.update("DELETE FROM app.delivery_batch_item WHERE batch_id = ?", batchId);

        DeliveryBatch failed = buildService.buildNext("integration-owner-3", BUILD_TIME)
            .orElseThrow();
        assertThat(failed.id()).isEqualTo(batchId);
        assertThat(failed.status()).isEqualTo(DeliveryBatchStatus.FAILED);
        assertThat(failed.lastErrorCode()).isEqualTo("EPUB_EMPTY_BATCH");
        assertThat(failed.epubFilename()).isNull();
        assertThat(failed.epubSha256()).isNull();
        assertThat(failed.epubSizeBytes()).isNull();
        assertThat(failed.epubGeneratorVersion()).isNull();
        assertThat(failed.epubTemplateVersion()).isNull();
        assertThat(failed.artifactLocation()).isNull();
        assertThat(failed.readyAt()).isNull();
        assertThat(failed.leaseOwner()).isNull();
        assertThat(failed.leaseUntil()).isNull();
        assertThat(batchStore.findOwned(batchId, alice.userId())).isPresent();
        assertThat(Files.exists(artifactDirectory().resolve(batchId.toString()))).isFalse();
        assertThat(buildService.buildNext("integration-owner-3", BUILD_TIME.plusSeconds(1)))
            .isEmpty();

        mockMvc.perform(get("/api/v1/delivery/batches/" + batchId + "/download")
                .cookie(alice.cookie()))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_EPUB_NOT_READY"));
        verifyNoInteractions(mailSender);
    }

    private ResultActions putPlan(UserSession user, String csrf, String body) throws Exception {
        return mockMvc.perform(put("/api/v1/delivery-plan")
            .cookie(user.cookie())
            .header(AuthController.CSRF_HEADER_NAME, csrf)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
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

    private UUID subscribe(UUID userId, UUID sourceId, boolean enabled) {
        UUID subscriptionId = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.subscription "
                + "(id, user_id, feed_source_id, enabled, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, now(), now())",
            subscriptionId,
            userId,
            sourceId,
            enabled);
        return subscriptionId;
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
            publishedAt == null ? null : Timestamp.from(Instant.parse(publishedAt)),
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

    private static Map<String, ZipEntry> readZipEntryMetadata(byte[] bytes) throws Exception {
        Map<String, ZipEntry> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(
            new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                ZipEntry copy = new ZipEntry(entry.getName());
                copy.setMethod(entry.getMethod());
                copy.setExtra(entry.getExtra());
                entries.put(entry.getName(), copy);
                zip.closeEntry();
            }
        }
        return entries;
    }

    private static Map<String, byte[]> readZip(byte[] bytes) throws Exception {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(
            new ByteArrayInputStream(bytes), StandardCharsets.US_ASCII)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                entries.put(entry.getName(), zip.readAllBytes());
                zip.closeEntry();
            }
        }
        return entries;
    }

    private static byte[] sha256(String value) {
        return sha256Bytes(value.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] sha256Bytes(byte[] value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private record UserSession(UUID userId, String email, Cookie cookie) {
    }
}
