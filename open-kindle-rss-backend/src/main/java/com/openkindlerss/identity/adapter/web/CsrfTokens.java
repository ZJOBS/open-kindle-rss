package com.openkindlerss.identity.adapter.web;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 基于会话令牌的同步器 CSRF 令牌。
 *
 * <p>令牌由服务端用原始会话令牌做 HMAC-SHA256 派生，只通过已认证响应返回给同源前端，
 * 写在 {@code X-CSRF-Token} 请求头中；不在 Cookie、URL 或日志中出现。
 */
final class CsrfTokens {

    /**
     * CSRF 请求头名称，供前端与拦截器使用。
     */
    static final String HEADER_NAME = "X-CSRF-Token";

    private static final String LABEL = "open-kindle-rss:csrf:v1";
    private static final String ALGORITHM = "HmacSHA256";

    private CsrfTokens() {
    }

    /**
     * 由原始会话令牌派生稳定的 CSRF 令牌。
     */
    static String derive(String rawSessionToken) {
        if (rawSessionToken == null || rawSessionToken.isBlank()) {
            throw new IllegalArgumentException("rawSessionToken must not be blank");
        }
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(rawSessionToken.getBytes(StandardCharsets.UTF_8), ALGORITHM));
            byte[] digest = mac.doFinal(LABEL.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("HMAC-SHA256 is unavailable", exception);
        }
    }

    /**
     * 常量时间比较派生令牌与请求头中的令牌。
     */
    static boolean matches(String expected, String provided) {
        if (expected == null || provided == null || provided.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(
            expected.getBytes(StandardCharsets.UTF_8),
            provided.getBytes(StandardCharsets.UTF_8));
    }
}
