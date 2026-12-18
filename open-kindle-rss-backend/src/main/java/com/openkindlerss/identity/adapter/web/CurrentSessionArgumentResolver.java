package com.openkindlerss.identity.adapter.web;

import com.openkindlerss.identity.application.AuthenticatedSession;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * 把 {@link AuthInterceptor} 认证出的当前会话注入控制器方法参数。
 *
 * @author zhangjie
 */
public class CurrentSessionArgumentResolver implements HandlerMethodArgumentResolver {

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return AuthenticatedSession.class.equals(parameter.getParameterType());
    }

    @Override
    public Object resolveArgument(
        MethodParameter parameter,
        ModelAndViewContainer mavContainer,
        NativeWebRequest webRequest,
        WebDataBinderFactory binderFactory) {
        Object session = webRequest.getAttribute(
            AuthInterceptor.CURRENT_SESSION_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        if (session instanceof AuthenticatedSession authenticatedSession) {
            return authenticatedSession;
        }
        throw AuthInterceptor.unauthenticated();
    }
}
