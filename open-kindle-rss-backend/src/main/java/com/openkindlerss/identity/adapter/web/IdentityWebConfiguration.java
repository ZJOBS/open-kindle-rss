package com.openkindlerss.identity.adapter.web;

import com.openkindlerss.config.OpenApiProperties;
import com.openkindlerss.identity.application.SessionAuthenticationService;

import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 注册默认受保护的 API 路由、CSRF 拦截器与当前会话参数解析器。
 *
 * <p>默认所有 {@code /api/v1/**} 端点都需要有效会话，仅以下公开端点显式排除：
 * {@code POST /api/v1/auth/magic-link}、{@code POST /api/v1/auth/verify}
 * 以及幂等的 {@code POST /api/v1/auth/logout}。登出仍受 CSRF 校验保护。
 * 当 OpenAPI 显式启用时，文档与 Swagger UI 的只读查看路径也排除在会话校验之外，
 * 但业务端点仍默认受保护；业务模块新增控制器时无需手工调用会话校验。
 *
 * @author zhangjie
 */
@Configuration(proxyBeanMethods = false)
public class IdentityWebConfiguration implements WebMvcConfigurer {

    /**
     * 不要求已认证会话的公开端点。
     */
    static final String[] PUBLIC_ENDPOINTS = {
        "/api/v1/auth/magic-link", "/api/v1/auth/verify", "/api/v1/auth/logout"
    };

    /**
     * 不要求 CSRF 令牌的公开写端点（尚无会话 Cookie）。
     */
    static final String[] CSRF_EXEMPT_ENDPOINTS = {
        "/api/v1/auth/magic-link", "/api/v1/auth/verify"
    };

    private final ObjectProvider<SessionAuthenticationService> sessions;
    private final ObjectProvider<SessionCookies> sessionCookies;
    private final ObjectProvider<OpenApiProperties> openApiProperties;

    public IdentityWebConfiguration(
        ObjectProvider<SessionAuthenticationService> sessions,
        ObjectProvider<SessionCookies> sessionCookies,
        ObjectProvider<OpenApiProperties> openApiProperties) {
        this.sessions = sessions;
        this.sessionCookies = sessionCookies;
        this.openApiProperties = openApiProperties;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 在 Web MVC 切片测试中这些基础 bean 可能不存在；完整应用上下文中始终存在。
        SessionAuthenticationService service = sessions.getIfAvailable();
        SessionCookies cookies = sessionCookies.getIfAvailable();
        if (service == null || cookies == null) {
            return;
        }
        List<String> authExemptEndpoints = new ArrayList<>(List.of(PUBLIC_ENDPOINTS));
        OpenApiProperties openApi = openApiProperties.getIfAvailable();
        if (openApi != null) {
            authExemptEndpoints.addAll(openApi.getAnonymousViewPatterns());
        }
        registry.addInterceptor(new AuthInterceptor(service, cookies))
            .addPathPatterns("/api/v1/**")
            .excludePathPatterns(authExemptEndpoints.toArray(String[]::new))
            .order(0);
        registry.addInterceptor(new CsrfInterceptor(cookies))
            .addPathPatterns("/api/v1/**")
            .excludePathPatterns(CSRF_EXEMPT_ENDPOINTS)
            .order(1);
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(new CurrentSessionArgumentResolver());
    }
}
