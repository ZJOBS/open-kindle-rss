package com.openkindlerss.mail.application;

/**
 * 待发送邮件内容，可选携带附件。
 *
 * <p>为避免敏感信息进入日志，{@code toString()} 不输出完整收件地址、正文或附件内容。
 * 适配器发送成功后可写入 SMTP 返回的 Message-ID，供投递尝试审计；该值不是 secret。
 *
 * @author zhangjie
 */
public final class MailMessage {

    private final String from;
    private final String to;
    private final String subject;
    private final String text;
    private final MailAttachment attachment;
    private volatile String smtpMessageId;

    /**
     * 创建纯文本邮件（兼容 magic link 登录邮件等无附件场景）。
     */
    public MailMessage(String from, String to, String subject, String text) {
        this(from, to, subject, text, null);
    }

    /**
     * 创建可选附带单个附件的邮件。
     */
    public MailMessage(
        String from, String to, String subject, String text, MailAttachment attachment) {
        this.from = from;
        this.to = to;
        this.subject = subject;
        this.text = text;
        this.attachment = attachment;
    }

    public String from() {
        return from;
    }

    public String to() {
        return to;
    }

    public String subject() {
        return subject;
    }

    public String text() {
        return text;
    }

    public MailAttachment attachment() {
        return attachment;
    }

    /**
     * 返回 SMTP 适配器发送成功后记录的 Message-ID；尚未发送或服务未返回时为 null。
     */
    public String smtpMessageId() {
        return smtpMessageId;
    }

    /**
     * 记录 SMTP 返回的 Message-ID；仅保留可打印 ASCII 且去除首尾空白，不保存会话或 secret。
     */
    public void recordSmtpMessageId(String messageId) {
        if (messageId == null) {
            this.smtpMessageId = null;
            return;
        }
        String trimmed = messageId.strip();
        if (trimmed.isEmpty()
            || trimmed.length() > 998
            || trimmed.chars().anyMatch(ch -> Character.isISOControl(ch))) {
            this.smtpMessageId = null;
            return;
        }
        this.smtpMessageId = trimmed;
    }

    @Override
    public String toString() {
        return "MailMessage[to=<redacted>, subject=" + subject
            + ", attachment=" + (attachment == null ? "none" : attachment.fileName()) + "]";
    }
}
