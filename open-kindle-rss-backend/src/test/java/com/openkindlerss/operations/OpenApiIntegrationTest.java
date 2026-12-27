package com.openkindlerss.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.openkindlerss.common.web.RequestIdFilter;
import com.openkindlerss.identity.adapter.web.AuthController;
import com.openkindlerss.support.PostgresIntegrationTest;
import jakarta.servlet.http.Cookie;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 显式启用 OpenAPI/Swagger UI 后的认证保护、契约内容与版本化快照一致性测试。
 */
@SpringBootTest(properties = "openapi.enabled=true")
@AutoConfigureMockMvc
class OpenApiIntegrationTest extends PostgresIntegrationTest {

    private static final Path CONTRACT_SNAPSHOT =
        Path.of("..", "docs", "openapi", "open-kindle-rss-v1.json");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void documentationEndpointsRequireSessionAndPublicWebjarsStayDisabled() throws Exception {
        for (String path : new String[] {
            "/api/v1/openapi",
            "/api/v1/openapi/swagger-config",
            "/api/v1/swagger-ui.html",
            "/api/v1/swagger-ui/index.html",
            "/api/v1/swagger-ui/swagger-ui-bundle.js"
        }) {
            mockMvc.perform(get(path))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.error.retryable").value(false))
                .andExpect(header().exists(RequestIdFilter.HEADER_NAME));
        }

        // 未启用 Spring Boot 默认静态资源映射，默认公开文档入口与 /webjars/** 不能绕过 /api/v1/** 认证边界。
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
    void authenticatedSessionReadsOpenApiSwaggerConfigAndUiAssets() throws Exception {
        String sessionToken = createActiveSession();

        MvcResult openApiResult = mockMvc.perform(get("/api/v1/openapi")
                .cookie(sessionCookie(sessionToken)))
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
            "/api/v1/delivery/batches/{id}/download"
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

        // 受保护端点声明 cookieSession 安全方案，公开认证端点不声明。
        assertThat(hasCookieSecurity(paths.path("/api/v1/auth/me").path("get"))).isTrue();
        assertThat(hasCookieSecurity(paths.path("/api/v1/catalog/discover").path("post"))).isTrue();
        assertThat(hasCookieSecurity(paths.path("/api/v1/auth/magic-link").path("post"))).isFalse();
        assertThat(hasCookieSecurity(paths.path("/api/v1/auth/verify").path("post"))).isFalse();

        // 受保护写操作和登出声明 CSRF 头参数，公开登录写操作不声明。
        assertCsrfHeader(paths.path("/api/v1/catalog/discover").path("post"), true);
        assertCsrfHeader(paths.path("/api/v1/delivery/batches/{id}/send").path("post"), true);
        assertCsrfHeader(paths.path("/api/v1/entries/{id}/favorite").path("put"), true);
        assertCsrfHeader(paths.path("/api/v1/entries/{id}/favorite").path("delete"), true);
        assertCsrfHeader(paths.path("/api/v1/auth/logout").path("post"), false);
        assertThat(paths.path("/api/v1/auth/magic-link").path("post").path("parameters").isMissingNode())
            .isTrue();

        mockMvc.perform(get("/api/v1/openapi/swagger-config")
                .cookie(sessionCookie(sessionToken)))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(jsonPath("$.url").value("/api/v1/openapi"))
            .andExpect(jsonPath("$.configUrl").value("/api/v1/openapi/swagger-config"));

        mockMvc.perform(get("/api/v1/swagger-ui.html")
                .cookie(sessionCookie(sessionToken)))
            .andExpect(status().isFound())
            .andExpect(header().string(
                HttpHeaders.LOCATION,
                org.hamcrest.Matchers.containsString("/api/v1/swagger-ui/index.html")));

        mockMvc.perform(get("/api/v1/swagger-ui/index.html")
                .cookie(sessionCookie(sessionToken)))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(header().string("X-Frame-Options", "DENY"))
            .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                .contains("./swagger-initializer.js"));

        mockMvc.perform(get("/api/v1/swagger-ui/swagger-initializer.js")
                .cookie(sessionCookie(sessionToken)))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                .contains("\"/api/v1/openapi/swagger-config\""));

        mockMvc.perform(get("/api/v1/swagger-ui/swagger-ui-bundle.js")
                .cookie(sessionCookie(sessionToken)))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(result -> assertThat(result.getResponse().getContentLength()).isPositive());
    }

    @Test
    void generatedContractMatchesVersionedSnapshot() throws Exception {
        String sessionToken = createActiveSession();

        MvcResult result = mockMvc.perform(get("/api/v1/openapi")
                .cookie(sessionCookie(sessionToken)))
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

    private String createActiveSession() {
        UUID userId = UUID.randomUUID();
        String email = "openapi-" + userId + "@example.com";
        jdbcTemplate.update(
            "INSERT INTO app.app_user (id, email_normalized, status, created_at, updated_at) "
                + "VALUES (?, ?, 'ACTIVE', now(), now())",
            userId,
            email);
        String rawSessionToken = "openapi-session-" + UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.user_session "
                + "(id, user_id, session_hash, created_at, expires_at, last_seen_at, revoked_at) "
                + "VALUES (?, ?, ?, ?, ?, now(), NULL)",
            UUID.randomUUID(),
            userId,
            sha256(rawSessionToken),
            Timestamp.from(Instant.now().minus(Duration.ofMinutes(1))),
            Timestamp.from(Instant.now().plus(Duration.ofHours(1))));
        return rawSessionToken;
    }

    private static Cookie sessionCookie(String rawSessionToken) {
        return new Cookie(AuthController.SESSION_COOKIE_NAME, rawSessionToken);
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
