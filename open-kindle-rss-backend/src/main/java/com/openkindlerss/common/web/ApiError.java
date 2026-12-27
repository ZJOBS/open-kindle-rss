package com.openkindlerss.common.web;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 可公开展示且安全的 API 错误响应体。字段中绝不放入敏感凭据、堆栈信息或上游细节。
 * @author zhangjie
 */
@Schema(description = "统一 API 错误对象")
public record ApiError(
    @Schema(description = "稳定错误码，例如 UNAUTHENTICATED 或 VALIDATION_ERROR") String code,
    @Schema(description = "可公开展示的错误说明") String message,
    @Schema(description = "用于关联日志的请求 ID，同时通过 X-Request-Id 响应头返回") String requestId,
    @Schema(description = "客户端是否可安全重试") boolean retryable) {
}
