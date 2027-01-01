package com.openkindlerss.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.openkindlerss.identity.adapter.web.AuthController;
import com.openkindlerss.mail.application.MailSender;
import com.openkindlerss.support.PostgresIntegrationTest;
import jakarta.servlet.http.Cookie;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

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
 * 阶段 5.1 投递计划 CRUD、校验、用户隔离与只读候选预览集成测试
 * （真实嵌入式 PostgreSQL 17.12.0 + MockMvc，不访问外网、不发送真实邮件）。
 */
@SpringBootTest
@AutoConfigureMockMvc
class DeliveryIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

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
    void planCrudValidatesInputMasksEmailAndIsolatesUsers() throws Exception {
        UserSession alice = createUserWithSession("alice-plan");
        UserSession bob = createUserWithSession("bob-plan");
        String aliceCsrf = csrfTokenFor(alice);
        String bobCsrf = csrfTokenFor(bob);

        // 未认证访问统一 401。
        mockMvc.perform(get("/api/v1/delivery-plan"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));
        mockMvc.perform(put("/api/v1/delivery-plan")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validPlanBody("Secret@Kindle.Example", "Asia/Shanghai", "08:00", true)))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));
        mockMvc.perform(post("/api/v1/delivery/preview"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));

        // 写端点（含预览 POST）必须携带 CSRF 令牌。
        mockMvc.perform(put("/api/v1/delivery-plan")
                .cookie(alice.cookie())
                .contentType(MediaType.APPLICATION_JSON)
                .content(validPlanBody("Secret@Kindle.Example", "Asia/Shanghai", "08:00", true)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));
        mockMvc.perform(post("/api/v1/delivery/preview").cookie(alice.cookie()))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));

        // 尚未配置计划时返回 404；Bob 预览也未配置。
        mockMvc.perform(get("/api/v1/delivery-plan").cookie(alice.cookie()))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_PLAN_NOT_FOUND"));
        mockMvc.perform(post("/api/v1/delivery/preview")
                .cookie(bob.cookie())
                .header(AuthController.CSRF_HEADER_NAME, bobCsrf))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_PLAN_NOT_FOUND"));

        // Kindle 邮箱、IANA 时区、本地时间与白名单 scheduleConfig 全部服务端校验。
        assertPlanPutError(
            alice,
            aliceCsrf,
            validPlanBody("secret-not-an-email", "Asia/Shanghai", "08:00", true),
            "INVALID_KINDLE_EMAIL",
            "secret-not-an-email");
        assertPlanPutError(
            alice,
            aliceCsrf,
            validPlanBody("   ", "Asia/Shanghai", "08:00", true),
            "INVALID_KINDLE_EMAIL",
            null);
        assertPlanPutError(
            alice,
            aliceCsrf,
            validPlanBody("alice@kindle.example", "Mars/Olympus", "08:00", true),
            "INVALID_TIMEZONE",
            null);
        assertPlanPutError(
            alice,
            aliceCsrf,
            validPlanBody("alice@kindle.example", "+08:00", "08:00", true),
            "INVALID_TIMEZONE",
            null);
        assertPlanPutError(
            alice,
            aliceCsrf,
            validPlanBody("alice@kindle.example", "UTC", "25:00", true),
            "INVALID_LOCAL_TIME",
            null);
        assertPlanPutError(
            alice,
            aliceCsrf,
            validPlanBody("alice@kindle.example", "UTC", "08:00:00.123", true),
            "INVALID_LOCAL_TIME",
            null);
        assertPlanPutError(
            alice,
            aliceCsrf,
            "{\"enabled\":true,\"kindleEmail\":\"alice@kindle.example\","
                + "\"timezone\":\"UTC\",\"localTime\":\"08:00\",\"scheduleConfig\":[]}",
            "INVALID_SCHEDULE_CONFIG",
            null);
        assertPlanPutError(
            alice,
            aliceCsrf,
            "{\"enabled\":true,\"kindleEmail\":\"alice@kindle.example\","
                + "\"timezone\":\"UTC\",\"localTime\":\"08:00\","
                + "\"scheduleConfig\":{\"windowPolicy\":\"DAILY_V2\"}}",
            "INVALID_SCHEDULE_CONFIG",
            null);
        assertPlanPutError(
            alice,
            aliceCsrf,
            "{\"enabled\":true,\"kindleEmail\":\"alice@kindle.example\","
                + "\"timezone\":\"UTC\",\"localTime\":\"08:00\","
                + "\"scheduleConfig\":{\"windowPolicy\":\"DAILY_V1\",\"cron\":\"* * * * *\"}}",
            "INVALID_SCHEDULE_CONFIG",
            null);
        assertPlanPutError(
            alice,
            aliceCsrf,
            "{\"enabled\":true,\"kindleEmail\":\"alice@kindle.example\","
                + "\"timezone\":\"UTC\",\"localTime\":\"08:00\","
                + "\"scheduleConfig\":{\"windowPolicy\":1}}",
            "INVALID_SCHEDULE_CONFIG",
            null);
        mockMvc.perform(put("/api/v1/delivery-plan")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
        assertThat(planCount(alice.userId())).isZero();
        assertThat(planCount(null)).isZero();

        // 首次保存：归一化邮箱与域名、掩码返回、默认未启用、缺省 DAILY_V1、planVersion=1。
        MvcResult first = mockMvc.perform(put("/api/v1/delivery-plan")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"kindleEmail\":\"  Alice.Kindle@Kindle.Example  \","
                    + "\"timezone\":\"Asia/Shanghai\",\"localTime\":\"08:30\","
                    + "\"scheduleConfig\":{}}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.plan.id").isNotEmpty())
            .andExpect(jsonPath("$.plan.enabled").value(false))
            .andExpect(jsonPath("$.plan.kindleEmailMasked").value("A***@kindle.example"))
            .andExpect(jsonPath("$.plan.timezone").value("Asia/Shanghai"))
            .andExpect(jsonPath("$.plan.localTime").value("08:30:00"))
            .andExpect(jsonPath("$.plan.scheduleConfig.windowPolicy").value("DAILY_V1"))
            .andExpect(jsonPath("$.plan.ruleVersion").value(1))
            .andExpect(jsonPath("$.plan.planVersion").value(1))
            .andExpect(jsonPath("$.plan.updatedAt").isNotEmpty())
            .andReturn();
        JsonNode firstJson = json(first);
        UUID planId = UUID.fromString(firstJson.path("plan").path("id").asText());
        String firstBody = first.getResponse().getContentAsString();
        assertThat(firstBody)
            .doesNotContain("Alice.Kindle")
            .doesNotContain("Alice.Kindle@kindle.example")
            .doesNotContain("Alice.Kindle@Kindle.Example")
            .doesNotContain("smtp")
            .doesNotContain("password");

        Map<String, Object> stored = jdbcTemplate.queryForMap(
            "SELECT id, enabled, kindle_email, timezone, local_time::text AS local_time, "
                + "schedule_config->>'windowPolicy' AS policy, rule_version, plan_version "
                + "FROM app.delivery_plan WHERE user_id = ?",
            alice.userId());
        assertThat(stored.get("id")).isEqualTo(planId);
        assertThat(stored.get("enabled")).isEqualTo(false);
        assertThat(stored.get("kindle_email")).isEqualTo("Alice.Kindle@kindle.example");
        assertThat(stored.get("timezone")).isEqualTo("Asia/Shanghai");
        assertThat(stored.get("local_time")).isEqualTo("08:30:00");
        assertThat(stored.get("policy")).isEqualTo("DAILY_V1");
        assertThat(stored.get("rule_version")).isEqualTo(1);
        assertThat(stored.get("plan_version")).isEqualTo(1);
        assertThat(planCount(alice.userId())).isEqualTo(1);

        // 再次保存保持同一主键并递增 planVersion，ruleVersion 由服务端按策略版本控制。
        mockMvc.perform(put("/api/v1/delivery-plan")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":true,\"kindleEmail\":\"second@kindle.example\","
                    + "\"timezone\":\"America/New_York\",\"localTime\":\"09:15:00\","
                    + "\"scheduleConfig\":{\"windowPolicy\":\" daily_v1 \"}}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.plan.id").value(planId.toString()))
            .andExpect(jsonPath("$.plan.enabled").value(true))
            .andExpect(jsonPath("$.plan.kindleEmailMasked").value("s***@kindle.example"))
            .andExpect(jsonPath("$.plan.timezone").value("America/New_York"))
            .andExpect(jsonPath("$.plan.localTime").value("09:15:00"))
            .andExpect(jsonPath("$.plan.scheduleConfig.windowPolicy").value("DAILY_V1"))
            .andExpect(jsonPath("$.plan.ruleVersion").value(1))
            .andExpect(jsonPath("$.plan.planVersion").value(2));
        assertThat(planCount(alice.userId())).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT kindle_email FROM app.delivery_plan WHERE user_id = ?",
            String.class,
            alice.userId())).isEqualTo("second@kindle.example");

        MvcResult getResult = mockMvc.perform(get("/api/v1/delivery-plan").cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.plan.id").value(planId.toString()))
            .andExpect(jsonPath("$.plan.enabled").value(true))
            .andExpect(jsonPath("$.plan.kindleEmailMasked").value("s***@kindle.example"))
            .andExpect(jsonPath("$.plan.planVersion").value(2))
            .andReturn();
        assertThat(getResult.getResponse().getContentAsString())
            .doesNotContain("second@kindle.example")
            .doesNotContain("Alice.Kindle");

        // 用户隔离：Bob 独立保存，读取不到 Alice 的计划，也不会修改 Alice 的记录。
        mockMvc.perform(get("/api/v1/delivery-plan").cookie(bob.cookie()))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("DELIVERY_PLAN_NOT_FOUND"));
        MvcResult bobPlan = mockMvc.perform(put("/api/v1/delivery-plan")
                .cookie(bob.cookie())
                .header(AuthController.CSRF_HEADER_NAME, bobCsrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content(validPlanBody("bob@kindle.example", "Europe/Berlin", "07:45", false)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.plan.kindleEmailMasked").value("b***@kindle.example"))
            .andExpect(jsonPath("$.plan.planVersion").value(1))
            .andReturn();
        UUID bobPlanId = UUID.fromString(json(bobPlan).path("plan").path("id").asText());
        assertThat(bobPlanId).isNotEqualTo(planId);
        assertThat(planCount(null)).isEqualTo(2);
        mockMvc.perform(get("/api/v1/delivery-plan").cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.plan.id").value(planId.toString()))
            .andExpect(jsonPath("$.plan.kindleEmailMasked").value("s***@kindle.example"))
            .andExpect(jsonPath("$.plan.planVersion").value(2));
        assertThat(jdbcTemplate.queryForObject(
            "SELECT plan_version FROM app.delivery_plan WHERE user_id = ?",
            Integer.class,
            alice.userId())).isEqualTo(2);
    }

    @Test
    void previewComputesWindowRulesEstimatesAndDoesNotPersistOrSend() throws Exception {
        UserSession alice = createUserWithSession("alice-preview-plan");
        UserSession bob = createUserWithSession("bob-preview-plan");
        String aliceCsrf = csrfTokenFor(alice);
        String bobCsrf = csrfTokenFor(bob);
        putPlan(alice, aliceCsrf, validPlanBody("alice@kindle.example", "America/New_York", "08:00", true))
            .andExpect(status().isOk());
        putPlan(bob, bobCsrf, validPlanBody("bob@kindle.example", "America/New_York", "08:00", true))
            .andExpect(status().isOk());

        UUID sourceA = insertSource("Source A");
        UUID sourceDisabled = insertSource("Disabled Source");
        UUID sourceBob = insertSource("Bob Source");
        UUID subA = subscribe(alice.userId(), sourceA, true);
        subscribe(alice.userId(), sourceDisabled, false);
        subscribe(bob.userId(), sourceBob, true);

        // 启用全局规则、禁用全局规则（不应生效）与订阅作用域启用规则。
        createRule(alice, aliceCsrf, "{\"name\":\"排除广告\",\"field\":\"TITLE\","
            + "\"operator\":\"CONTAINS\",\"value\":\"广告\"}");
        createRule(alice, aliceCsrf, "{\"name\":\"禁用规则\",\"field\":\"TITLE\","
            + "\"operator\":\"CONTAINS\",\"value\":\"Newest\",\"enabled\":false}");
        createRule(alice, aliceCsrf, "{\"subscriptionId\":\"" + subA + "\","
            + "\"name\":\"作用域规则\",\"field\":\"TITLE\","
            + "\"operator\":\"EQUALS\",\"value\":\"scoped rule hit\"}");

        // 窗口 [2026-06-14T12:00:00Z, 2026-06-15T12:00:00Z)，覆盖 READY 正文、摘要回退、
        // COALESCE 首次发现时间、窗口端点、禁用订阅、他人订阅和规则排除。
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

        Map<String, Object> planBefore = jdbcTemplate.queryForMap(
            "SELECT id, enabled, kindle_email, timezone, local_time, rule_version, "
                + "plan_version, updated_at FROM app.delivery_plan WHERE user_id = ?",
            alice.userId());
        Map<String, Integer> countsBefore = tableCounts();

        MvcResult preview = mockMvc.perform(post("/api/v1/delivery/preview")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"at\":\"2026-06-15T11:00:00Z\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.planVersion").value(1))
            .andExpect(jsonPath("$.ruleVersion").value(1))
            .andExpect(jsonPath("$.windowPolicy").value("DAILY_V1"))
            .andExpect(jsonPath("$.timezone").value("America/New_York"))
            .andExpect(jsonPath("$.windowStart").value("2026-06-14T12:00:00Z"))
            .andExpect(jsonPath("$.windowEnd").value("2026-06-15T12:00:00Z"))
            .andExpect(jsonPath("$.enabledRuleCount").value(2))
            .andExpect(jsonPath("$.maxItems").value(20))
            .andExpect(jsonPath("$.maxEpubBytes").value(26214400))
            .andExpect(jsonPath("$.items", hasSize(4)))
            .andExpect(jsonPath("$.items[0].entry.id").value(eNewest.toString()))
            .andExpect(jsonPath("$.items[0].entry.favorite").value(true))
            .andExpect(jsonPath("$.items[0].contentSource").value("FULL_TEXT"))
            .andExpect(jsonPath("$.items[0].contentChars").value(11))
            .andExpect(jsonPath("$.items[0].estimatedBytes").value(567))
            .andExpect(jsonPath("$.items[1].entry.id").value(eSummary.toString()))
            .andExpect(jsonPath("$.items[1].contentSource").value("SUMMARY"))
            .andExpect(jsonPath("$.items[1].contentChars").value(8))
            .andExpect(jsonPath("$.items[1].estimatedBytes").value(540))
            .andExpect(jsonPath("$.items[2].entry.id").value(eFirstSeen.toString()))
            .andExpect(jsonPath("$.items[2].contentSource").value("SUMMARY"))
            .andExpect(jsonPath("$.items[3].entry.id").value(eStart.toString()))
            .andExpect(jsonPath("$.summary.windowEntries").value(6))
            .andExpect(jsonPath("$.summary.excludedByRules").value(2))
            .andExpect(jsonPath("$.summary.included").value(4))
            .andExpect(jsonPath("$.summary.truncated").value(false))
            .andExpect(jsonPath("$.summary.scanTruncated").value(false))
            .andExpect(jsonPath("$.summary.estimatedEpubBytes").value(4238))
            .andExpect(jsonPath("$.summary.exceedsMaxEpubBytes").value(false))
            .andReturn();
        String previewBody = preview.getResponse().getContentAsString();
        assertThat(previewBody).doesNotContain("不应读取");
        assertThat(previewBody)
            .doesNotContain(eEnd.toString())
            .doesNotContain(eBefore.toString())
            .doesNotContain(eDisabled.toString())
            .doesNotContain(eBob.toString())
            .doesNotContain(eRuleExcluded.toString())
            .doesNotContain(eScopedExcluded.toString());
        assertThat(jdbcTemplate.queryForMap(
            "SELECT id, enabled, kindle_email, timezone, local_time, rule_version, "
                + "plan_version, updated_at FROM app.delivery_plan WHERE user_id = ?",
            alice.userId())).isEqualTo(planBefore);
        assertThat(tableCounts()).isEqualTo(countsBefore);
        verifyNoInteractions(mailSender);

        // Bob 只看到自己启用订阅范围内的条目，且不继承 Alice 的过滤规则。
        mockMvc.perform(post("/api/v1/delivery/preview")
                .cookie(bob.cookie())
                .header(AuthController.CSRF_HEADER_NAME, bobCsrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"at\":\"2026-06-15T11:00:00Z\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.enabledRuleCount").value(0))
            .andExpect(jsonPath("$.items", hasSize(1)))
            .andExpect(jsonPath("$.items[0].entry.id").value(eBob.toString()))
            .andExpect(jsonPath("$.summary.windowEntries").value(1))
            .andExpect(jsonPath("$.summary.included").value(1));

        // 非法预览时间与畸形 JSON 返回 400，且不改变任何持久化状态。
        mockMvc.perform(post("/api/v1/delivery/preview")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"at\":\" \"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_PREVIEW_TIME"));
        mockMvc.perform(post("/api/v1/delivery/preview")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"at\":\"2026-06-15T11:00:00\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_PREVIEW_TIME"));
        mockMvc.perform(post("/api/v1/delivery/preview")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
        assertThat(tableCounts()).isEqualTo(countsBefore);
        verifyNoInteractions(mailSender);
    }

    private void assertPlanPutError(
        UserSession user, String csrf, String body, String expectedCode, String forbiddenFragment)
        throws Exception {
        MvcResult result = mockMvc.perform(put("/api/v1/delivery-plan")
                .cookie(user.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value(expectedCode))
            .andReturn();
        if (forbiddenFragment != null) {
            assertThat(result.getResponse().getContentAsString()).doesNotContain(forbiddenFragment);
        }
    }

    private ResultActions putPlan(UserSession user, String csrf, String body) throws Exception {
        return mockMvc.perform(put("/api/v1/delivery-plan")
            .cookie(user.cookie())
            .header(AuthController.CSRF_HEADER_NAME, csrf)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
    }

    private String validPlanBody(
        String kindleEmail, String timezone, String localTime, boolean enabled) {
        return "{\"enabled\":" + enabled
            + ",\"kindleEmail\":\"" + kindleEmail
            + "\",\"timezone\":\"" + timezone
            + "\",\"localTime\":\"" + localTime + "\"}";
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

    private int planCount(UUID userId) {
        Integer count;
        if (userId == null) {
            count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM app.delivery_plan", Integer.class);
        } else {
            count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM app.delivery_plan WHERE user_id = ?",
                Integer.class,
                userId);
        }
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
