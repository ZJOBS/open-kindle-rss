package com.openkindlerss.mail.adapter.smtp;

import com.openkindlerss.config.AppProperties;
import com.openkindlerss.mail.application.MailConfigurationStatus;
import com.openkindlerss.mail.application.MailConfigurationStatusProvider;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 基于 Spring Mail 配置的 SMTP 配置存在性读取适配器。
 *
 * <p>只读取主机是否非空以及发件地址是否为非默认占位值；不读取也不返回用户名、密码、
 * 主机或发件地址的具体值，不发起真实 SMTP 连接。默认占位地址
 * {@code no-reply@example.invalid} 不视为已配置。
 *
 * @author zhangjie
 */
@Component
public class SmtpMailConfigurationStatusProvider implements MailConfigurationStatusProvider {

    private static final String PLACEHOLDER_FROM_ADDRESS = "no-reply@example.invalid";

    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final AppProperties appProperties;

    public SmtpMailConfigurationStatusProvider(
        ObjectProvider<JavaMailSender> mailSenderProvider, AppProperties appProperties) {
        this.mailSenderProvider = mailSenderProvider;
        this.appProperties = appProperties;
    }

    @Override
    public MailConfigurationStatus status() {
        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        boolean hostConfigured = mailSender instanceof JavaMailSenderImpl implementation
            && StringUtils.hasText(implementation.getHost());
        String fromAddress = appProperties.getMailFromAddress();
        boolean fromConfigured = StringUtils.hasText(fromAddress)
            && !PLACEHOLDER_FROM_ADDRESS.equalsIgnoreCase(fromAddress.strip());
        return new MailConfigurationStatus(
            hostConfigured,
            fromConfigured,
            hostConfigured && fromConfigured);
    }
}
