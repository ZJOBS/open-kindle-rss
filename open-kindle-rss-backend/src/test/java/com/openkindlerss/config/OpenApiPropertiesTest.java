package com.openkindlerss.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * OpenAPI 配置路径与开关校验单元测试。
 */
class OpenApiPropertiesTest {

    @Test
    void defaultsAreDisabledAndUseProtectedPaths() {
        OpenApiProperties properties = new OpenApiProperties();

        assertThat(properties.isEnabled()).isFalse();
        assertThat(properties.getApiDocsPath()).isEqualTo("/api/v1/openapi");
        assertThat(properties.getSwaggerUiPath()).isEqualTo("/api/v1/swagger-ui.html");
        assertThatCode(properties::validate).doesNotThrowAnyException();
    }

    @Test
    void customProtectedPathsPassValidation() {
        OpenApiProperties properties = new OpenApiProperties();
        properties.setEnabled(true);
        properties.setApiDocsPath("/api/v1/docs/openapi.json");
        properties.setSwaggerUiPath("/api/v1/docs/swagger-ui.html");

        assertThatCode(properties::validate).doesNotThrowAnyException();
    }

    @Test
    void pathsOutsideProtectedPrefixOrWithUnsafeSyntaxAreRejected() {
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
