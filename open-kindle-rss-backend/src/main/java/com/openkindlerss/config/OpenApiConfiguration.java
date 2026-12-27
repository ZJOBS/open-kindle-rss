package com.openkindlerss.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 仅当 {@code openapi.enabled=true} 时补充 OpenAPI 元数据与认证/CSRF 契约说明。
 *
 * <p>文档端点路径由 springdoc 配置固定挂载在 {@code /api/v1/**}，由
 * {@code IdentityWebConfiguration} 注册的拦截器统一要求有效会话；本配置不改变
 * 运行期拦截规则，只在生成的契约中标注 Cookie 会话与 CSRF 请求头要求。
 *
 * @author zhangjie
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "openapi", name = "enabled", havingValue = "true")
public class OpenApiConfiguration {

    static final String SESSION_SECURITY_SCHEME = "cookieSession";
    static final String CSRF_HEADER = "X-CSRF-Token";
    static final String API_VERSION = "v1";

    /**
     * 显式公开端点，不要求会话安全方案。
     */
    private static final Set<String> PUBLIC_PATHS = Set.of(
        "/api/v1/auth/magic-link",
        "/api/v1/auth/verify",
        "/api/v1/auth/logout");

    /**
     * 携带会话 Cookie 时必须校验 CSRF 的写方法；登出仅在有 Cookie 时要求。
     */
    private static final Set<PathItem.HttpMethod> CSRF_METHODS = Set.of(
        PathItem.HttpMethod.POST,
        PathItem.HttpMethod.PUT,
        PathItem.HttpMethod.PATCH,
        PathItem.HttpMethod.DELETE);

    @Bean
    OpenAPI openApi() {
        return new OpenAPI()
            .info(new Info()
                .title("Open Kindle RSS API")
                .version(API_VERSION)
                .description(
                    "个人自托管 RSS → EPUB → Kindle 投递服务。除显式公开的认证端点外，"
                        + "所有 /api/v1/** 端点要求有效的 okr_session Cookie 会话；"
                        + "携带会话 Cookie 的 POST/PUT/PATCH/DELETE 请求必须提供匹配的 "
                        + "X-CSRF-Token 请求头（令牌由 /api/v1/auth/verify 或 "
                        + "/api/v1/auth/me 返回）。错误响应统一为 "
                        + "{ \"error\": { \"code\", \"message\", \"requestId\", \"retryable\" } }。"))
            // 使用相对站点根路径，避免契约随请求 Host 或本地测试地址变化。
            .servers(List.of(new Server().url("/").description("当前站点根路径")))
            .components(new Components()
                .addSecuritySchemes(
                    SESSION_SECURITY_SCHEME,
                    new SecurityScheme()
                        .type(SecurityScheme.Type.APIKEY)
                        .in(SecurityScheme.In.COOKIE)
                        .name("okr_session")
                        .description("服务端签发的不透明 HttpResponse Cookie 会话令牌；值不写入文档。")));
    }

    @Bean
    OpenApiCustomizer openApiSecurityCustomizer() {
        return openApi -> {
            if (openApi.getPaths() == null) {
                return;
            }
            openApi.getPaths().forEach((path, pathItem) -> {
                boolean publicPath = PUBLIC_PATHS.contains(path);
                for (Map.Entry<PathItem.HttpMethod, Operation> entry
                    : pathItem.readOperationsMap().entrySet()) {
                    Operation operation = entry.getValue();
                    removeInternalSessionParameter(operation);
                    if (!publicPath) {
                        operation.addSecurityItem(
                            new SecurityRequirement().addList(SESSION_SECURITY_SCHEME));
                    }
                    if (CSRF_METHODS.contains(entry.getKey())
                        && (!publicPath || "/api/v1/auth/logout".equals(path))) {
                        operation.addParametersItem(csrfHeaderParameter(
                            !publicPath));
                    }
                }
            });
            removeInternalSessionSchemas(openApi);
        };
    }

    /**
     * 控制器通过参数解析器接收当前会话，不通过查询参数传入；契约中移除该内部参数。
     */
    private static void removeInternalSessionParameter(Operation operation) {
        if (operation.getParameters() == null) {
            return;
        }
        operation.getParameters().removeIf(parameter ->
            "session".equals(parameter.getName())
                && "query".equals(parameter.getIn())
                && parameter.getSchema() != null
                && parameter.getSchema().get$ref() != null
                && parameter.getSchema().get$ref().endsWith("/AuthenticatedSession"));
    }

    /**
     * 会话对象仅用于服务端解析，不属于公开请求/响应契约。
     */
    private static void removeInternalSessionSchemas(OpenAPI openApi) {
        if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
            return;
        }
        openApi.getComponents().getSchemas().remove("AuthenticatedSession");
        openApi.getComponents().getSchemas().remove("UserAccount");
    }

    private static Parameter csrfHeaderParameter(boolean required) {
        return new Parameter()
            .in("header")
            .name(CSRF_HEADER)
            .required(required)
            .description(required
                ? "与当前 okr_session 会话匹配的 CSRF 令牌。"
                : "携带 okr_session 会话 Cookie 时必填；无 Cookie 的幂等登出可省略。")
            .schema(new StringSchema());
    }
}
