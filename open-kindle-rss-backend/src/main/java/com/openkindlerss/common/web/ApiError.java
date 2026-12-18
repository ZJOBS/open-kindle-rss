package com.openkindlerss.common.web;

/**
 * 可公开展示且安全的 API 错误响应体。字段中绝不放入 secret、堆栈信息或上游细节。
 * @author zhangjie
 */
public record ApiError(String code, String message, String requestId, boolean retryable) {
}
