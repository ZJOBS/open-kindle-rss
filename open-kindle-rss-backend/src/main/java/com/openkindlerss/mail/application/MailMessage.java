package com.openkindlerss.mail.application;

/**
 * @author zhangjie
 */
public record MailMessage(String from, String to, String subject, String text) {

    @Override
    public String toString() {
        return "MailMessage[to=<redacted>, subject=" + subject + "]";
    }
}
