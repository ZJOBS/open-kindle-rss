package com.openkindlerss.delivery.application;

import com.openkindlerss.common.web.ApiException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import org.springframework.http.HttpStatus;

/**
 * 批次列表分页的 opaque 游标，编码排序键 {@code (created_at, batch_id)}。
 *
 * <p>游标只包含排序键，不包含用户身份或 secret；解码失败统一返回 400 {@code INVALID_CURSOR}。
 *
 * @param createdAt 批次创建时间（UTC）
 * @param id        批次主键
 * @author zhangjie
 */
public record DeliveryBatchCursor(Instant createdAt, UUID id) {

    private static final String SEPARATOR = "|";

    /**
     * 编码当前游标为 URL 安全的 Base64 字符串。
     */
    public String encode() {
        String raw = createdAt + SEPARATOR + id;
        return Base64.getUrlEncoder().withoutPadding()
            .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 解析客户端游标；任何格式问题都映射为 400，不泄露内部解析细节。
     */
    public static DeliveryBatchCursor decode(String encoded) {
        if (encoded == null || encoded.isBlank() || encoded.length() > 512) {
            throw invalidCursor();
        }
        try {
            String raw = new String(
                Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
            int separator = raw.indexOf(SEPARATOR);
            if (separator <= 0 || separator != raw.lastIndexOf(SEPARATOR)) {
                throw invalidCursor();
            }
            Instant createdAt = Instant.parse(raw.substring(0, separator));
            UUID id = UUID.fromString(raw.substring(separator + 1));
            return new DeliveryBatchCursor(createdAt, id);
        } catch (ApiException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw invalidCursor();
        }
    }

    private static ApiException invalidCursor() {
        return new ApiException(
            HttpStatus.BAD_REQUEST,
            "INVALID_CURSOR",
            "Cursor is invalid.",
            false);
    }
}
