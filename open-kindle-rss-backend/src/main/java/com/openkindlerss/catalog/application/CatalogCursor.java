package com.openkindlerss.catalog.application;

import com.openkindlerss.common.web.ApiException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import org.springframework.http.HttpStatus;

/**
 * 目录分页的 opaque 游标，编码最近一条记录的 {@code (updatedAt, id)} 排序键。
 *
 * <p>游标只包含排序键，不包含用户身份或 secret；客户端不能借此指定任意查询条件。
 *
 * @author zhangjie
 */
public record CatalogCursor(Instant updatedAt, UUID id) {

    private static final String SEPARATOR = "|";

    /**
     * 把排序键编码为 URL 安全的 Base64 字符串。
     */
    public String encode() {
        String raw = updatedAt + SEPARATOR + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 解析客户端游标；格式错误统一返回 400，不泄露内部解析细节。
     */
    public static CatalogCursor decode(String encoded) {
        if (encoded == null || encoded.isBlank() || encoded.length() > 512) {
            throw invalidCursor();
        }
        try {
            String raw = new String(
                Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
            int separator = raw.indexOf(SEPARATOR);
            if (separator <= 0 || separator == raw.length() - 1) {
                throw invalidCursor();
            }
            return new CatalogCursor(
                Instant.parse(raw.substring(0, separator)),
                UUID.fromString(raw.substring(separator + 1)));
        } catch (IllegalArgumentException exception) {
            throw invalidCursor();
        }
    }

    private static ApiException invalidCursor() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CURSOR", "Pagination cursor is invalid.");
    }
}
