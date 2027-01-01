package com.openkindlerss.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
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
import com.openkindlerss.delivery.application.DeliveryBatchService;
import com.openkindlerss.delivery.application.DeliveryBatchStore;
import com.openkindlerss.delivery.application.DeliveryPlanService;
import com.openkindlerss.delivery.application.DeliveryPreviewService;
import com.openkindlerss.delivery.domain.DeliveryBatch;
import com.openkindlerss.delivery.domain.DeliveryBatchStatus;
import com.openkindlerss.identity.adapter.web.AuthController;
import com.openkindlerss.mail.application.MailSender;
import com.openkindlerss.support.PostgresIntegrationTest;
import jakarta.servlet.http.Cookie;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 阶段 5.2 批次登记、不可变条目快照、手动幂等、自动唯一键、租约与状态机、列表/详情/取消及
 * 用户隔离集成测试（真实嵌入式 PostgreSQL 17.12.0 + MockMvc，不访问外网、不发送真实邮件）。
 */
@SpringBootTest
@AutoConfigureMockMvc
class DeliveryBatchIntegrationTest extends PostgresIntegrationTest {

    private static final Instant WINDOW_START = Instant.parse("2026-06-14T12:00:00Z");
    private static final Instant WINDOW_END = Instant.parse("2026-06-15T12:00:00Z");
    private static final String PREVIEW_AT = "2026-06-15T11:00:00Z";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private DeliveryPlanService planService;

    @Autowired
    private DeliveryPreviewService previewService;

    @Autowired
    private DeliveryBatchService batchService;

    @Autowired
    private DeliveryBatchBuildService buildService;

