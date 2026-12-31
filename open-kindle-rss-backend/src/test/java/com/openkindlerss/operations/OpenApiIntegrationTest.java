package com.openkindlerss.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.openkindlerss.common.web.RequestIdFilter;
import com.openkindlerss.support.PostgresIntegrationTest;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 显式启用 OpenAPI/Swagger UI 后匿名只读查看、业务端点保护、契约内容与版本化快照一致性测试。
 */
@SpringBootTest(properties = "openapi.enabled=true")
@AutoConfigureMockMvc
class OpenApiIntegrationTest extends PostgresIntegrationTest {

    private static final Path CONTRACT_SNAPSHOT =
        Path.of("..", "docs", "openapi", "open-kindle-rss-v1.json");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void businessEndpointsStillRequireSessionAndDefaultPublicPathsStayDisabled() throws Exception {
        // 仅文档与 Swagger UI 只读入口匿名开放；业务 API 与会话接口仍需有效会话。
        for (String protectedPath : new String[] {
            "/api/v1/auth/me",
            "/api/v1/catalog/feeds",
            "/api/v1/entries",
            "/api/v1/filter-rules",
            "/api/v1/delivery/batches",
            "/api/v1/operations/status",
            "/api/v1/operations/diagnostics",
            "/api/v1/operations/delivery-safety",
            "/api/v1/operations/privacy/deletion-preview"
        }) {
            mockMvc.perform(get(protectedPath))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.error.retryable").value(false))
                .andExpect(header().exists(RequestIdFilter.HEADER_NAME));
        }

        mockMvc.perform(post("/api/v1/filter-rules")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));
        mockMvc.perform(post("/api/v1/operations/privacy/delete")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmDelete\":true}"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));

        // 未启用 Spring Boot 默认静态资源映射，默认公开文档入口与 /webjars/** 仍返回 404。
        for (String defaultPublicPath : new String[] {
            "/webjars/swagger-ui/index.html",
            "/webjars/swagger-ui/swagger-ui-bundle.js",
            "/v3/api-docs",
            "/v3/api-docs/swagger-config",
            "/swagger-ui.html",
            "/swagger-ui/index.html"
        }) {
            mockMvc.perform(get(defaultPublicPath))
                .andExpect(status().isNotFound());
        }
    }

    @Test
    void documentationAndSwaggerUiAreReadableWithoutSession() throws Exception {
        MvcResult openApiResult = mockMvc.perform(get("/api/v1/openapi"))
            .andExpect(status().isOk())
            .andExpect(header().exists(RequestIdFilter.HEADER_NAME))
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(header().string("Content-Type", org.hamcrest.Matchers.startsWith(MediaType.APPLICATION_JSON_VALUE)))
            .andReturn();

        JsonNode document = objectMapper.readTree(openApiResult.getResponse().getContentAsString());
        assertThat(document.path("openapi").asText()).startsWith("3.");
        assertThat(document.path("info").path("title").asText()).isEqualTo("Open Kindle RSS API");
        assertThat(document.path("info").path("version").asText()).isEqualTo("v1");
        assertThat(document.path("info").path("description").asText())
            .contains("okr_session")
            .contains("X-CSRF-Token");
        assertThat(document.path("servers").isArray()).isTrue();
        assertThat(document.path("servers").size()).isEqualTo(1);
        assertThat(document.path("servers").get(0).path("url").asText()).isEqualTo("/");

        JsonNode securityScheme = document.path("components").path("securitySchemes").path("cookieSession");
        assertThat(securityScheme.path("type").asText()).isEqualTo("apiKey");
        assertThat(securityScheme.path("in").asText()).isEqualTo("cookie");
        assertThat(securityScheme.path("name").asText()).isEqualTo("okr_session");
        assertThat(document.path("components").path("schemas").has("AuthenticatedSession")).isFalse();
        assertThat(document.path("components").path("schemas").has("UserAccount")).isFalse();

        JsonNode paths = document.path("paths");
        for (String expectedPath : new String[] {
            "/api/v1/auth/magic-link",
            "/api/v1/auth/verify",
            "/api/v1/auth/me",
            "/api/v1/auth/logout",
            "/api/v1/catalog/feeds",
            "/api/v1/catalog/discover",
            "/api/v1/subscriptions",
            "/api/v1/subscriptions/{id}/refresh",
            "/api/v1/entries",
            "/api/v1/entries/{id}/favorite",
            "/api/v1/favorites",
            "/api/v1/filter-rules",
            "/api/v1/delivery-plan",
            "/api/v1/delivery/preview",
            "/api/v1/delivery/batches",
            "/api/v1/delivery/batches/{id}/send",
            "/api/v1/delivery/batches/{id}/download",
            "/api/v1/operations/status",
            "/api/v1/operations/diagnostics",
            "/api/v1/operations/delivery-safety",
            "/api/v1/operations/delivery-safety/pause",
            "/api/v1/operations/delivery-safety/resume",
            "/api/v1/operations/delivery-backlog",
            "/api/v1/operations/delivery-backlog/release",
            "/api/v1/operations/recovery/run",
            "/api/v1/operations/cleanup/dry-run",
            "/api/v1/operations/cleanup/apply",
            "/api/v1/operations/privacy/deletion-preview",
            "/api/v1/operations/privacy/delete"
        }) {
            assertThat(paths.has(expectedPath)).as("OpenAPI path %s", expectedPath).isTrue();
        }
        assertThat(paths.has("/actuator/health")).isFalse();
        paths.fields().forEachRemaining(pathEntry -> pathEntry.getValue().fields().forEachRemaining(operationEntry -> {
            JsonNode parameters = operationEntry.getValue().path("parameters");
            if (parameters.isArray()) {
                parameters.forEach(parameter ->
                    assertThat(parameter.path("name").asText()).isNotEqualTo("session"));
            }
        }));

        // 控制器与模型注解：每个操作有中文标签、唯一 operationId、摘要、说明与参数说明；
        // 每个公开模型及字段均有说明，且重名的请求模型使用独立 schema 名避免冲突。
        Set<String> operationIds = new HashSet<>();
        paths.fields().forEachRemaining(pathEntry -> pathEntry.getValue().fields().forEachRemaining(operationEntry -> {
            JsonNode operation = operationEntry.getValue();
            String label = operationEntry.getKey() + " " + pathEntry.getKey();
            assertThat(operation.path("tags").isArray()).as("%s has tags", label).isTrue();
            assertThat(operation.path("tags").size()).as("%s has at least one tag", label).isPositive();
            assertThat(operation.path("operationId").asText()).as("%s operationId", label).isNotBlank();
            assertThat(operationIds.add(operation.path("operationId").asText()))
                .as("operationId is unique: %s", label).isTrue();
            assertThat(operation.path("summary").asText()).as("%s summary", label).isNotBlank();
            assertThat(operation.path("description").asText()).as("%s description", label).isNotBlank();
            JsonNode parameters = operation.path("parameters");
            if (parameters.isArray()) {
                parameters.forEach(parameter -> assertThat(parameter.path("description").asText())
                    .as("%s parameter %s description", label, parameter.path("name").asText())
                    .isNotBlank());
            }
        }));
        assertThat(document.path("tags").isArray()).isTrue();
        assertThat(document.path("tags").size()).isEqualTo(8);
        document.path("tags").forEach(tag -> {
            assertThat(tag.path("name").asText()).isNotBlank();
            assertThat(tag.path("description").asText()).isNotBlank();
        });

        JsonNode schemas = document.path("components").path("schemas");
        for (String schemaName : new String[] {
            "FilterRuleCreateRequest",
            "FilterRuleUpdateRequest",
            "FilterRulePreviewRequest",
            "SubscriptionCreateRequest",
            "SubscriptionUpdateRequest",
            "DeliveryPreviewRequest",
            "DeliverySafetyStatus",
            "DeliveryBatchCounts",
            "RecoveryReport",
            "ResumeDeliveryAutomationRequest",
            "DeliveryBacklogStatus",
            "ReleaseDeliveryBacklogRequest",
            "CleanupRunReport",
            "CleanupCategoryResult",
            "CleanupApplyRequest",
            "OperationsStatus",
            "OperationsDiagnostics",
            "ApplicationInfo",
            "DatabaseStatusSummary",
            "MigrationStatusSummary",
            "HealthStatusSummary",
            "SchedulerStatus",
            "AutomationFlags",
            "FeedSourceStatusSummary",
            "ArticleContentStatusSummary",
            "MailConfigurationStatus",
            "StorageStatusSummary",
            "StorageVolumeStatus",
            "CleanupRunSummary",
            "PrivacyDeletionPreview",
            "PrivacyDeletionReport",
            "DeleteMyPersonalDataRequest"
        }) {
            assertThat(schemas.has(schemaName)).as("renamed request schema %s", schemaName).isTrue();
        }
        assertThat(schemas.path("FilterRuleUpdateRequest").path("properties").has("subscriptionIdPresent")).isFalse();
        schemas.fields().forEachRemaining(schemaEntry -> {
            if ("JsonNode".equals(schemaEntry.getKey())) {
                return;
            }
            JsonNode properties = schemaEntry.getValue().path("properties");
            assertThat(schemaEntry.getValue().path("description").asText())
                .as("schema %s description", schemaEntry.getKey()).isNotBlank();
            properties.fields().forEachRemaining(propertyEntry ->
                assertThat(propertyEntry.getValue().path("description").asText())
                    .as("schema %s.%s description", schemaEntry.getKey(), propertyEntry.getKey())
                    .isNotBlank());
        });

        // 受保护端点声明 cookieSession 安全方案，公开认证端点不声明。
        assertThat(hasCookieSecurity(paths.path("/api/v1/auth/me").path("get"))).isTrue();
        assertThat(hasCookieSecurity(paths.path("/api/v1/catalog/discover").path("post"))).isTrue();
        assertThat(hasCookieSecurity(paths.path("/api/v1/operations/status").path("get"))).isTrue();
        assertThat(hasCookieSecurity(paths.path("/api/v1/operations/diagnostics").path("get"))).isTrue();
        assertThat(hasCookieSecurity(paths.path("/api/v1/operations/delivery-safety").path("get"))).isTrue();
        assertThat(hasCookieSecurity(paths.path("/api/v1/operations/delivery-safety/pause").path("post")))
            .isTrue();
        assertThat(hasCookieSecurity(paths.path("/api/v1/operations/delivery-safety/resume").path("post")))
            .isTrue();
        assertThat(hasCookieSecurity(paths.path("/api/v1/operations/delivery-backlog").path("get")))
            .isTrue();
        assertThat(hasCookieSecurity(paths.path("/api/v1/operations/delivery-backlog/release").path("post")))
            .isTrue();
        assertThat(hasCookieSecurity(paths.path("/api/v1/operations/recovery/run").path("post"))).isTrue();
        assertThat(hasCookieSecurity(paths.path("/api/v1/operations/cleanup/dry-run").path("post"))).isTrue();
        assertThat(hasCookieSecurity(paths.path("/api/v1/operations/cleanup/apply").path("post"))).isTrue();
        assertThat(hasCookieSecurity(paths.path("/api/v1/operations/privacy/deletion-preview").path("get")))
            .isTrue();
        assertThat(hasCookieSecurity(paths.path("/api/v1/operations/privacy/delete").path("post")))
            .isTrue();
        assertThat(hasCookieSecurity(paths.path("/api/v1/auth/magic-link").path("post"))).isFalse();
        assertThat(hasCookieSecurity(paths.path("/api/v1/auth/verify").path("post"))).isFalse();

        // 受保护写操作和登出声明 CSRF 头参数，公开登录写操作不声明。
        assertCsrfHeader(paths.path("/api/v1/catalog/discover").path("post"), true);
        assertCsrfHeader(paths.path("/api/v1/delivery/batches/{id}/send").path("post"), true);
        assertCsrfHeader(paths.path("/api/v1/entries/{id}/favorite").path("put"), true);
        assertCsrfHeader(paths.path("/api/v1/entries/{id}/favorite").path("delete"), true);
        assertCsrfHeader(paths.path("/api/v1/operations/delivery-safety/pause").path("post"), true);
        assertCsrfHeader(paths.path("/api/v1/operations/delivery-safety/resume").path("post"), true);
        assertCsrfHeader(paths.path("/api/v1/operations/delivery-backlog/release").path("post"), true);
        assertCsrfHeader(paths.path("/api/v1/operations/recovery/run").path("post"), true);
        assertCsrfHeader(paths.path("/api/v1/operations/cleanup/dry-run").path("post"), true);
        assertCsrfHeader(paths.path("/api/v1/operations/cleanup/apply").path("post"), true);
        assertCsrfHeader(paths.path("/api/v1/operations/privacy/delete").path("post"), true);
        assertCsrfHeader(paths.path("/api/v1/auth/logout").path("post"), false);
        assertThat(paths.path("/api/v1/auth/magic-link").path("post").path("parameters").isMissingNode())
            .isTrue();

        mockMvc.perform(get("/api/v1/openapi.yaml"))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                .contains("openapi:"));

        mockMvc.perform(get("/api/v1/openapi/swagger-config"))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(jsonPath("$.url").value("/api/v1/openapi"))
            .andExpect(jsonPath("$.configUrl").value("/api/v1/openapi/swagger-config"));

        mockMvc.perform(get("/api/v1/swagger-ui.html"))
            .andExpect(status().isFound())
            .andExpect(header().string(
                HttpHeaders.LOCATION,
                org.hamcrest.Matchers.containsString("/api/v1/swagger-ui/index.html")));

        mockMvc.perform(get("/api/v1/swagger-ui/index.html"))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(header().string("X-Frame-Options", "DENY"))
            .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                .contains("./swagger-initializer.js"));

        mockMvc.perform(get("/api/v1/swagger-ui/swagger-initializer.js"))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                .contains("\"/api/v1/openapi/swagger-config\""));

        mockMvc.perform(get("/api/v1/swagger-ui/swagger-ui-bundle.js"))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(result -> assertThat(result.getResponse().getContentLength()).isPositive());
    }

    @Test
    void generatedContractMatchesVersionedSnapshot() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/openapi"))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode actual = objectMapper.readTree(result.getResponse().getContentAsString());

        if (Boolean.getBoolean("openapi.updateSnapshot")) {
            Files.createDirectories(CONTRACT_SNAPSHOT.getParent());
            Files.writeString(
                CONTRACT_SNAPSHOT,
                objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(actual) + System.lineSeparator(),
                StandardCharsets.UTF_8);
        }

        assertThat(Files.exists(CONTRACT_SNAPSHOT))
            .as("versioned OpenAPI contract snapshot %s exists", CONTRACT_SNAPSHOT.toAbsolutePath())
            .isTrue();
        JsonNode expected = objectMapper.readTree(
            Files.readString(CONTRACT_SNAPSHOT, StandardCharsets.UTF_8));
        assertThat(actual)
            .as("runtime OpenAPI contract equals %s; update snapshot intentionally when the API changes",
                CONTRACT_SNAPSHOT)
            .isEqualTo(expected);

        // 公开契约只包含字段结构，不应携带 SMTP/数据库 secret 或真实邮箱样例值。
        String snapshotText = Files.readString(CONTRACT_SNAPSHOT, StandardCharsets.UTF_8);
        assertThat(snapshotText)
            .doesNotContainIgnoringCase("password")
            .doesNotContainIgnoringCase("secret")
            .doesNotContain("@example.")
            .doesNotContain("openapi-session-");
    }

    private static boolean hasCookieSecurity(JsonNode operation) {
        JsonNode security = operation.path("security");
        if (!security.isArray()) {
            return false;
        }
        for (JsonNode requirement : security) {
            if (requirement.has("cookieSession")) {
                return true;
            }
        }
        return false;
    }

    private static void assertCsrfHeader(JsonNode operation, boolean required) {
        JsonNode parameters = operation.path("parameters");
        assertThat(parameters.isArray()).as("operation has parameters array").isTrue();
        boolean found = false;
        for (Iterator<JsonNode> iterator = parameters.elements(); iterator.hasNext(); ) {
            JsonNode parameter = iterator.next();
            if ("header".equals(parameter.path("in").asText())
                && "X-CSRF-Token".equals(parameter.path("name").asText())) {
                found = true;
                assertThat(parameter.path("required").asBoolean()).isEqualTo(required);
                assertThat(parameter.path("schema").path("type").asText()).isEqualTo("string");
            }
        }
        assertThat(found).as("X-CSRF-Token header parameter").isTrue();
    }
}
