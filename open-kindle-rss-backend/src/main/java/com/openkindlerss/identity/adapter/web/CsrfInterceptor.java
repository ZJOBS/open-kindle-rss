package com.openkindlerss.identity.adapter.web;

import com.openkindlerss.common.web.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 对携带会话 Cookie 的写请求校验 CSRF 令牌。
 *
 * <p>仅 POST/PUT/PATCH/DELETE 需要校验；公开的登录请求端点由配置排除。
 * 没有会话 Cookie 的请求交给控制器处理（例如无 Cookie 的幂等登出）；
 * 受保护端点的未认证请求会先被 {@link AuthInterceptor} 拒绝。
 *
 * @author zhangjie
 */
public class CsrfInterceptor implements HandlerInterceptor {

    private static final Set<String> UNSAFE_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

    private final SessionCookies sessionCookies;

    public CsrfInterceptor(SessionCookies sessionCookies) {
        this.sessionCookies = sessionCookies;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!UNSAFE_METHODS.contains(request.getMethod().toUpperCase(java.util.Locale.ROOT))) {
            return true;
        }

        var rawSessionToken = sessionCookies.read(request);
        if (rawSessionToken.isEmpty()) {
            return true;
        }

        String expected = CsrfTokens.derive(rawSessionToken.get());
        String provided = request.getHeader(CsrfTokens.HEADER_NAME);
        if (!CsrfTokens.matches(expected, provided)) {
            throw new ApiException(
                HttpStatus.FORBIDDEN, "CSRF_FAILED", "CSRF validation failed.", false);
        }
        return true;
    }
}
