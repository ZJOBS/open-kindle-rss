package com.openkindlerss.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.util.regex.Pattern;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 为所有后端响应附加基础安全响应头；API 响应禁止浏览器缓存。
 *
 * <p>受保护 EPUB 下载端点统一使用 {@code private, no-store}，禁止共享缓存保存受保护文件；
 * 其余 API 使用 {@code no-store}。
 *
 * @author zhangjie
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class SecurityHeadersFilter extends OncePerRequestFilter {

    private static final Pattern EPUB_DOWNLOAD_PATH =
        Pattern.compile("^/api/v1/delivery/batches/[^/]+/download$");

    @Override
    protected void doFilterInternal(
        HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
        throws ServletException, IOException {
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "DENY");
        if (request.getRequestURI().startsWith("/api/")) {
            response.setHeader(
                HttpHeaders.CACHE_CONTROL,
                isEpubDownload(request) ? "private, no-store" : "no-store");
        }
        filterChain.doFilter(request, response);
    }

    private static boolean isEpubDownload(HttpServletRequest request) {
        return "GET".equalsIgnoreCase(request.getMethod())
            && EPUB_DOWNLOAD_PATH.matcher(request.getRequestURI()).matches();
    }
}
