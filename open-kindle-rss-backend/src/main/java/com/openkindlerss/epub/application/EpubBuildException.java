package com.openkindlerss.epub.application;

/**
 * EPUB 生成失败异常，携带可持久化的稳定错误码。
 *
 * <p>错误消息不包含正文、远程响应或内部文件路径；调用方可将 {@link #errorCode()}
 * 写入批次 {@code last_error_code}。
 *
 * @author zhangjie
 */
public class EpubBuildException extends RuntimeException {

    private final String errorCode;

    public EpubBuildException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public EpubBuildException(String errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    /**
     * 稳定错误码，例如 {@code EPUB_TOO_LARGE} 或 {@code EPUB_LIMIT_EXCEEDED}。
     */
    public String errorCode() {
        return errorCode;
    }
}
