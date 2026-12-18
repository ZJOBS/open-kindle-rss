package com.openkindlerss.common.web;

import org.springframework.http.HttpStatus;

/**
 * 可预期的 API 失败，携带可安全展示的错误信息。内部细节必须单独记录日志，绝不传入此处。
 *
 * @author zhangjie
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final boolean retryable;
    private final Long retryAfterSeconds;

    public ApiException(HttpStatus status, String code, String message) {
        this(status, code, message, false, null);
    }

    public ApiException(HttpStatus status, String code, String message, boolean retryable) {
        this(status, code, message, retryable, null);
    }

    public ApiException(
        HttpStatus status, String code, String message, boolean retryable, Long retryAfterSeconds) {
        super(message);
        if (retryAfterSeconds != null && retryAfterSeconds <= 0) {
            throw new IllegalArgumentException("retryAfterSeconds must be positive");
        }
        this.status = status;
        this.code = code;
        this.retryable = retryable;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    public boolean isRetryable() {
        return retryable;
    }

    public Long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
