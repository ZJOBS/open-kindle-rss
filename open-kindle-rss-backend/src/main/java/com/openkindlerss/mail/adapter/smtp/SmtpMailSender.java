package com.openkindlerss.mail.adapter.smtp;

import com.openkindlerss.mail.application.MailAttachment;
import com.openkindlerss.mail.application.MailDeliveryException;
import com.openkindlerss.mail.application.MailMessage;
import com.openkindlerss.mail.application.MailSender;

import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.MessagingException;
import jakarta.mail.SendFailedException;
import jakarta.mail.internet.MimeMessage;

import java.io.EOFException;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Spring Mail SMTP 适配器。
 *
 * <p>发送前校验发件人/收件人/主题不含控制字符和 CR/LF 头注入；带 EPUB 附件时使用
 * UTF-8 MIME 多部分邮件并通过流式资源写入附件，不把附件内容拼成字符串。异常被归类为：
 * SMTP 明确拒绝或认证失败（{@code MAIL_SEND_REJECTED}）、发送前确定未发出的失败
 * （{@code MAIL_SEND_FAILED}）、连接中断或超时导致结果不确定（{@code MAIL_SEND_UNCERTAIN}）。
 * 未配置 SMTP 或发件/收件地址缺失时抛出 {@code MAIL_NOT_CONFIGURED}。异常消息与日志不包含
 * 收件地址、正文、附件或 SMTP 密码。
 *
 * @author zhangjie
 */
@Component
public class SmtpMailSender implements MailSender {

    private static final String CODE_NOT_CONFIGURED = "MAIL_NOT_CONFIGURED";
    private static final String CODE_SEND_REJECTED = "MAIL_SEND_REJECTED";
    private static final String CODE_SEND_FAILED = "MAIL_SEND_FAILED";
    private static final String CODE_SEND_UNCERTAIN = "MAIL_SEND_UNCERTAIN";

    private final ObjectProvider<JavaMailSender> mailSenderProvider;

    public SmtpMailSender(ObjectProvider<JavaMailSender> mailSenderProvider) {
        this.mailSenderProvider = mailSenderProvider;
    }

    @Override
    public void send(MailMessage message) {
        if (message == null) {
            throw new MailDeliveryException(CODE_SEND_FAILED);
        }
        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        if (mailSender == null
            || !StringUtils.hasText(message.from())
            || !StringUtils.hasText(message.to())) {
            throw new MailDeliveryException(CODE_NOT_CONFIGURED);
        }
        if (mailSender instanceof JavaMailSenderImpl implementation
            && !StringUtils.hasText(implementation.getHost())) {
            throw new MailDeliveryException(CODE_NOT_CONFIGURED);
        }
        validateHeaderValue(message.from(), "from");
        validateHeaderValue(message.to(), "to");
        validateHeaderValue(message.subject(), "subject");
        if (message.subject() == null || message.subject().length() > 998) {
            throw new MailDeliveryException(CODE_SEND_FAILED);
        }
        MailAttachment attachment = message.attachment();
        String text = message.text() == null ? "" : message.text();

        MimeMessage mimeMessage;
        try {
            mimeMessage = mailSender.createMimeMessage();
            if (mimeMessage == null) {
                throw new MailDeliveryException(CODE_NOT_CONFIGURED);
            }
            MimeMessageHelper helper = new MimeMessageHelper(
                mimeMessage,
                attachment != null,
                StandardCharsets.UTF_8.name());
            helper.setFrom(message.from());
            helper.setTo(message.to());
            helper.setSubject(message.subject());
            helper.setText(text, false);
            if (attachment != null) {
                helper.addAttachment(
                    attachment.fileName(),
                    new ByteArrayResource(attachment.bytes()),
                    attachment.contentType());
            }
            mimeMessage.saveChanges();
        } catch (MailDeliveryException exception) {
            throw exception;
        } catch (MessagingException | IllegalArgumentException exception) {
            throw new MailDeliveryException(CODE_SEND_FAILED, exception);
        } catch (RuntimeException exception) {
            throw new MailDeliveryException(CODE_SEND_FAILED, exception);
        }

        try {
            mailSender.send(mimeMessage);
        } catch (MailException exception) {
            throw translate(exception);
        } catch (RuntimeException exception) {
            // 发送调用内部抛出的未知运行时错误无法判定 SMTP 是否已接受，按不确定处理。
            throw new MailDeliveryException(CODE_SEND_UNCERTAIN, exception);
        }
        try {
            message.recordSmtpMessageId(mimeMessage.getMessageID());
        } catch (MessagingException exception) {
            message.recordSmtpMessageId(null);
        }
    }

