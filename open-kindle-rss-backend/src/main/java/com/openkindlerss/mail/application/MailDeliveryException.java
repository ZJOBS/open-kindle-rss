package com.openkindlerss.mail.application;

/**
 * @author zhangjie
 */
public class MailDeliveryException extends RuntimeException {

    private final String code;

    public MailDeliveryException(String code) {
        super(code);
        this.code = code;
    }

    public MailDeliveryException(String code, Throwable cause) {
        super(code, cause);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
