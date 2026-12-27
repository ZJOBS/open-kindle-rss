package com.openkindlerss.config;

import jakarta.annotation.PostConstruct;

import java.util.List;
import java.util.regex.Pattern;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * OpenAPI 3 描述与 Swagger UI 配置，对应 {@code application.yaml} 中的 {@code openapi.*}。
 *
 * <p>默认关闭；启用后文档端点仍必须位于 {@code /api/v1/} 命名空间下，避免独立挂载到
 * 非受控路径；按用户要求，显式启用时文档与 Swagger UI 只读入口允许匿名查看，但业务
 * API 仍由全局会话认证与 CSRF 拦截保护。
 *
 * @author zhangjie
 */
@ConfigurationProperties(prefix = "openapi")
public class OpenApiProperties {

    /**
     * 仅允许位于 {@code /api/v1/} 下、由路径段组成且不含空白、查询串或遍历段的路径。
     */
    private static final Pattern API_PATH =
        Pattern.compile("^/api/v1/[A-Za-z0-9][A-Za-z0-9._-]*(?:/[A-Za-z0-9][A-Za-z0-9._-]*)*$");

    /** 是否挂载 OpenAPI 描述与 Swagger UI；默认关闭。 */
    private boolean enabled;

    /** OpenAPI 3 JSON 文档路径，默认 {@code /api/v1/openapi}。 */
    private String apiDocsPath = "/api/v1/openapi";

    /** Swagger UI 入口路径，默认 {@code /api/v1/swagger-ui.html}。 */
    private String swaggerUiPath = "/api/v1/swagger-ui.html";

    @PostConstruct
    void validate() {
        validateApiPath("openapi.api-docs-path", apiDocsPath);
        validateApiPath("openapi.swagger-ui-path", swaggerUiPath);
        if (apiDocsPath.equals(swaggerUiPath)) {
            throw new IllegalArgumentException(
                "openapi.api-docs-path and openapi.swagger-ui-path must be different");
        }
    }

    private static void validateApiPath(String property, String path) {
        if (path == null || !API_PATH.matcher(path).matches()) {
            throw new IllegalArgumentException(
                property + " must be a path below /api/v1/ and must not contain traversal or special characters");
        }
    }

    /**
     * 显式启用后允许匿名只读查看的文档与 Swagger UI 路径（用于从认证拦截中排除）。
     *
     * <p>默认关闭时不返回任何路径。开启时仅包含 OpenAPI JSON/YAML、springdoc 配置、
     * Swagger UI 入口与 springdoc 派生的只读静态资源；业务 API 路径不会列入。
     *
     * @return 认证拦截排除路径列表；未启用时为空
     */
    public List<String> getAnonymousViewPatterns() {
        if (!enabled) {
            return List.of();
        }
        String swaggerUiDirectory = swaggerUiPath.substring(0, swaggerUiPath.lastIndexOf('/'));
        return List.of(
            apiDocsPath,
            apiDocsPath + "/**",
            apiDocsPath + ".yaml",
            swaggerUiPath,
            swaggerUiDirectory + "/swagger-ui/**");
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
