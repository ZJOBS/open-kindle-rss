package com.openkindlerss.mail.adapter.smtp;

import com.openkindlerss.mail.application.MailDeliveryException;
import com.openkindlerss.mail.application.MailMessage;
import com.openkindlerss.mail.application.MailSender;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * @author zhangjie
 */
@Component
public class SmtpMailSender implements MailSender {

    private final ObjectProvider<JavaMailSender> mailSenderProvider;

    public SmtpMailSender(ObjectProvider<JavaMailSender> mailSenderProvider) {
        this.mailSenderProvider = mailSenderProvider;
    }

    @Override
    public void send(MailMessage message) {
        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        if (mailSender == null || !StringUtils.hasText(message.from()) || !StringUtils.hasText(message.to())) {
            throw new MailDeliveryException("MAIL_NOT_CONFIGURED");
        }
        if (mailSender instanceof JavaMailSenderImpl implementation && !StringUtils.hasText(implementation.getHost())) {
            throw new MailDeliveryException("MAIL_NOT_CONFIGURED");
        }

        SimpleMailMessage mail = new SimpleMailMessage();
        mail.setFrom(message.from());
        mail.setTo(message.to());
        mail.setSubject(message.subject());
        mail.setText(message.text());
        try {
            mailSender.send(mail);
        } catch (MailException exception) {
            throw new MailDeliveryException("MAIL_SEND_FAILED", exception);
        }
    }
}
