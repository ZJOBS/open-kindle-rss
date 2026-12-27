package com.openkindlerss.config;

import jakarta.annotation.PostConstruct;

import java.util.regex.Pattern;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * OpenAPI 3 描述与 Swagger UI 配置，对应 {@code application.yaml} 中的 {@code openapi.*}。
 *
 * <p>默认关闭；启用后文档端点仍必须位于受全局会话认证保护的 {@code /api/v1/} 路径下，
 * 避免独立挂载到公开路径。原版无对应行为，属于本项目安全配置。
 *
 * @author zhangjie
 */
@ConfigurationProperties(prefix = "openapi")
public class OpenApiProperties {

    /**
     * 仅允许位于 {@code /api/v1/} 下、由路径段组成且不含空白、查询串或遍历段的路径。
     */
    private static final Pattern PROTECTED_PATH =
        Pattern.compile("^/api/v1/[A-Za-z0-9][A-Za-z0-9._-]*(?:/[A-Za-z0-9][A-Za-z0-9._-]*)*$");

    /** 是否挂载 OpenAPI 描述与 Swagger UI；默认关闭。 */
    private boolean enabled;

    /** OpenAPI 3 JSON 文档路径，默认 {@code /api/v1/openapi}。 */
    private String apiDocsPath = "/api/v1/openapi";

    /** Swagger UI 入口路径，默认 {@code /api/v1/swagger-ui.html}。 */
    private String swaggerUiPath = "/api/v1/swagger-ui.html";

    @PostConstruct
    void validate() {
        validateProtectedPath("openapi.api-docs-path", apiDocsPath);
        validateProtectedPath("openapi.swagger-ui-path", swaggerUiPath);
        if (apiDocsPath.equals(swaggerUiPath)) {
            throw new IllegalArgumentException(
                "openapi.api-docs-path and openapi.swagger-ui-path must be different");
        }
    }

    private static void validateProtectedPath(String property, String path) {
        if (path == null || !PROTECTED_PATH.matcher(path).matches()) {
            throw new IllegalArgumentException(
                property + " must be a path below /api/v1/ and must not contain traversal or special characters");
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getApiDocsPath() {
        return apiDocsPath;
    }

    public void setApiDocsPath(String apiDocsPath) {
        this.apiDocsPath = apiDocsPath;
    }

    public String getSwaggerUiPath() {
        return swaggerUiPath;
    }

    public void setSwaggerUiPath(String swaggerUiPath) {
        this.swaggerUiPath = swaggerUiPath;
    }
}
