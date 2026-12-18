package com.openkindlerss.identity.adapter.web;

import com.openkindlerss.config.AppProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

import java.time.Duration;
import java.util.Optional;

import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * 读写会话 Cookie：只暴露 HttpOnly Cookie，并根据公开地址协议决定是否带 Secure。
 *
 * @author zhangjie
 */
@Component
public class SessionCookies {

    public static final String COOKIE_NAME = "okr_session";

    private final AppProperties properties;

    public SessionCookies(AppProperties properties) {
        this.properties = properties;
    }

    /**
     * 为原始会话令牌生成新的会话 Cookie。
     */
    public ResponseCookie create(String rawSessionToken) {
        return base(rawSessionToken)
            .maxAge(properties.getSessionTtl())
            .build();
    }

    /**
     * 生成清除会话 Cookie 的响应 Cookie（Max-Age=0）。
     */
    public ResponseCookie clear() {
        return base("")
            .maxAge(Duration.ZERO)
            .build();
    }

    /**
     * 从请求 Cookie 中读取非空的会话令牌。
     */
    public Optional<String> read(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return Optional.empty();
        }
        for (Cookie cookie : cookies) {
            if (COOKIE_NAME.equals(cookie.getName())
                && cookie.getValue() != null
                && !cookie.getValue().isBlank()) {
                return Optional.of(cookie.getValue());
            }
        }
        return Optional.empty();
    }

    private ResponseCookie.ResponseCookieBuilder base(String value) {
        return ResponseCookie.from(COOKIE_NAME, value)
            .httpOnly(true)
            .secure(properties.usesHttpsPublicBaseUrl())
            .sameSite("Lax")
            .path("/");
    }
}
