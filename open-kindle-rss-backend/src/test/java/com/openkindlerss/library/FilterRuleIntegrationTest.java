package com.openkindlerss.library;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 阶段 4.3 过滤规则 CRUD、校验、用户隔离、预览与订阅删除业务层清理集成测试
 * （真实嵌入式 PostgreSQL 17.12.0 + MockMvc，不访问外网）。
 */
@SpringBootTest
@AutoConfigureMockMvc
class FilterRuleIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("app.public-base-url", () -> "https://reader.example.test");
        registry.add("app.allowed-login-emails", () -> "");
        registry.add("app.login-token-ttl", () -> "15m");
        registry.add("app.session-ttl", () -> "30d");
        registry.add("app.mail-from-address", () -> "no-reply@example.invalid");
        registry.add("rate-limit.login.per-ip", () -> "1000");
        registry.add("rate-limit.login.per-email", () -> "1000");
        registry.add("rate-limit.login.global", () -> "10000");
    }

    @BeforeEach
    void cleanTables() {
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
    void crudRequiresAuthCsrfAndIsolatesUsers() throws Exception {
        UserSession alice = createUserWithSession("alice-rule");
        UserSession bob = createUserWithSession("bob-rule");
        UUID sharedSource = insertSource("共享源");
        UUID aliceSource = insertSource("Alice 源");
        UUID bobSource = insertSource("Bob 源");
        UUID aliceSharedSubscription = subscribe(alice.userId(), sharedSource);
        subscribe(alice.userId(), aliceSource);
        UUID bobSubscription = subscribe(bob.userId(), bobSource);
        String aliceCsrf = csrfTokenFor(alice);
        String bobCsrf = csrfTokenFor(bob);

        mockMvc.perform(get("/api/v1/filter-rules"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));
        mockMvc.perform(post("/api/v1/filter-rules")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"x\",\"field\":\"TITLE\",\"operator\":\"CONTAINS\",\"value\":\"x\"}"))
            .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/filter-rules/preview"))
            .andExpect(status().isUnauthorized());
        mockMvc.perform(patch("/api/v1/filter-rules/" + UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"x\"}"))
            .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/v1/filter-rules/" + UUID.randomUUID()))
            .andExpect(status().isUnauthorized());

        // 写端点必须携带 CSRF 令牌。
        mockMvc.perform(post("/api/v1/filter-rules")
                .cookie(alice.cookie())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"x\",\"field\":\"TITLE\",\"operator\":\"CONTAINS\",\"value\":\"x\"}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));
        mockMvc.perform(post("/api/v1/filter-rules/preview").cookie(alice.cookie()))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("CSRF_FAILED"));

        MvcResult globalCreated = mockMvc.perform(post("/api/v1/filter-rules")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"排除广告\",\"field\":\"TITLE\","
                    + "\"operator\":\"CONTAINS\",\"value\":\" 广告 \"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.rule.id").isNotEmpty())
            .andExpect(jsonPath("$.rule.subscriptionId").value(nullValue()))
            .andExpect(jsonPath("$.rule.name").value("排除广告"))
            .andExpect(jsonPath("$.rule.field").value("TITLE"))
            .andExpect(jsonPath("$.rule.operator").value("CONTAINS"))
            .andExpect(jsonPath("$.rule.value").value("广告"))
            .andExpect(jsonPath("$.rule.enabled").value(true))
            .andExpect(jsonPath("$.rule.position").value(0))
            .andReturn();
        UUID globalRuleId = UUID.fromString(json(globalCreated).path("rule").path("id").asText());

        MvcResult scopedCreated = mockMvc.perform(post("/api/v1/filter-rules")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"subscriptionId\":\"" + aliceSharedSubscription + "\","
                    + "\"name\":\"作者屏蔽\",\"field\":\"author\","
                    + "\"operator\":\"equals\",\"value\":\"Spammer\",\"enabled\":false}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.rule.subscriptionId").value(aliceSharedSubscription.toString()))
            .andExpect(jsonPath("$.rule.field").value("AUTHOR"))
            .andExpect(jsonPath("$.rule.operator").value("EQUALS"))
            .andExpect(jsonPath("$.rule.enabled").value(false))
            .andExpect(jsonPath("$.rule.position").value(1))
            .andReturn();
        UUID scopedRuleId = UUID.fromString(json(scopedCreated).path("rule").path("id").asText());

        mockMvc.perform(get("/api/v1/filter-rules").cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(2)))
            .andExpect(jsonPath("$.items[0].id").value(globalRuleId.toString()))
            .andExpect(jsonPath("$.items[1].id").value(scopedRuleId.toString()));
        mockMvc.perform(get("/api/v1/filter-rules").cookie(bob.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(0)));

        // Bob 不能引用 Alice 的订阅作为规则作用域，也不能修改/删除 Alice 的规则。
        mockMvc.perform(post("/api/v1/filter-rules")
                .cookie(bob.cookie())
                .header(AuthController.CSRF_HEADER_NAME, bobCsrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"subscriptionId\":\"" + aliceSharedSubscription + "\","
                    + "\"name\":\"越权\",\"field\":\"TITLE\","
                    + "\"operator\":\"CONTAINS\",\"value\":\"x\"}"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("SUBSCRIPTION_NOT_FOUND"));
        mockMvc.perform(patch("/api/v1/filter-rules/" + globalRuleId)
                .cookie(bob.cookie())
                .header(AuthController.CSRF_HEADER_NAME, bobCsrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"篡改\"}"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("FILTER_RULE_NOT_FOUND"));
        mockMvc.perform(delete("/api/v1/filter-rules/" + globalRuleId)
                .cookie(bob.cookie())
                .header(AuthController.CSRF_HEADER_NAME, bobCsrf))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("FILTER_RULE_NOT_FOUND"));

        MvcResult bobCreated = mockMvc.perform(post("/api/v1/filter-rules")
                .cookie(bob.cookie())
                .header(AuthController.CSRF_HEADER_NAME, bobCsrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Bob 规则\",\"field\":\"SUMMARY\","
                    + "\"operator\":\"CONTAINS\",\"value\":\"spam\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.rule.position").value(0))
            .andReturn();
        UUID bobRuleId = UUID.fromString(json(bobCreated).path("rule").path("id").asText());

        // 部分更新保留未提交字段；显式提交 subscriptionId=null 才清除订阅作用域。
        mockMvc.perform(patch("/api/v1/filter-rules/" + scopedRuleId)
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"作者屏蔽 v2\",\"enabled\":true,\"position\":5}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rule.name").value("作者屏蔽 v2"))
            .andExpect(jsonPath("$.rule.subscriptionId").value(aliceSharedSubscription.toString()))
            .andExpect(jsonPath("$.rule.enabled").value(true))
            .andExpect(jsonPath("$.rule.position").value(5));
        mockMvc.perform(patch("/api/v1/filter-rules/" + scopedRuleId)
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"subscriptionId\":null,\"field\":\"BODY\","
                    + "\"operator\":\"NOT_CONTAINS\",\"value\":\"低质\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rule.subscriptionId").value(nullValue()))
            .andExpect(jsonPath("$.rule.field").value("BODY"))
            .andExpect(jsonPath("$.rule.operator").value("NOT_CONTAINS"))
            .andExpect(jsonPath("$.rule.value").value("低质"));

        // Bob 重新限定到自己的订阅可成功；Alice 规则仍只属于自己。
        mockMvc.perform(patch("/api/v1/filter-rules/" + bobRuleId)
                .cookie(bob.cookie())
                .header(AuthController.CSRF_HEADER_NAME, bobCsrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"subscriptionId\":\"" + bobSubscription + "\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rule.subscriptionId").value(bobSubscription.toString()));
        mockMvc.perform(get("/api/v1/filter-rules").cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(2)))
            .andExpect(jsonPath("$.items[0].id").value(globalRuleId.toString()))
            .andExpect(jsonPath("$.items[1].name").value("作者屏蔽 v2"));
        assertThat(ruleCount(alice.userId())).isEqualTo(2);
        assertThat(ruleCount(bob.userId())).isEqualTo(1);

        mockMvc.perform(delete("/api/v1/filter-rules/" + globalRuleId)
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
            .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/v1/filter-rules/" + globalRuleId)
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("FILTER_RULE_NOT_FOUND"));
        mockMvc.perform(get("/api/v1/filter-rules").cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(1)))
            .andExpect(jsonPath("$.items[0].id").value(scopedRuleId.toString()));
    }

    @Test
    void crudValidatesFieldsOperatorsValuesAndPatchSemantics() throws Exception {
        UserSession alice = createUserWithSession("alice-rule-valid");
        String csrf = csrfTokenFor(alice);

        postRule(alice, csrf, "{\"name\":\" \",\"field\":\"TITLE\","
                + "\"operator\":\"CONTAINS\",\"value\":\"x\"}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_FILTER_RULE_NAME"));
        postRule(alice, csrf, "{\"name\":\"" + "n".repeat(201) + "\",\"field\":\"TITLE\","
                + "\"operator\":\"CONTAINS\",\"value\":\"x\"}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_FILTER_RULE_NAME"));
        postRule(alice, csrf, "{\"name\":\"规则\",\"field\":\"BOGUS\","
                + "\"operator\":\"CONTAINS\",\"value\":\"x\"}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_FILTER_FIELD"));
        postRule(alice, csrf, "{\"name\":\"规则\",\"field\":\"TITLE\","
                + "\"operator\":\"BOGUS\",\"value\":\"x\"}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_FILTER_OPERATOR"));
        postRule(alice, csrf, "{\"name\":\"规则\",\"field\":\"TITLE\","
                + "\"operator\":\"REGEX\",\"value\":\".*\"}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("UNSUPPORTED_FILTER_OPERATOR"));
        postRule(alice, csrf, "{\"name\":\"规则\",\"field\":\"TITLE\","
                + "\"operator\":\"CONTAINS\",\"value\":\"   \"}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_FILTER_VALUE"));
        postRule(alice, csrf, "{\"name\":\"规则\",\"field\":\"TITLE\","
                + "\"operator\":\"CONTAINS\",\"value\":\"" + "v".repeat(501) + "\"}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_FILTER_VALUE"));
        postRule(alice, csrf, "{\"subscriptionId\":\"" + UUID.randomUUID() + "\","
                + "\"name\":\"规则\",\"field\":\"TITLE\","
                + "\"operator\":\"CONTAINS\",\"value\":\"x\"}")
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("SUBSCRIPTION_NOT_FOUND"));
        postRule(alice, csrf, "{\"subscriptionId\":\"not-a-uuid\","
                + "\"name\":\"规则\",\"field\":\"TITLE\","
                + "\"operator\":\"CONTAINS\",\"value\":\"x\"}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
        assertThat(ruleCount(alice.userId())).isZero();

        MvcResult created = postRule(alice, csrf, "{\"name\":\"规则\",\"field\":\"TITLE\","
                + "\"operator\":\"CONTAINS\",\"value\":\"x\"}")
            .andExpect(status().isCreated())
            .andReturn();
        UUID ruleId = UUID.fromString(json(created).path("rule").path("id").asText());

        mockMvc.perform(patch("/api/v1/filter-rules/" + ruleId)
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("NO_CHANGES"));
        mockMvc.perform(patch("/api/v1/filter-rules/" + ruleId)
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"position\":-1}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_FILTER_POSITION"));
        mockMvc.perform(patch("/api/v1/filter-rules/" + ruleId)
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"operator\":\"REGEX\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("UNSUPPORTED_FILTER_OPERATOR"));
        mockMvc.perform(patch("/api/v1/filter-rules/" + UUID.randomUUID())
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"不存在\"}"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("FILTER_RULE_NOT_FOUND"));

        mockMvc.perform(post("/api/v1/filter-rules/preview")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"limit\":0}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_PAGE_SIZE"));
        mockMvc.perform(post("/api/v1/filter-rules/preview")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"limit\":101}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_PAGE_SIZE"));
        mockMvc.perform(post("/api/v1/filter-rules/preview")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"limit\":\"abc\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    @Test
    void previewEvaluatesEnabledRulesScopesOperatorsAndReadyBodyWithoutPersisting() throws Exception {
        UserSession alice = createUserWithSession("alice-preview");
        UserSession bob = createUserWithSession("bob-preview");
        UUID sharedSource = insertSource("共享源");
        UUID aliceSource = insertSource("Alice 源");
        UUID bobSource = insertSource("Bob 源");
        UUID sharedSubscription = subscribe(alice.userId(), sharedSource);
        subscribe(alice.userId(), aliceSource);
        subscribe(bob.userId(), bobSource);
        String aliceCsrf = csrfTokenFor(alice);
        String bobCsrf = csrfTokenFor(bob);

        UUID e1 = insertEntry(sharedSource, "Java 周报", "Alice Author", "summary one",
            "2026-01-05T10:00:00Z");
        insertContent(e1, "READY", "<p>原始 HTML 不含关键词</p>", "正文包含关键词 alpha");
        UUID e2 = insertEntry(sharedSource, "普通文章", null, "exclude me",
            "2026-01-04T10:00:00Z");
        UUID e3 = insertEntry(sharedSource, "Alpha 标题", "Bob", "summary",
            "2026-01-03T10:00:00Z");
        insertContent(e3, "UNAVAILABLE", null, "alpha text 不应读取");
        UUID e4 = insertEntry(aliceSource, "Alice 专属 Alpha", "Other", "summary",
            "2026-01-06T10:00:00Z");
        UUID e5 = insertEntry(bobSource, "Bob 专属 Alpha", "Bob", "summary",
            "2026-01-07T10:00:00Z");
        UUID e6 = insertEntry(sharedSource, "无关文章", "Other", "none",
            "2026-01-02T10:00:00Z");
        jdbcTemplate.update(
            "INSERT INTO app.favorite (user_id, feed_entry_id, created_at) VALUES (?, ?, now())",
            alice.userId(),
            e1);

        UUID ruleTitle = createRule(alice, aliceCsrf, "{\"name\":\"标题 Alpha\","
            + "\"field\":\"TITLE\",\"operator\":\"CONTAINS\",\"value\":\"alpha\"}");
        UUID ruleAuthor = createRule(alice, aliceCsrf, "{\"subscriptionId\":\"" + sharedSubscription
            + "\",\"name\":\"作者匹配\",\"field\":\"AUTHOR\","
            + "\"operator\":\"EQUALS\",\"value\":\"alice author\"}");
        UUID ruleSummary = createRule(alice, aliceCsrf, "{\"subscriptionId\":\"" + sharedSubscription
            + "\",\"name\":\"摘要排除\",\"field\":\"SUMMARY\","
            + "\"operator\":\"CONTAINS\",\"value\":\"exclude me\"}");
        createRule(alice, aliceCsrf, "{\"name\":\"禁用规则\","
            + "\"field\":\"TITLE\",\"operator\":\"CONTAINS\",\"value\":\"普通\",\"enabled\":false}");
        UUID ruleBody = createRule(alice, aliceCsrf, "{\"name\":\"正文 Alpha\","
            + "\"field\":\"BODY\",\"operator\":\"CONTAINS\",\"value\":\"alpha\"}");
        createRule(bob, bobCsrf, "{\"name\":\"Bob 规则\","
            + "\"field\":\"TITLE\",\"operator\":\"CONTAINS\",\"value\":\"Bob\"}");

        int rulesBefore = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.filter_rule", Integer.class);

        MvcResult preview = mockMvc.perform(post("/api/v1/filter-rules/preview")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.enabledRuleCount").value(4))
            .andExpect(jsonPath("$.summary.evaluated").value(5))
            .andExpect(jsonPath("$.summary.excluded").value(4))
            .andExpect(jsonPath("$.summary.included").value(1))
            .andExpect(jsonPath("$.items", hasSize(5)))
            .andReturn();
        JsonNode items = json(preview).path("items");
        assertThat(items.get(0).path("entry").path("id").asText()).isEqualTo(e4.toString());
        assertThat(items.get(0).path("excluded").asBoolean()).isTrue();
        assertThat(ruleIds(items.get(0))).containsExactly(ruleTitle);
        assertThat(items.get(1).path("entry").path("id").asText()).isEqualTo(e1.toString());
        assertThat(items.get(1).path("entry").path("favorite").asBoolean()).isTrue();
        assertThat(items.get(1).path("excluded").asBoolean()).isTrue();
        assertThat(ruleIds(items.get(1))).containsExactly(ruleAuthor, ruleBody);
        assertThat(items.get(2).path("entry").path("id").asText()).isEqualTo(e2.toString());
        assertThat(items.get(2).path("excluded").asBoolean()).isTrue();
        assertThat(ruleIds(items.get(2))).containsExactly(ruleSummary);
        assertThat(items.get(3).path("entry").path("id").asText()).isEqualTo(e3.toString());
        assertThat(items.get(3).path("excluded").asBoolean()).isTrue();
        assertThat(ruleIds(items.get(3))).containsExactly(ruleTitle);
        assertThat(items.get(4).path("entry").path("id").asText()).isEqualTo(e6.toString());
        assertThat(items.get(4).path("excluded").asBoolean()).isFalse();
        assertThat(ruleIds(items.get(4))).isEmpty();

        // limit 只评估近期若干条；预览不写入或修改任何规则。
        mockMvc.perform(post("/api/v1/filter-rules/preview")
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, aliceCsrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"limit\":2}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.summary.evaluated").value(2))
            .andExpect(jsonPath("$.summary.excluded").value(2))
            .andExpect(jsonPath("$.summary.included").value(0))
            .andExpect(jsonPath("$.items[0].entry.id").value(e4.toString()))
            .andExpect(jsonPath("$.items[1].entry.id").value(e1.toString()));
        assertThat(jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.filter_rule", Integer.class)).isEqualTo(rulesBefore);

        // Bob 只看到自己订阅来源的条目，也只评估自己的规则。
        mockMvc.perform(post("/api/v1/filter-rules/preview")
                .cookie(bob.cookie())
                .header(AuthController.CSRF_HEADER_NAME, bobCsrf))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.enabledRuleCount").value(1))
            .andExpect(jsonPath("$.summary.evaluated").value(1))
            .andExpect(jsonPath("$.summary.excluded").value(1))
            .andExpect(jsonPath("$.items", hasSize(1)))
            .andExpect(jsonPath("$.items[0].entry.id").value(e5.toString()));
    }

    @Test
    void deletingSubscriptionRemovesScopedRulesByApplicationLayer() throws Exception {
        UserSession alice = createUserWithSession("alice-rule-cleanup");
        UUID source = insertSource("清理源");
        UUID subscriptionId = subscribe(alice.userId(), source);
        String csrf = csrfTokenFor(alice);

        UUID globalRule = createRule(alice, csrf, "{\"name\":\"全局\","
            + "\"field\":\"TITLE\",\"operator\":\"CONTAINS\",\"value\":\"x\"}");
        UUID scopedRule = createRule(alice, csrf, "{\"subscriptionId\":\"" + subscriptionId
            + "\",\"name\":\"订阅限定\",\"field\":\"TITLE\","
            + "\"operator\":\"CONTAINS\",\"value\":\"y\"}");

        mockMvc.perform(delete("/api/v1/subscriptions/" + subscriptionId)
                .cookie(alice.cookie())
                .header(AuthController.CSRF_HEADER_NAME, csrf))
            .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/filter-rules").cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(1)))
            .andExpect(jsonPath("$.items[0].id").value(globalRule.toString()));
        assertThat(ruleExists(scopedRule)).isFalse();
        assertThat(ruleExists(globalRule)).isTrue();
    }

    private ResultActions postRule(UserSession user, String csrf, String body) throws Exception {
        return mockMvc.perform(post("/api/v1/filter-rules")
            .cookie(user.cookie())
            .header(AuthController.CSRF_HEADER_NAME, csrf)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
    }

    private UUID createRule(UserSession user, String csrf, String body) throws Exception {
        MvcResult result = postRule(user, csrf, body)
            .andExpect(status().isCreated())
            .andReturn();
        return UUID.fromString(json(result).path("rule").path("id").asText());
    }

    private static java.util.List<UUID> ruleIds(JsonNode item) {
        java.util.List<UUID> ids = new java.util.ArrayList<>();
        item.path("matchedRuleIds").forEach(node -> ids.add(UUID.fromString(node.asText())));
        return ids;
    }

    private int ruleCount(UUID userId) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.filter_rule WHERE user_id = ?",
            Integer.class,
            userId);
        return count == null ? 0 : count;
    }

    private boolean ruleExists(UUID ruleId) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.filter_rule WHERE id = ?",
            Integer.class,
            ruleId);
        return count != null && count > 0;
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

    private UUID subscribe(UUID userId, UUID sourceId) {
        UUID subscriptionId = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.subscription "
                + "(id, user_id, feed_source_id, enabled, created_at, updated_at) "
                + "VALUES (?, ?, ?, true, now(), now())",
            subscriptionId,
            userId,
            sourceId);
        return subscriptionId;
    }

    private UUID insertEntry(
        UUID sourceId,
        String title,
        String author,
        String summary,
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
            "https://example.test/" + entryId,
            title,
            author,
            summary,
            Timestamp.from(Instant.parse(publishedAt)),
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
