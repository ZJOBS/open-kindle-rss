package com.openkindlerss.common.web;

/**
 * Public, display-safe API error payload. Never put secrets, stack traces, or upstream details in these fields.
 */
public record ApiError(String code, String message, String requestId, boolean retryable) {
}
