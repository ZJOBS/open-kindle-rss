package com.openkindlerss.mail.adapter.smtp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.openkindlerss.mail.application.MailAttachment;
import com.openkindlerss.mail.application.MailDeliveryException;
import com.openkindlerss.mail.application.MailMessage;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.SendFailedException;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/**
 * SMTP 适配器纯单元测试：头校验、附件 MIME、未配置与异常分类（不访问网络）。
 */
class SmtpMailSenderTest {

    private static final String SECRET_PASSWORD = "smtp-secret-value-must-not-leak";

    private JavaMailSender javaMailSender;
    private ObjectProvider<JavaMailSender> provider;
    private SmtpMailSender sender;
    private Session session;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        javaMailSender = mock(JavaMailSender.class);
        provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(javaMailSender);
        when(javaMailSender.createMimeMessage()).thenAnswer(
            invocation -> new MimeMessage(session));
        session = Session.getInstance(new Properties());
        sender = new SmtpMailSender(provider);
    }

    @Test
    void sendsUtf8AttachmentAndRecordsMessageId() throws Exception {
        byte[] epub = "PK-fake-epub-content".getBytes(StandardCharsets.UTF_8);
        MailMessage message = new MailMessage(
            "no-reply@example.invalid",
            "reader@kindle.example",
            "Open Kindle RSS delivery 2026-06-15 (1 item)",
            "Batch body only.",
            new MailAttachment("book.epub", "application/epub+zip", epub));

        sender.send(message);

        verify(javaMailSender).send(any(MimeMessage.class));
        org.mockito.ArgumentCaptor<MimeMessage> captor =
            org.mockito.ArgumentCaptor.forClass(MimeMessage.class);
        verify(javaMailSender).send(captor.capture());
        MimeMessage sent = captor.getValue();
        assertThat(sent.getSubject()).contains("Open Kindle RSS delivery");
        assertThat(sent.getFrom()[0].toString()).isEqualTo("no-reply@example.invalid");
        assertThat(sent.getAllRecipients()[0].toString()).isEqualTo("reader@kindle.example");
        MimeMultipart multipart = (MimeMultipart) sent.getContent();
        assertThat(collectText(multipart)).contains("Batch body only.");
        jakarta.mail.Part attachmentPart = findAttachment(multipart, "book.epub");
        assertThat(attachmentPart).isNotNull();
        assertThat(attachmentPart.getFileName()).isEqualTo("book.epub");
        assertThat(attachmentPart.getContentType()).contains("application/epub+zip");
        try (InputStream stream = attachmentPart.getInputStream()) {
            assertThat(stream.readAllBytes()).isEqualTo(epub);
        }
        assertThat(message.smtpMessageId()).isNotBlank();
        assertThat(message.toString())
            .doesNotContain("reader@kindle.example")
            .doesNotContain("Batch body only.")
            .doesNotContain("PK-fake-epub-content");
    }

    @Test
    void missingSenderOrBlankHostOrFromReturnsNotConfigured() {
        @SuppressWarnings("unchecked")
        ObjectProvider<JavaMailSender> emptyProvider = mock(ObjectProvider.class);
        when(emptyProvider.getIfAvailable()).thenReturn(null);
        SmtpMailSender unconfigured = new SmtpMailSender(emptyProvider);
        assertCode(() -> unconfigured.send(message("no-reply@example.invalid")),
            "MAIL_NOT_CONFIGURED");

        JavaMailSenderImpl blankHost = new JavaMailSenderImpl();
        when(provider.getIfAvailable()).thenReturn(blankHost);
        assertCode(() -> sender.send(message("no-reply@example.invalid")),
            "MAIL_NOT_CONFIGURED");

        when(provider.getIfAvailable()).thenReturn(javaMailSender);
        assertCode(() -> sender.send(message(" ")), "MAIL_NOT_CONFIGURED");
    }

    @Test
    void rejectsHeaderInjectionWithoutCallingMailSender() {
        assertCode(() -> sender.send(new MailMessage(
                "no-reply@example.invalid",
                "reader@kindle.example",
                "hello\r\nBcc: attacker@example.test",
                "body",
                null)),
            "MAIL_SEND_FAILED");
        assertCode(() -> sender.send(new MailMessage(
                "no-reply@example.invalid",
                "reader@kindle.example\nBcc: attacker@example.test",
                "subject",
                "body",
                null)),
            "MAIL_SEND_FAILED");
        verify(javaMailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    void attachmentFileNameAndContentAreDefensivelyValidated() {
        assertThatThrownBy(() -> new MailAttachment(
            "../book.epub", "application/epub+zip", new byte[] {1}))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MailAttachment(
            "book.txt", "application/epub+zip", new byte[] {1}))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MailAttachment(
            "book.epub", "application/epub+zip", new byte[0]))
            .isInstanceOf(IllegalArgumentException.class);

        byte[] source = new byte[] {1, 2, 3};
        MailAttachment attachment = new MailAttachment(
            "book.epub", "application/epub+zip", source);
        source[0] = 9;
        byte[] copied = attachment.bytes();
        assertThat(copied).containsExactly(1, 2, 3);
        copied[1] = 9;
        assertThat(attachment.bytes()).containsExactly(1, 2, 3);
        assertThat(attachment.toString())
            .contains("book.epub")
            .contains("sizeBytes=3");
    }

    @Test
    void classifiesRejectedAuthenticationAndPreparationFailures() {
        doThrow(new MailAuthenticationException("bad credentials " + SECRET_PASSWORD))
            .when(javaMailSender).send(any(MimeMessage.class));
        assertCodeNotLeaking(() -> sender.send(message("no-reply@example.invalid")),
            "MAIL_SEND_REJECTED");

        resetSender();
        doThrow(new MailSendException("rejected", new SendFailedException("550 rejected")))
            .when(javaMailSender).send(any(MimeMessage.class));
        assertCodeNotLeaking(() -> sender.send(message("no-reply@example.invalid")),
            "MAIL_SEND_REJECTED");

        resetSender();
        doThrow(new MailSendException("auth", new AuthenticationFailedException("bad")))
            .when(javaMailSender).send(any(MimeMessage.class));
        assertCodeNotLeaking(() -> sender.send(message("no-reply@example.invalid")),
            "MAIL_SEND_REJECTED");

        resetSender();
        doThrow(new MailSendException("connect", new ConnectException("refused")))
            .when(javaMailSender).send(any(MimeMessage.class));
        assertCodeNotLeaking(() -> sender.send(message("no-reply@example.invalid")),
            "MAIL_SEND_FAILED");
    }

    @Test
    void classifiesTimeoutAndConnectionDropAsUncertain() {
        doThrow(new MailSendException("timeout", new SocketTimeoutException("read timed out")))
            .when(javaMailSender).send(any(MimeMessage.class));
        assertCodeNotLeaking(() -> sender.send(message("no-reply@example.invalid")),
            "MAIL_SEND_UNCERTAIN");

        resetSender();
        doThrow(new MailSendException("unknown"))
            .when(javaMailSender).send(any(MimeMessage.class));
        assertCodeNotLeaking(() -> sender.send(message("no-reply@example.invalid")),
            "MAIL_SEND_UNCERTAIN");

        resetSender();
        doThrow(new IllegalStateException("unexpected " + SECRET_PASSWORD))
            .when(javaMailSender).send(any(MimeMessage.class));
        assertCodeNotLeaking(() -> sender.send(message("no-reply@example.invalid")),
            "MAIL_SEND_UNCERTAIN");
    }

    private void resetSender() {
        javaMailSender = mock(JavaMailSender.class);
        when(provider.getIfAvailable()).thenReturn(javaMailSender);
        when(javaMailSender.createMimeMessage()).thenAnswer(
            invocation -> new MimeMessage(session));
    }

    private static String collectText(MimeMultipart multipart) throws Exception {
        StringBuilder builder = new StringBuilder();
        collectText(multipart, builder);
        return builder.toString();
    }

    private static void collectText(MimeMultipart multipart, StringBuilder builder)
        throws Exception {
        for (int index = 0; index < multipart.getCount(); index++) {
            jakarta.mail.Part part = multipart.getBodyPart(index);
            if (part.isMimeType("text/plain")) {
                builder.append(part.getContent());
            } else if (part.isMimeType("multipart/*")) {
                collectText((MimeMultipart) part.getContent(), builder);
            }
        }
    }

    private static jakarta.mail.Part findAttachment(MimeMultipart multipart, String fileName)
        throws Exception {
        for (int index = 0; index < multipart.getCount(); index++) {
            jakarta.mail.Part part = multipart.getBodyPart(index);
            if (fileName.equals(part.getFileName())) {
                return part;
            }
            if (part.isMimeType("multipart/*")) {
                jakarta.mail.Part nested = findAttachment(
                    (MimeMultipart) part.getContent(), fileName);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    private MailMessage message(String from) {
        return new MailMessage(
            from,
            "reader@kindle.example",
            "Subject",
            "Body " + SECRET_PASSWORD);
    }

    private static void assertCode(Runnable action, String expectedCode) {
        assertThatThrownBy(action::run)
            .isInstanceOf(MailDeliveryException.class)
            .satisfies(exception -> assertThat(
                ((MailDeliveryException) exception).getCode()).isEqualTo(expectedCode));
    }

    private static void assertCodeNotLeaking(Runnable action, String expectedCode) {
        assertThatThrownBy(action::run)
            .isInstanceOf(MailDeliveryException.class)
            .satisfies(exception -> {
                MailDeliveryException mailException = (MailDeliveryException) exception;
                assertThat(mailException.getCode()).isEqualTo(expectedCode);
                assertThat(mailException.getMessage()).isEqualTo(expectedCode);
                assertThat(mailException.toString())
                    .doesNotContain(SECRET_PASSWORD)
                    .doesNotContain("reader@kindle.example");
            });
    }
}