    private static void validateHeaderValue(String value, String field) {
        if (value == null || value.isBlank() || value.length() > 998) {
            throw new MailDeliveryException(CODE_SEND_FAILED);
        }
        for (int index = 0; index < value.length(); index++) {
            char ch = value.charAt(index);
            if (ch == '\r' || ch == '\n' || Character.isISOControl(ch)) {
                throw new MailDeliveryException(CODE_SEND_FAILED);
            }
        }
    }

    private static MailDeliveryException translate(MailException exception) {
        if (exception instanceof MailAuthenticationException) {
            return new MailDeliveryException(CODE_SEND_REJECTED, exception);
        }
        if (exception instanceof MailPreparationException
            || exception instanceof MailParseException) {
            return new MailDeliveryException(CODE_SEND_FAILED, exception);
        }
        boolean explicitRejection = false;
        boolean connectFailure = false;
        boolean uncertain = false;
        boolean genericIOException = false;
        for (Throwable cause : causes(exception)) {
            if (cause instanceof AuthenticationFailedException
                || cause instanceof SendFailedException
                || cause instanceof jakarta.mail.internet.AddressException
                || cause.getClass().getName().endsWith(".SMTPSendFailedException")) {
                explicitRejection = true;
            } else if (cause instanceof SocketTimeoutException
                || cause instanceof InterruptedIOException
                || cause instanceof EOFException) {
                uncertain = true;
            } else if (cause instanceof ConnectException
                || cause instanceof UnknownHostException
                || cause instanceof NoRouteToHostException) {
                connectFailure = true;
            } else if (cause instanceof SocketException) {
                uncertain = true;
            } else if (cause instanceof java.io.IOException) {
                genericIOException = true;
            } else if (cause.getClass().getName().endsWith("MailConnectException")) {
                connectFailure = true;
            }
        }
        if (explicitRejection) {
            return new MailDeliveryException(CODE_SEND_REJECTED, exception);
        }
        if (uncertain || genericIOException) {
            return new MailDeliveryException(CODE_SEND_UNCERTAIN, exception);
        }
        if (connectFailure) {
            return new MailDeliveryException(CODE_SEND_FAILED, exception);
        }
        if (exception instanceof MailSendException) {
            // 无明确 SMTP 应答且无法确认是否已提交时保守归为不确定，避免自动重发造成重复。
            return new MailDeliveryException(CODE_SEND_UNCERTAIN, exception);
        }
        return new MailDeliveryException(CODE_SEND_FAILED, exception);
    }

    private static Iterable<Throwable> causes(Throwable root) {
        ArrayDeque<Throwable> queue = new ArrayDeque<>();
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        queue.add(root);
        java.util.List<Throwable> ordered = new java.util.ArrayList<>();
        while (!queue.isEmpty() && ordered.size() < 64) {
            Throwable current = queue.removeFirst();
            if (current == null || !visited.add(current)) {
                continue;
            }
            ordered.add(current);
            if (current.getCause() != null && current.getCause() != current) {
                queue.addLast(current.getCause());
            }
            if (current instanceof MessagingException messagingException
                && messagingException.getNextException() != null
                && messagingException.getNextException() != current) {
                queue.addLast(messagingException.getNextException());
            }
        }
        return ordered;
    }
}
