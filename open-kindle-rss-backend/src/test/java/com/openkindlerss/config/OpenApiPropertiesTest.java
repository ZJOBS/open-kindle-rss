package com.openkindlerss.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * OpenAPI 配置路径、匿名查看路径与开关校验单元测试。
 */
class OpenApiPropertiesTest {

    @Test
    void defaultsAreDisabledAndUseExpectedPaths() {
        OpenApiProperties properties = new OpenApiProperties();

        assertThat(properties.isEnabled()).isFalse();
        assertThat(properties.getApiDocsPath()).isEqualTo("/api/v1/openapi");
        assertThat(properties.getSwaggerUiPath()).isEqualTo("/api/v1/swagger-ui.html");
        assertThat(properties.getAnonymousViewPatterns()).isEmpty();
        assertThatCode(properties::validate).doesNotThrowAnyException();
    }

    @Test
    void customApiPathsPassValidation() {
        OpenApiProperties properties = new OpenApiProperties();
        properties.setEnabled(true);
        properties.setApiDocsPath("/api/v1/docs/openapi.json");
        properties.setSwaggerUiPath("/api/v1/docs/swagger-ui.html");

        assertThatCode(properties::validate).doesNotThrowAnyException();
        assertThat(properties.getAnonymousViewPatterns()).containsExactly(
            "/api/v1/docs/openapi.json",
            "/api/v1/docs/openapi.json/**",
            "/api/v1/docs/openapi.json.yaml",
            "/api/v1/docs/swagger-ui.html",
            "/api/v1/docs/swagger-ui/**");
    }

    @Test
    void enabledExposesOnlyDocumentationAndSwaggerUiReadPatterns() {
        OpenApiProperties properties = new OpenApiProperties();
        properties.setEnabled(true);
        properties.validate();

        assertThat(properties.getAnonymousViewPatterns()).containsExactly(
            "/api/v1/openapi",
            "/api/v1/openapi/**",
            "/api/v1/openapi.yaml",
            "/api/v1/swagger-ui.html",
            "/api/v1/swagger-ui/**");
    }

    @Test
    void pathsOutsideApiPrefixOrWithUnsafeSyntaxAreRejected() {
        assertInvalidApiDocsPath(null);
        assertInvalidApiDocsPath("");
        assertInvalidApiDocsPath("/v3/api-docs");
        assertInvalidApiDocsPath("/api/v1/../swagger");
        assertInvalidApiDocsPath("/api/v1/openapi?x=1");
        assertInvalidApiDocsPath("/api/v1/openapi/");
        assertInvalidApiDocsPath("/api/v1/open api");
        assertInvalidApiDocsPath("/api/v1//openapi");

        OpenApiProperties samePath = new OpenApiProperties();
        samePath.setSwaggerUiPath(samePath.getApiDocsPath());
        assertThatThrownBy(samePath::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("must be different");
    }

    private static void assertInvalidApiDocsPath(String path) {
        OpenApiProperties properties = new OpenApiProperties();
        properties.setApiDocsPath(path);
        assertThatThrownBy(properties::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("api-docs-path");
    }
}
