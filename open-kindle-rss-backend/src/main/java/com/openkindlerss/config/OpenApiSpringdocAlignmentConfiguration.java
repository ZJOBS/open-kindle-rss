package com.openkindlerss.config;

import java.util.Objects;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * 校验 springdoc 运行配置始终与 {@code openapi.*} 对齐。
 *
 * <p>springdoc 自身也支持 {@code springdoc.api-docs.*}/{@code springdoc.swagger-ui.*}
 * 独立配置；若绕过 {@code openapi.enabled} 或受保护路径校验直接开启/改路径，可能把文档
 * 暴露到认证拦截范围之外。这里在启动时拒绝不一致配置，确保唯一受控入口是 {@code openapi.*}。
 */
@Configuration(proxyBeanMethods = false)
class OpenApiSpringdocAlignmentConfiguration {

    @Bean
    InitializingBean openApiSpringdocAlignment(OpenApiProperties openApi, Environment environment) {
        return () -> verify(
            openApi.isEnabled(),
            environment.getProperty("springdoc.api-docs.enabled"),
            environment.getProperty("springdoc.api-docs.path"),
            environment.getProperty("springdoc.swagger-ui.enabled"),
            environment.getProperty("springdoc.swagger-ui.path"),
            openApi.getApiDocsPath(),
            openApi.getSwaggerUiPath());
    }

    static void verify(
        boolean openApiEnabled,
        String springdocApiDocsEnabled,
        String springdocApiDocsPath,
        String springdocSwaggerUiEnabled,
        String springdocSwaggerUiPath,
        String openApiApiDocsPath,
        String openApiSwaggerUiPath) {

        String expectedEnabled = Boolean.toString(openApiEnabled);
        if (!expectedEnabled.equalsIgnoreCase(trim(springdocApiDocsEnabled))
            || !expectedEnabled.equalsIgnoreCase(trim(springdocSwaggerUiEnabled))) {
            throw new IllegalStateException(
                "springdoc.api-docs.enabled and springdoc.swagger-ui.enabled must match openapi.enabled; "
                    + "configure OPENAPI_ENABLED instead of SPRINGDOC_* switches");
        }
        if (!Objects.equals(trim(springdocApiDocsPath), openApiApiDocsPath)
            || !Objects.equals(trim(springdocSwaggerUiPath), openApiSwaggerUiPath)) {
            throw new IllegalStateException(
                "springdoc.api-docs.path and springdoc.swagger-ui.path must match openapi.* paths; "
                    + "configure OPENAPI_API_DOCS_PATH/OPENAPI_SWAGGER_UI_PATH instead of SPRINGDOC_* paths");
        }
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }
}