    @Autowired
    private DeliveryBatchStore batchStore;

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
    void manualBatchValidatesInputStoresImmutableSnapshotAndIsIdempotent() throws Exception {
        UserSession alice = createUserWithSession("alice-batch");
        UserSession bob = createUserWithSession("bob-batch");
        String aliceCsrf = csrfTokenFor(alice);
        String bobCsrf = csrfTokenFor(bob);

        // 未认证访问统一 401。
        mockMvc.perform(get("/api/v1/delivery/batches"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));
        mockMvc.perform(post("/api/v1/delivery/batches")
                .header(DeliveryController.IDEMPOTENCY_KEY_HEADER, UUID.randomUUID().toString()))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));
        mockMvc.perform(get("/api/v1/delivery/batches/" + UUID.randomUUID()))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));
        mockMvc.perform(post("/api/v1/delivery/batches/" + UUID.randomUUID() + "/cancel"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));

        // 写端点必须携带 CSRF 令牌。
        mockMvc.perform(post("/api/v1/delivery/batches")
                .cookie(alice.cookie())
                .header(DeliveryController.IDEMPOTENCY_KEY_HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"at\":\"" + PREVIEW_AT + "\"}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));
        mockMvc.perform(post("/api/v1/delivery/batches/" + UUID.randomUUID() + "/cancel")
                .cookie(alice.cookie()))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));

        // 没有计划时返回 404；幂等键缺失/非法和时间非法在计划校验后仍先做幂等键校验。
        mockMvc.perform(post("/api/v1/delivery/batches")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                .header(DeliveryController.IDEMPOTENCY_KEY_HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"at\":\"" + PREVIEW_AT + "\"}"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_PLAN_NOT_FOUND"));

        putPlan(alice, aliceCsrf,
            "{\"enabled\":true,\"kindleEmail\":\"alice@kindle.example\","
                + "\"timezone\":\"America/New_York\",\"localTime\":\"08:00\"}")
            .andExpect(status().isOk());
        putPlan(bob, bobCsrf,
            "{\"enabled\":true,\"kindleEmail\":\"bob@kindle.example\","
                + "\"timezone\":\"America/New_York\",\"localTime\":\"08:00\"}")
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/delivery/batches")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"at\":\"" + PREVIEW_AT + "\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_IDEMPOTENCY_KEY"));
        mockMvc.perform(post("/api/v1/delivery/batches")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                .header(DeliveryController.IDEMPOTENCY_KEY_HEADER, "not-a-uuid")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"at\":\"" + PREVIEW_AT + "\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_IDEMPOTENCY_KEY"));
        mockMvc.perform(post("/api/v1/delivery/batches")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                .header(DeliveryController.IDEMPOTENCY_KEY_HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"at\":\" \"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_BATCH_TIME"));
        mockMvc.perform(post("/api/v1/delivery/batches")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                .header(DeliveryController.IDEMPOTENCY_KEY_HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"at\":\"2026-06-15T11:00:00\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_BATCH_TIME"));
        mockMvc.perform(post("/api/v1/delivery/batches")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                .header(DeliveryController.IDEMPOTENCY_KEY_HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
        assertThat(batchCount()).isZero();

        UUID sourceA = insertSource("Source A");
        UUID sourceDisabled = insertSource("Disabled Source");
        UUID sourceBob = insertSource("Bob Source");
        UUID subA = subscribe(alice.userId(), sourceA, true);
        subscribe(alice.userId(), sourceDisabled, false);
        subscribe(bob.userId(), sourceBob, true);

        createRule(alice, aliceCsrf, "{\"name\":\"排除广告\",\"field\":\"TITLE\","
            + "\"operator\":\"CONTAINS\",\"value\":\"广告\"}");
        createRule(alice, aliceCsrf, "{\"name\":\"禁用规则\",\"field\":\"TITLE\","
            + "\"operator\":\"CONTAINS\",\"value\":\"Newest\",\"enabled\":false}");
        createRule(alice, aliceCsrf, "{\"subscriptionId\":\"" + subA + "\","
            + "\"name\":\"作用域规则\",\"field\":\"TITLE\","
            + "\"operator\":\"EQUALS\",\"value\":\"scoped rule hit\"}");

        UUID eNewest = insertEntry(
            sourceA, "Newest", "Ann", "Loaded summary", "https://example.test/newest",
            "2026-06-15T10:00:00Z", "2026-06-15T10:00:00Z");
        insertContent(eNewest, "READY", "<p>Beta</p>", "Beta");
        jdbcTemplate.update(
            "INSERT INTO app.favorite (user_id, feed_entry_id, created_at) VALUES (?, ?, now())",
            alice.userId(),
            eNewest);
        UUID eRuleExcluded = insertEntry(
            sourceA, "广告", null, "ad", null,
            "2026-06-15T09:30:00Z", "2026-06-15T09:30:00Z");
        UUID eScopedExcluded = insertEntry(
            sourceA, "Scoped Rule Hit", null, null, null,
            "2026-06-15T09:45:00Z", "2026-06-15T09:45:00Z");
        UUID eSummary = insertEntry(
            sourceA, "Summary Only", null, "Fallback", null,
            "2026-06-15T09:00:00Z", "2026-06-15T09:00:00Z");
        insertContent(eSummary, "UNAVAILABLE", "<p>不应读取</p>", "不应读取");
        UUID eFirstSeen = insertEntry(
            sourceA, "First Seen", null, "First seen body", null,
            null, "2026-06-15T08:00:00Z");
        UUID eStart = insertEntry(
            sourceA, "At Start", null, "start body", null,
            "2026-06-14T12:00:00Z", "2026-06-14T12:00:00Z");
        UUID eEnd = insertEntry(
            sourceA, "At End", null, "end body", null,
            "2026-06-15T12:00:00Z", "2026-06-15T12:00:00Z");
        UUID eBefore = insertEntry(
            sourceA, "Before", null, "before body", null,
            "2026-06-14T11:59:59Z", "2026-06-14T11:59:59Z");
        UUID eDisabled = insertEntry(
            sourceDisabled, "Disabled Source Entry", null, "disabled body", null,
            "2026-06-15T10:00:00Z", "2026-06-15T10:00:00Z");
        UUID eBob = insertEntry(
            sourceBob, "Bob Entry", null, "bob body", null,
            "2026-06-15T10:00:00Z", "2026-06-15T10:00:00Z");

        // 先获取只读预览，再验证批次条目顺序与内容来源完全一致。
        MvcResult preview = mockMvc.perform(post("/api/v1/delivery/preview")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"at\":\"" + PREVIEW_AT + "\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(4)))
            .andReturn();
        JsonNode previewItems = json(preview).path("items");

        UUID idempotencyKey = UUID.randomUUID();
        MvcResult created = mockMvc.perform(post("/api/v1/delivery/batches")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                .header(DeliveryController.IDEMPOTENCY_KEY_HEADER, idempotencyKey.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"at\":\"" + PREVIEW_AT + "\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.batch.triggerType").value("MANUAL"))
            .andExpect(jsonPath("$.batch.status").value("PLANNED"))
            .andExpect(jsonPath("$.batch.windowStart").value(WINDOW_START.toString()))
            .andExpect(jsonPath("$.batch.windowEnd").value(WINDOW_END.toString()))
            .andExpect(jsonPath("$.batch.timezone").value("America/New_York"))
            .andExpect(jsonPath("$.batch.planVersion").value(1))
            .andExpect(jsonPath("$.batch.itemCount").value(4))
            .andExpect(jsonPath("$.batch.buildStartedAt").value(nullValue()))
            .andExpect(jsonPath("$.batch.readyAt").value(nullValue()))
            .andExpect(jsonPath("$.batch.sentAt").value(nullValue()))
            .andExpect(jsonPath("$.batch.epubFilename").value(nullValue()))
            .andExpect(jsonPath("$.batch.epubSha256").value(nullValue()))
            .andExpect(jsonPath("$.batch.lastErrorCode").value(nullValue()))
            .andExpect(jsonPath("$.batch.resentFromBatchId").value(nullValue()))
            .andExpect(jsonPath("$.items", hasSize(4)))
            .andExpect(jsonPath("$.items[0].feedEntryId").value(eNewest.toString()))
            .andExpect(jsonPath("$.items[0].ordinal").value(0))
            .andExpect(jsonPath("$.items[0].title").value("Newest"))
            .andExpect(jsonPath("$.items[0].author").value("Ann"))
            .andExpect(jsonPath("$.items[0].sourceTitle").value("Source A"))
            .andExpect(jsonPath("$.items[0].url").value("https://example.test/newest"))
            .andExpect(jsonPath("$.items[0].publishedAt").value("2026-06-15T10:00:00Z"))
            .andExpect(jsonPath("$.items[0].contentSource").value("FULL_TEXT"))
            .andExpect(jsonPath("$.items[0].contentChars").value(11))
            .andExpect(jsonPath("$.items[1].feedEntryId").value(eSummary.toString()))
            .andExpect(jsonPath("$.items[1].contentSource").value("SUMMARY"))
            .andExpect(jsonPath("$.items[1].contentChars").value(8))
            .andExpect(jsonPath("$.items[2].feedEntryId").value(eFirstSeen.toString()))
            .andExpect(jsonPath("$.items[2].publishedAt").value(nullValue()))
            .andExpect(jsonPath("$.items[3].feedEntryId").value(eStart.toString()))
            .andExpect(jsonPath("$.attempts", hasSize(0)))
            .andReturn();
        JsonNode createdJson = json(created);
        UUID batchId = UUID.fromString(createdJson.path("batch").path("id").asText());
        String createdBody = created.getResponse().getContentAsString();
        for (int index = 0; index < previewItems.size(); index++) {
            assertThat(createdJson.path("items").get(index).path("feedEntryId").asText())
                .isEqualTo(previewItems.get(index).path("entry").path("id").asText());
            assertThat(createdJson.path("items").get(index).path("contentSource").asText())
                .isEqualTo(previewItems.get(index).path("contentSource").asText());
            assertThat(createdJson.path("items").get(index).path("contentChars").asInt())
                .isEqualTo(previewItems.get(index).path("contentChars").asInt());
        }
        assertThat(createdBody)
            .doesNotContain("<p>Beta</p>")
            .doesNotContain("不应读取")
            .doesNotContain(eRuleExcluded.toString())
            .doesNotContain(eScopedExcluded.toString())
            .doesNotContain(eEnd.toString())
            .doesNotContain(eBefore.toString())
            .doesNotContain(eDisabled.toString())
            .doesNotContain(eBob.toString());

        Map<String, Object> batchRow = jdbcTemplate.queryForMap(
            "SELECT trigger_type, trigger_request_id, window_start, window_end, timezone, "
                + "plan_version, status, lease_owner, lease_until "
                + "FROM app.delivery_batch WHERE id = ?",
            batchId);
        assertThat(batchRow.get("trigger_type")).isEqualTo("MANUAL");
        assertThat(batchRow.get("trigger_request_id")).isEqualTo(idempotencyKey);
        assertThat(((Timestamp) batchRow.get("window_start")).toInstant()).isEqualTo(WINDOW_START);
        assertThat(((Timestamp) batchRow.get("window_end")).toInstant()).isEqualTo(WINDOW_END);
        assertThat(batchRow.get("timezone")).isEqualTo("America/New_York");
        assertThat(batchRow.get("plan_version")).isEqualTo(1);
        assertThat(batchRow.get("status")).isEqualTo("PLANNED");
        assertThat(batchRow.get("lease_owner")).isNull();
        assertThat(batchRow.get("lease_until")).isNull();

        List<Map<String, Object>> itemRows = jdbcTemplate.queryForList(
            "SELECT feed_entry_id, ordinal, title_snapshot, author_snapshot, "
                + "source_title_snapshot, url_snapshot, published_at_snapshot, "
                + "sanitized_content_snapshot, content_source "
                + "FROM app.delivery_batch_item WHERE batch_id = ? ORDER BY ordinal",
            batchId);
        assertThat(itemRows).hasSize(4);
        assertThat(itemRows.get(0).get("feed_entry_id")).isEqualTo(eNewest);
        assertThat(itemRows.get(0).get("ordinal")).isEqualTo(0);
        assertThat(itemRows.get(0).get("title_snapshot")).isEqualTo("Newest");
        assertThat(itemRows.get(0).get("author_snapshot")).isEqualTo("Ann");
        assertThat(itemRows.get(0).get("source_title_snapshot")).isEqualTo("Source A");
        assertThat(itemRows.get(0).get("url_snapshot")).isEqualTo("https://example.test/newest");
        assertThat(((Timestamp) itemRows.get(0).get("published_at_snapshot")).toInstant())
            .isEqualTo(Instant.parse("2026-06-15T10:00:00Z"));
        assertThat(itemRows.get(0).get("sanitized_content_snapshot")).isEqualTo("<p>Beta</p>");
        assertThat(itemRows.get(0).get("content_source")).isEqualTo("FULL_TEXT");
        assertThat(itemRows.get(1).get("feed_entry_id")).isEqualTo(eSummary);
        assertThat(itemRows.get(1).get("sanitized_content_snapshot")).isEqualTo("Fallback");
        assertThat(itemRows.get(1).get("content_source")).isEqualTo("SUMMARY");
        assertThat(itemRows.get(2).get("feed_entry_id")).isEqualTo(eFirstSeen);
        assertThat(itemRows.get(2).get("published_at_snapshot")).isNull();
        assertThat(itemRows.get(2).get("sanitized_content_snapshot")).isEqualTo("First seen body");
        assertThat(itemRows.get(2).get("content_source")).isEqualTo("SUMMARY");
        assertThat(itemRows.get(3).get("feed_entry_id")).isEqualTo(eStart);
        assertThat(itemRows.get(3).get("ordinal")).isEqualTo(3);

        // 相同幂等键返回既有批次（200），即使计划已更新或请求时间不同也不重算旧批次。
        putPlan(alice, aliceCsrf,
            "{\"enabled\":true,\"kindleEmail\":\"alice@kindle.example\","
                + "\"timezone\":\"America/New_York\",\"localTime\":\"09:00\"}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.plan.planVersion").value(2));
        mockMvc.perform(post("/api/v1/delivery/batches")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                .header(DeliveryController.IDEMPOTENCY_KEY_HEADER, idempotencyKey.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"at\":\"2030-01-01T00:00:00Z\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.batch.id").value(batchId.toString()))
            .andExpect(jsonPath("$.batch.planVersion").value(1))
            .andExpect(jsonPath("$.batch.windowStart").value(WINDOW_START.toString()))
            .andExpect(jsonPath("$.batch.windowEnd").value(WINDOW_END.toString()))
            .andExpect(jsonPath("$.batch.itemCount").value(4))
            .andExpect(jsonPath("$.items[0].title").value("Newest"));
        assertThat(batchCount()).isEqualTo(1);
        assertThat(itemCount(batchId)).isEqualTo(4);

        // 源条目与 READY 正文变化不会改写历史快照。
        jdbcTemplate.update(
            "UPDATE app.feed_entry SET title = ?, summary = ? WHERE id = ?",
            "Changed title", "Changed summary", eNewest);
        jdbcTemplate.update(
            "UPDATE app.article_content SET sanitized_html = ?, plain_text = ? "
                + "WHERE feed_entry_id = ?",
            "<p>Changed body</p>", "Changed body", eNewest);
        mockMvc.perform(get("/api/v1/delivery/batches/" + batchId).cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.batch.id").value(batchId.toString()))
            .andExpect(jsonPath("$.items[0].title").value("Newest"))
            .andExpect(jsonPath("$.items[0].contentSource").value("FULL_TEXT"))
            .andExpect(jsonPath("$.items[0].contentChars").value(11));
        assertThat(jdbcTemplate.queryForObject(
            "SELECT sanitized_content_snapshot FROM app.delivery_batch_item "
                + "WHERE batch_id = ? AND feed_entry_id = ?",
            String.class,
            batchId,
            eNewest)).isEqualTo("<p>Beta</p>");

        // 空窗口不创建批次。
        mockMvc.perform(post("/api/v1/delivery/batches")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                .header(DeliveryController.IDEMPOTENCY_KEY_HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"at\":\"2030-01-01T00:00:00Z\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_BATCH_EMPTY"));
        assertThat(batchCount()).isEqualTo(1);
        verifyNoInteractions(mailSender);
    }

    @Test
    void batchListDetailCancelRespectOrderingPaginationOwnershipAndStates() throws Exception {
        UserSession alice = createUserWithSession("alice-batch-list");
        UserSession bob = createUserWithSession("bob-batch-list");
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

        UUID source = insertSource("List Source");
        subscribe(alice.userId(), source, true);
        subscribe(bob.userId(), source, true);
        UUID entry = insertEntry(
            source, "Entry One", "Author", "Summary", "https://example.test/one",
            "2026-06-15T10:00:00Z", "2026-06-15T10:00:00Z");

        UUID batch1 = createManualBatch(alice, aliceCsrf, UUID.randomUUID().toString());
        UUID batch2 = createManualBatch(alice, aliceCsrf, UUID.randomUUID().toString());
        UUID batch3 = createManualBatch(alice, aliceCsrf, UUID.randomUUID().toString());
        jdbcTemplate.update(
            "UPDATE app.delivery_batch SET created_at = ? WHERE id = ?",
            Timestamp.from(Instant.parse("2026-12-01T00:00:00Z")),
            batch1);
        jdbcTemplate.update(
            "UPDATE app.delivery_batch SET created_at = ? WHERE id = ?",
            Timestamp.from(Instant.parse("2026-12-02T00:00:00Z")),
            batch2);
        jdbcTemplate.update(
            "UPDATE app.delivery_batch SET created_at = ? WHERE id = ?",
            Timestamp.from(Instant.parse("2026-12-03T00:00:00Z")),
            batch3);

        // 列表按 created_at DESC, id DESC 游标分页，不要求 limit 时使用默认值。
        mockMvc.perform(get("/api/v1/delivery/batches").cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(3)))
            .andExpect(jsonPath("$.items[0].id").value(batch3.toString()))
            .andExpect(jsonPath("$.items[1].id").value(batch2.toString()))
            .andExpect(jsonPath("$.items[2].id").value(batch1.toString()))
            .andExpect(jsonPath("$.items[0].itemCount").value(1))
            .andExpect(jsonPath("$.nextCursor").value(nullValue()));

        MvcResult page1 = mockMvc.perform(get("/api/v1/delivery/batches")
                .cookie(alice.cookie())
                .param("limit", "2"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(2)))
            .andExpect(jsonPath("$.items[0].id").value(batch3.toString()))
            .andExpect(jsonPath("$.items[1].id").value(batch2.toString()))
            .andReturn();
        String cursor = json(page1).path("nextCursor").asText();
        assertThat(cursor).isNotBlank();
        mockMvc.perform(get("/api/v1/delivery/batches")
                .cookie(alice.cookie())
                .param("limit", "2")
                .param("cursor", cursor))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(1)))
            .andExpect(jsonPath("$.items[0].id").value(batch1.toString()))
            .andExpect(jsonPath("$.nextCursor").value(nullValue()));

        mockMvc.perform(get("/api/v1/delivery/batches")
                .cookie(alice.cookie())
                .param("limit", "0"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_PAGE_SIZE"));
        mockMvc.perform(get("/api/v1/delivery/batches")
                .cookie(alice.cookie())
                .param("limit", "101"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_PAGE_SIZE"));
        mockMvc.perform(get("/api/v1/delivery/batches")
                .cookie(alice.cookie())
                .param("limit", "abc"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
        mockMvc.perform(get("/api/v1/delivery/batches")
                .cookie(alice.cookie())
                .param("cursor", "bad-cursor"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_CURSOR"));

        // 详情包含脱敏 attempts（不含 recipient_hash），用户隔离统一 404。
        UUID attemptId = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.delivery_attempt ("
                + "id, batch_id, attempt_no, status, started_at, finished_at, smtp_message_id, "
                + "recipient_hash, error_code, sanitized_detail"
                + ") VALUES (?, ?, 1, 'ACCEPTED', ?, ?, 'smtp-msg-1', NULL, NULL, 'accepted')",
            attemptId,
            batch3,
            Timestamp.from(Instant.parse("2026-12-03T00:01:00Z")),
            Timestamp.from(Instant.parse("2026-12-03T00:01:05Z")));
        MvcResult detail = mockMvc.perform(get("/api/v1/delivery/batches/" + batch3)
                .cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.batch.id").value(batch3.toString()))
            .andExpect(jsonPath("$.batch.status").value("PLANNED"))
            .andExpect(jsonPath("$.items", hasSize(1)))
            .andExpect(jsonPath("$.items[0].feedEntryId").value(entry.toString()))
            .andExpect(jsonPath("$.attempts", hasSize(1)))
            .andExpect(jsonPath("$.attempts[0].id").value(attemptId.toString()))
            .andExpect(jsonPath("$.attempts[0].attemptNo").value(1))
            .andExpect(jsonPath("$.attempts[0].status").value("ACCEPTED"))
            .andExpect(jsonPath("$.attempts[0].smtpMessageId").value("smtp-msg-1"))
            .andReturn();
        assertThat(detail.getResponse().getContentAsString())
            .doesNotContain("recipientHash")
            .doesNotContain("recipient_hash")
            .doesNotContain("kindle.example");

        mockMvc.perform(get("/api/v1/delivery/batches").cookie(bob.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(0)))
            .andExpect(jsonPath("$.nextCursor").value(nullValue()));
        mockMvc.perform(get("/api/v1/delivery/batches/" + batch1).cookie(bob.cookie()))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_BATCH_NOT_FOUND"));
        mockMvc.perform(post("/api/v1/delivery/batches/" + batch1 + "/cancel")
                .cookie(bob.cookie())
                .header(AuthController.CSRF_HEADER_NAME, bobCsrf))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_BATCH_NOT_FOUND"));
        mockMvc.perform(post("/api/v1/delivery/batches/" + UUID.randomUUID() + "/cancel")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_BATCH_NOT_FOUND"));

        // 取消幂等；SENT 等不可取消状态返回 409；BUILDING 可取消并清除租约。
        mockMvc.perform(post("/api/v1/delivery/batches/" + batch1 + "/cancel")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.batch.id").value(batch1.toString()))
            .andExpect(jsonPath("$.batch.status").value("CANCELLED"));
        mockMvc.perform(post("/api/v1/delivery/batches/" + batch1 + "/cancel")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.batch.status").value("CANCELLED"));

        jdbcTemplate.update(
            "UPDATE app.delivery_batch SET status = 'SENT', sent_at = now() WHERE id = ?",
            batch2);
        mockMvc.perform(post("/api/v1/delivery/batches/" + batch2 + "/cancel")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_BATCH_NOT_CANCELLABLE"));
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM app.delivery_batch WHERE id = ?", String.class, batch2))
            .isEqualTo("SENT");

        jdbcTemplate.update(
            "UPDATE app.delivery_batch SET status = 'BUILDING', lease_owner = 'worker-1', "
                + "lease_until = ? WHERE id = ?",
            Timestamp.from(Instant.parse("2030-01-01T00:00:00Z")),
            batch3);
        mockMvc.perform(post("/api/v1/delivery/batches/" + batch3 + "/cancel")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.batch.status").value("CANCELLED"));
        Map<String, Object> cancelledRow = jdbcTemplate.queryForMap(
            "SELECT status, lease_owner, lease_until FROM app.delivery_batch WHERE id = ?",
            batch3);
        assertThat(cancelledRow.get("status")).isEqualTo("CANCELLED");
        assertThat(cancelledRow.get("lease_owner")).isNull();
        assertThat(cancelledRow.get("lease_until")).isNull();
        verifyNoInteractions(mailSender);
    }

    @Test
    void scheduledBatchIsUniquePerWindowPlanVersionAndConcurrentTriggers() throws Exception {
        UUID aliceId = createUser("alice-scheduled");
        UUID bobId = createUser("bob-scheduled");
        planService.save(aliceId, true, "alice@kindle.example", "UTC", "08:00", null);
        planService.save(bobId, true, "bob@kindle.example", "UTC", "08:00", null);

        UUID source = insertSource("Scheduled Source");
        subscribe(aliceId, source, true);
        subscribe(bobId, source, true);
        UUID e1 = insertEntry(
            source, "Older", null, "older body", null,
            "2026-06-14T09:00:00Z", "2026-06-14T09:00:00Z");
        UUID e2 = insertEntry(
            source, "Newer", null, "newer body", null,
            "2026-06-15T06:00:00Z", "2026-06-15T06:00:00Z");
        insertContent(e2, "READY", "<p>Newer body</p>", "Newer body");

        Instant at = Instant.parse("2026-06-15T07:00:00Z");
        var preview = previewService.preview(aliceId, at.toString());
        assertThat(preview.windowStart()).isEqualTo(Instant.parse("2026-06-14T08:00:00Z"));
        assertThat(preview.windowEnd()).isEqualTo(Instant.parse("2026-06-15T08:00:00Z"));
        assertThat(preview.items()).extracting(item -> item.entry().id())
            .containsExactly(e2, e1);

        Optional<DeliveryBatch> first = batchService.createScheduled(aliceId, at);
        assertThat(first).isPresent();
        UUID firstBatchId = first.get().id();
        assertThat(first.get().planVersion()).isEqualTo(1);
        assertThat(first.get().windowStart()).isEqualTo(Instant.parse("2026-06-14T08:00:00Z"));
        assertThat(first.get().windowEnd()).isEqualTo(Instant.parse("2026-06-15T08:00:00Z"));
        assertThat(first.get().triggerType().name()).isEqualTo("SCHEDULED");
        assertThat(first.get().triggerRequestId()).isNull();
        List<Map<String, Object>> firstItems = jdbcTemplate.queryForList(
            "SELECT feed_entry_id, ordinal, content_source FROM app.delivery_batch_item "
                + "WHERE batch_id = ? ORDER BY ordinal",
            firstBatchId);
        assertThat(firstItems).extracting(row -> row.get("feed_entry_id"))
            .containsExactly(e2, e1);
        assertThat(firstItems).extracting(row -> row.get("content_source"))
            .containsExactly("FULL_TEXT", "SUMMARY");
        assertThat(firstItems).extracting(row -> row.get("ordinal"))
            .containsExactly(0, 1);

        Optional<DeliveryBatch> second = batchService.createScheduled(aliceId, at);
        assertThat(second).isPresent();
        assertThat(second.get().id()).isEqualTo(firstBatchId);
        assertThat(batchCountFor(aliceId)).isEqualTo(1);
        assertThat(itemCount(firstBatchId)).isEqualTo(2);

        // 并发触发同一自动窗口只创建一个批次和一套快照。
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<Optional<DeliveryBatch>>> futures = new ArrayList<>();
            for (int index = 0; index < 2; index++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return batchService.createScheduled(bobId, at);
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            Optional<DeliveryBatch> concurrent1 = futures.get(0).get(15, TimeUnit.SECONDS);
            Optional<DeliveryBatch> concurrent2 = futures.get(1).get(15, TimeUnit.SECONDS);
            assertThat(concurrent1).isPresent();
            assertThat(concurrent2).isPresent();
            assertThat(concurrent1.get().id()).isEqualTo(concurrent2.get().id());
            assertThat(batchCountFor(bobId)).isEqualTo(1);
            assertThat(itemCount(concurrent1.get().id())).isEqualTo(2);
        } finally {
            executor.shutdownNow();
        }

        // 计划版本变化后，同一时刻的窗口按新 plan_version 建立另一批次。
        var updatedPlan = planService.save(aliceId, true, "alice@kindle.example", "UTC", "08:00", null);
        assertThat(updatedPlan.planVersion()).isEqualTo(2);
        Optional<DeliveryBatch> newPlanBatch = batchService.createScheduled(aliceId, at);
        assertThat(newPlanBatch).isPresent();
        assertThat(newPlanBatch.get().id()).isNotEqualTo(firstBatchId);
        assertThat(newPlanBatch.get().planVersion()).isEqualTo(2);
        assertThat(batchCountFor(aliceId)).isEqualTo(2);
        assertThat(itemCount(newPlanBatch.get().id())).isEqualTo(2);

        // 计划禁用或空窗口不创建自动批次。
        planService.save(aliceId, false, "alice@kindle.example", "UTC", "08:00", null);
        assertThat(batchService.createScheduled(aliceId, at)).isEmpty();
        assertThat(batchCountFor(aliceId)).isEqualTo(2);

        UUID emptyUserId = createUser("empty-scheduled");
        planService.save(emptyUserId, true, "empty@kindle.example", "UTC", "08:00", null);
        assertThat(batchService.createScheduled(emptyUserId, at)).isEmpty();
        assertThat(batchCountFor(emptyUserId)).isZero();
        verifyNoInteractions(mailSender);
    }

    @Test
    void buildLeaseClaimsReclaimsRenewsAndCompletesConditionally() throws Exception {
        UUID userId = createUser("lease-owner-user");
        planService.save(userId, true, "lease@kindle.example", "UTC", "08:00", null);
        UUID source = insertSource("Lease Source");
        subscribe(userId, source, true);
        insertEntry(
            source, "Lease Entry", null, "lease body", null,
            "2026-06-15T06:00:00Z", "2026-06-15T06:00:00Z");

        Instant windowAt = Instant.parse("2026-06-15T07:00:00Z");
        UUID scheduledBatchId = batchService.createScheduled(userId, windowAt)
            .orElseThrow()
            .id();
        Instant t0 = Instant.parse("2026-12-21T10:00:00Z");
        Optional<DeliveryBatch> claimed = buildService.claimNext("owner-1", t0);
        assertThat(claimed).isPresent();
        assertThat(claimed.get().id()).isEqualTo(scheduledBatchId);
        assertThat(claimed.get().status()).isEqualTo(DeliveryBatchStatus.BUILDING);
        assertThat(claimed.get().leaseOwner()).isEqualTo("owner-1");
        assertThat(claimed.get().leaseUntil()).isEqualTo(t0.plusSeconds(120));
        assertThat(claimed.get().buildStartedAt()).isEqualTo(t0);
        assertThat(claimed.get().lastErrorCode()).isNull();

        // 租约有效期内不能重复领取，其他持有者不能续租/完成/失败。
        assertThat(buildService.claimNext("owner-2", t0.plusSeconds(30))).isEmpty();
        byte[] sha = new byte[32];
        sha[0] = 7;
        assertThat(buildService.renew(scheduledBatchId, "owner-2", t0.plusSeconds(30))).isFalse();
        assertThat(buildService.complete(
            scheduledBatchId, "owner-2", t0.plusSeconds(30), "book.epub", sha, 123L, "epub3-java-1", "v1", "/data/book.epub"))
            .isFalse();
        assertThat(buildService.fail(
            scheduledBatchId, "owner-2", t0.plusSeconds(30), "EPUB_BUILD_FAILED")).isFalse();
        assertThat(buildService.renew(scheduledBatchId, "owner-1", t0.plusSeconds(30))).isTrue();
        assertThat(batchStore.findOwned(scheduledBatchId, userId).orElseThrow().leaseUntil())
            .isEqualTo(t0.plusSeconds(150));

        assertThat(buildService.complete(
            scheduledBatchId, "owner-1", t0.plusSeconds(60), "book.epub", sha, 123L, "epub3-java-1", "v1", "/data/book.epub"))
            .isTrue();
        DeliveryBatch ready = batchStore.findOwned(scheduledBatchId, userId).orElseThrow();
        assertThat(ready.status()).isEqualTo(DeliveryBatchStatus.READY);
        assertThat(ready.readyAt()).isEqualTo(t0.plusSeconds(60));
        assertThat(ready.epubFilename()).isEqualTo("book.epub");
        assertThat(ready.epubSha256()).isEqualTo(sha);
        assertThat(ready.artifactLocation()).isEqualTo("/data/book.epub");
        assertThat(ready.leaseOwner()).isNull();
        assertThat(ready.leaseUntil()).isNull();
        assertThat(buildService.complete(
            scheduledBatchId, "owner-1", t0.plusSeconds(61), "book.epub", sha, 123L, "epub3-java-1", "v1", "/data/book.epub"))
            .isFalse();
        assertThat(buildService.claimNext("owner-2", t0.plusSeconds(61))).isEmpty();

        var detail = batchService.detail(userId, scheduledBatchId);
        assertThat(detail.batch().status()).isEqualTo("READY");
        assertThat(detail.batch().epubFilename()).isEqualTo("book.epub");
        assertThat(detail.batch().epubSha256())
            .isEqualTo("07" + "00".repeat(31));

        // 过期 BUILDING 租约可被新持有者回收，旧持有者无法回写；失败后不再被领取。
        UUID expiringBatchId = batchService.createManual(
                userId, UUID.randomUUID().toString(), windowAt.toString())
            .detail()
            .batch()
            .id();
        Instant t1 = Instant.parse("2026-12-21T11:00:00Z");
        Optional<DeliveryBatch> firstClaim = buildService.claimNext("owner-a", t1);
        assertThat(firstClaim).isPresent();
        assertThat(firstClaim.get().id()).isEqualTo(expiringBatchId);
        assertThat(buildService.claimNext("owner-b", t1.plusSeconds(60))).isEmpty();
        // 租约过期后、尚未被回收前，旧持有者也不能续租或完成/失败回写。
        assertThat(buildService.renew(expiringBatchId, "owner-a", t1.plusSeconds(121))).isFalse();
        assertThat(buildService.complete(
            expiringBatchId, "owner-a", t1.plusSeconds(121), "book.epub", sha, 123L, "epub3-java-1", "v1", "/data/book.epub"))
            .isFalse();
        assertThat(buildService.fail(
            expiringBatchId, "owner-a", t1.plusSeconds(121), "EPUB_BUILD_FAILED")).isFalse();

        Optional<DeliveryBatch> reclaimed = buildService.claimNext("owner-b", t1.plusSeconds(121));
        assertThat(reclaimed).isPresent();
        assertThat(reclaimed.get().id()).isEqualTo(expiringBatchId);
        assertThat(reclaimed.get().status()).isEqualTo(DeliveryBatchStatus.BUILDING);
        assertThat(reclaimed.get().leaseOwner()).isEqualTo("owner-b");
        assertThat(reclaimed.get().leaseUntil()).isEqualTo(t1.plusSeconds(241));
        assertThat(reclaimed.get().buildStartedAt()).isEqualTo(t1);
        assertThat(buildService.renew(expiringBatchId, "owner-a", t1.plusSeconds(121))).isFalse();
        assertThat(buildService.fail(
            expiringBatchId, "owner-a", t1.plusSeconds(121), "EPUB_BUILD_FAILED")).isFalse();
        assertThat(buildService.fail(
            expiringBatchId, "owner-b", t1.plusSeconds(121), "EPUB_BUILD_FAILED")).isTrue();
        DeliveryBatch failed = batchStore.findOwned(expiringBatchId, userId).orElseThrow();
        assertThat(failed.status()).isEqualTo(DeliveryBatchStatus.FAILED);
        assertThat(failed.lastErrorCode()).isEqualTo("EPUB_BUILD_FAILED");
        assertThat(failed.leaseOwner()).isNull();
        assertThat(failed.leaseUntil()).isNull();
        assertThat(buildService.claimNext("owner-c", t1.plusSeconds(200))).isEmpty();

        // 已取消批次不会被构建任务领取。
        UUID cancelledBatchId = batchService.createManual(
                userId, UUID.randomUUID().toString(), windowAt.toString())
            .detail()
            .batch()
            .id();
        batchService.cancel(userId, cancelledBatchId);
        assertThat(buildService.claimNext("owner-c", t1.plusSeconds(201))).isEmpty();
        verifyNoInteractions(mailSender);
    }

    @Test
    void manualBatchSnapshotsArticleImagesImmutably() throws Exception {
        UserSession alice = createUserWithSession("alice-images");
        String csrf = csrfTokenFor(alice);
        putPlan(alice, csrf,
            "{\"enabled\":true,\"kindleEmail\":\"alice@kindle.example\","
                + "\"timezone\":\"America/New_York\",\"localTime\":\"08:00\"}")
            .andExpect(status().isOk());
        UUID source = insertSource("Image Source");
        subscribe(alice.userId(), source, true);
        UUID entry = insertEntry(
            source, "Image Entry", "Author", "Summary", "https://example.test/image-entry",
            "2026-06-15T10:00:00Z", "2026-06-15T10:00:00Z");
        String imageUrl = "https://images.example.test/a.png";
        insertContent(
            entry, "READY",
            "<p>正文</p><img src=\"" + imageUrl + "\" alt=\"图\"/>", "正文");

        byte[] payload = new byte[] {
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x01, 0x02
        };
        String hash = java.util.HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(payload));
        insertArticleImage(entry, 0, imageUrl, hash, payload);

        UUID batchId = createManualBatch(alice, csrf, UUID.randomUUID().toString());
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_batch_item_image WHERE batch_id = ?",
            Integer.class,
            batchId)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT source_url FROM app.delivery_batch_item_image WHERE batch_id = ?",
            String.class,
            batchId)).isEqualTo(imageUrl);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT content_hash FROM app.delivery_batch_item_image WHERE batch_id = ?",
            String.class,
            batchId)).isEqualTo(hash);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT payload FROM app.delivery_batch_item_image WHERE batch_id = ?",
            byte[].class,
            batchId)).isEqualTo(payload);

        // 批次创建后的源正文图片删除/变化不影响不可变快照，生成仍可读取快照字节。
        jdbcTemplate.update("DELETE FROM app.article_image WHERE feed_entry_id = ?", entry);
        DeliveryBatch ready = buildService.buildNext(
            "image-owner", Instant.parse("2030-01-01T00:00:00Z")).orElseThrow();
        assertThat(ready.id()).isEqualTo(batchId);
        assertThat(ready.status()).isEqualTo(DeliveryBatchStatus.READY);
        assertThat(ready.epubTemplateVersion()).isEqualTo("v7");
        var snapshotImages = batchStore.listItems(batchId).get(0).images();
        assertThat(snapshotImages).hasSize(1);
        assertThat(snapshotImages.get(0).sourceUrl()).isEqualTo(imageUrl);
        assertThat(snapshotImages.get(0).contentHash()).isEqualTo(hash);
        assertThat(snapshotImages.get(0).bytes()).isEqualTo(payload);
        verifyNoInteractions(mailSender);
    }

    private void insertArticleImage(
        UUID entryId, int ordinal, String sourceUrl, String hash, byte[] payload) {
        jdbcTemplate.update(
            "INSERT INTO app.article_image ("
                + "feed_entry_id, image_ordinal, source_url, content_hash, media_type, "
                + "width, height, size_bytes, payload, created_at) "
                + "VALUES (?, ?, ?, ?, 'image/png', 1, 1, ?, ?, now())",
            entryId,
            ordinal,
            sourceUrl,
            hash,
            payload.length,
            payload);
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

    private UUID createRule(UserSession user, String csrf, String body) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/filter-rules")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isCreated())
            .andReturn();
        return UUID.fromString(json(result).path("rule").path("id").asText());
    }

    private UUID createUser(String prefix) {
        String email = prefix + "-" + UUID.randomUUID() + "@example.com";
        UUID userId = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.app_user (id, email_normalized, status, created_at, updated_at) "
                + "VALUES (?, ?, 'ACTIVE', now(), now())",
            userId,
            email);
        return userId;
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
        String publishedAt,
        String firstSeenAt) {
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
            Timestamp.from(Instant.parse(firstSeenAt)),
            Timestamp.from(Instant.parse(firstSeenAt)));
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

    private int batchCount() {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_batch", Integer.class);
        return count == null ? 0 : count;
    }

    private int batchCountFor(UUID userId) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_batch WHERE user_id = ?",
            Integer.class,
            userId);
        return count == null ? 0 : count;
    }

    private int itemCount(UUID batchId) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_batch_item WHERE batch_id = ?",
            Integer.class,
            batchId);
        return count == null ? 0 : count;
    }

    private Map<String, Integer> tableCounts() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String table : new String[] {
            "delivery_attempt",
            "delivery_batch_item",
            "delivery_batch",
            "delivery_plan",
            "filter_rule",
            "favorite",
            "article_content",
            "feed_entry"
        }) {
            Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM app." + table, Integer.class);
            counts.put(table, count == null ? 0 : count);
        }
        return counts;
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
            return MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private record UserSession(UUID userId, String email, Cookie cookie) {
    }
}
