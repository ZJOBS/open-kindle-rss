package com.openkindlerss.common.web;

import org.springframework.http.HttpStatus;

/**
 * 可预期的 API 失败，携带可安全展示的错误信息。内部细节必须单独记录日志，绝不传入此处。
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final boolean retryable;

    public ApiException(HttpStatus status, String code, String message) {
        this(status, code, message, false);
    }

    public ApiException(HttpStatus status, String code, String message, boolean retryable) {
        super(message);
        this.status = status;
        this.code = code;
        this.retryable = retryable;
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
}
