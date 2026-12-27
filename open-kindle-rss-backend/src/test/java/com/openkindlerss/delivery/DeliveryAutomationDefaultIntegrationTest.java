package com.openkindlerss.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

import com.openkindlerss.config.DeliveryAutomationProperties;
import com.openkindlerss.delivery.application.DeliveryAutomationRunResult;
import com.openkindlerss.delivery.application.DeliveryAutomationService;
import com.openkindlerss.mail.application.MailSender;
import com.openkindlerss.support.PostgresIntegrationTest;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * 自动投递默认关闭集成测试：未显式启用时应用服务不扫描、不创建批次且不调用邮件发送器。
 */
@SpringBootTest
class DeliveryAutomationDefaultIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private DeliveryAutomationService automationService;

    @Autowired
    private DeliveryAutomationProperties properties;

    @MockitoBean
    private MailSender mailSender;

    @Test
    void disabledByDefaultRunsNoAutomationAndSendsNoMail() {
        assertThat(properties.isEnabled()).isFalse();
        assertThat(properties.isAutoSendEnabled()).isFalse();
        assertThat(automationService.run(Instant.parse("2026-06-15T10:00:00Z")))
            .isEqualTo(DeliveryAutomationRunResult.none());
        assertThat(automationService.runDue()).isEqualTo(DeliveryAutomationRunResult.none());
        verifyNoInteractions(mailSender);
    }
}
