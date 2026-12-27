package com.openkindlerss.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * springdoc 配置与 openapi.* 一致性校验单元测试，防止绕过默认关闭和受保护路径约束。
 */
class OpenApiSpringdocAlignmentConfigurationTest {

    @Test
    void alignedDisabledAndEnabledSettingsPass() {
        assertThatCode(() -> OpenApiSpringdocAlignmentConfiguration.verify(
            false, "false", "/api/v1/openapi", "false", "/api/v1/swagger-ui.html",
            "/api/v1/openapi", "/api/v1/swagger-ui.html"))
            .doesNotThrowAnyException();

        assertThatCode(() -> OpenApiSpringdocAlignmentConfiguration.verify(
            true, " true ", "/api/v1/docs/openapi.json", "TRUE", "/api/v1/docs/ui.html",
            "/api/v1/docs/openapi.json", "/api/v1/docs/ui.html"))
            .doesNotThrowAnyException();
    }

    @Test
    void bypassingOpenApiSwitchWithDirectSpringdocSwitchIsRejected() {
        assertThatThrownBy(() -> OpenApiSpringdocAlignmentConfiguration.verify(
            false, "true", "/api/v1/openapi", "true", "/api/v1/swagger-ui.html",
            "/api/v1/openapi", "/api/v1/swagger-ui.html"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("must match openapi.enabled");

        assertThatThrownBy(() -> OpenApiSpringdocAlignmentConfiguration.verify(
            true, null, "/api/v1/openapi", "true", "/api/v1/swagger-ui.html",
            "/api/v1/openapi", "/api/v1/swagger-ui.html"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("must match openapi.enabled");

        assertThatThrownBy(() -> OpenApiSpringdocAlignmentConfiguration.verify(
            true, "true", "/api/v1/openapi", "false", "/api/v1/swagger-ui.html",
            "/api/v1/openapi", "/api/v1/swagger-ui.html"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("must match openapi.enabled");
    }

    @Test
    void bypassingOpenApiPathValidationWithDirectSpringdocPathIsRejected() {
        assertThatThrownBy(() -> OpenApiSpringdocAlignmentConfiguration.verify(
            true, "true", "/v3/api-docs", "true", "/api/v1/swagger-ui.html",
            "/api/v1/openapi", "/api/v1/swagger-ui.html"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("must match openapi.* paths");

        assertThatThrownBy(() -> OpenApiSpringdocAlignmentConfiguration.verify(
            false, "false", "/api/v1/openapi", "false", "/swagger-ui.html",
            "/api/v1/openapi", "/api/v1/swagger-ui.html"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("must match openapi.* paths");
    }
}
