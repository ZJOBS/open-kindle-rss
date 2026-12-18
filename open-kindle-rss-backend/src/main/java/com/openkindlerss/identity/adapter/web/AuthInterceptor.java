package com.openkindlerss.identity.adapter.web;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.identity.application.AuthenticatedSession;
import com.openkindlerss.identity.application.SessionAuthenticationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 默认保护 {@code /api/v1/**} 的认证拦截器；公开端点由配置显式排除。
 *
 * <p>认证成功后把 {@link AuthenticatedSession} 放入请求属性，供
 * {@link CurrentSessionArgumentResolver} 注入到控制器参数中。
 *
 * @author zhangjie
 */
public class AuthInterceptor implements HandlerInterceptor {

    /**
     * 当前会话在请求属性中的键名。
     */
    public static final String CURRENT_SESSION_ATTRIBUTE = AuthInterceptor.class.getName() + ".session";

    /**
     * 未认证错误文案，与旧版手工会话校验保持一致。
     */
    static final String AUTHENTICATION_REQUIRED_MESSAGE = "Authentication is required.";

    private final SessionAuthenticationService sessions;
    private final SessionCookies sessionCookies;

    public AuthInterceptor(SessionAuthenticationService sessions, SessionCookies sessionCookies) {
        this.sessions = sessions;
        this.sessionCookies = sessionCookies;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        AuthenticatedSession session = sessionCookies.read(request)
            .flatMap(sessions::authenticate)
            .orElseThrow(AuthInterceptor::unauthenticated);
        request.setAttribute(CURRENT_SESSION_ATTRIBUTE, session);
        return true;
    }

    static ApiException unauthenticated() {
        return new ApiException(
            HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", AUTHENTICATION_REQUIRED_MESSAGE);
    }
}
