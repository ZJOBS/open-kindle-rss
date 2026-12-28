package com.openkindlerss.mail.adapter.smtp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.openkindlerss.config.AppProperties;
import com.openkindlerss.mail.application.MailConfigurationStatus;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/**
 * SMTP 配置存在性读取适配器单元测试；只返回布尔标志且不访问网络。
 */
class SmtpMailConfigurationStatusProviderTest {

    @Test
    void reportsConfiguredOnlyForNonBlankHostAndNonPlaceholderFromAddress() {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost("smtp.internal");
        sender.setUsername("smtp-user");
        sender.setPassword("smtp-secret-must-not-leak");
        AppProperties properties = new AppProperties();
        properties.setMailFromAddress("kindle-sender@example.org");

        MailConfigurationStatus status = provider(sender, properties).status();

        assertThat(status).isEqualTo(new MailConfigurationStatus(true, true, true));
        assertThat(status.toString())
            .doesNotContain("smtp.internal")
            .doesNotContain("smtp-user")
            .doesNotContain("smtp-secret")
            .doesNotContain("kindle-sender");
    }

    @Test
    void defaultPlaceholderFromOrMissingHostIsNotConfigured() {
        AppProperties placeholder = new AppProperties();
        assertThat(provider(null, placeholder).status())
            .isEqualTo(new MailConfigurationStatus(false, false, false));

        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost("smtp.internal");
        assertThat(provider(sender, placeholder).status())
            .isEqualTo(new MailConfigurationStatus(true, false, false));

        AppProperties customFrom = new AppProperties();
        customFrom.setMailFromAddress("sender@example.org");
        assertThat(provider(null, customFrom).status())
            .isEqualTo(new MailConfigurationStatus(false, true, false));
    }

    @SuppressWarnings("unchecked")
    private static SmtpMailConfigurationStatusProvider provider(
        JavaMailSender sender, AppProperties properties) {
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(sender);
        return new SmtpMailConfigurationStatusProvider(provider, properties);
    }
}
