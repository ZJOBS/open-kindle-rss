package com.openkindlerss.operations.application;

import com.openkindlerss.catalog.application.FeedSourcePollStore;
import com.openkindlerss.catalog.application.FeedSourceStatusSummary;
import com.openkindlerss.config.ContentFetchProperties;
import com.openkindlerss.config.DeliveryAutomationProperties;
import com.openkindlerss.config.OperationsCleanupProperties;
import com.openkindlerss.config.OperationsRecoveryProperties;
import com.openkindlerss.config.PollingProperties;
import com.openkindlerss.content.application.ArticleContentStatusSummary;
import com.openkindlerss.content.application.ArticleContentStore;
import com.openkindlerss.delivery.application.DeliverySafetyService;
import com.openkindlerss.delivery.application.DeliverySafetyStatus;
import com.openkindlerss.mail.application.MailConfigurationStatus;
import com.openkindlerss.mail.application.MailConfigurationStatusProvider;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;

/**
 * 运维状态与指标摘要应用服务。
 *
 * <p>只读聚合各模块 application 端口与配置开关：不抓取外网、不发送邮件、不执行清理、不修改
 * 门控或任何业务状态。响应只包含计数、枚举、时间与布尔标志，不包含邮箱、正文、令牌、
 * 敏感密钥、Feed URL 或存储路径。调度器、存储探测与备份状态读取实现各自捕获异常并返回安全
 * 降级摘要，避免单个观测点故障阻断整个状态接口。
 *
 * @author zhangjie
 */
@Service
public class OperationsStatusService {

    private final SchedulerStatusReader schedulerStatusReader;
    private final FeedSourcePollStore feedSources;
    private final ArticleContentStore contents;
    private final DeliverySafetyService deliverySafetyService;
    private final MailConfigurationStatusProvider mailStatusProvider;
    private final StorageStatusReader storageStatusReader;
    private final BackupStatusReader backupStatusReader;
    private final CleanupAuditStore cleanupAuditStore;
    private final PollingProperties pollingProperties;
    private final ContentFetchProperties contentFetchProperties;
    private final DeliveryAutomationProperties deliveryAutomationProperties;
    private final OperationsRecoveryProperties recoveryProperties;
    private final OperationsCleanupProperties cleanupProperties;
    private final Clock clock;

    public OperationsStatusService(
        SchedulerStatusReader schedulerStatusReader,
        FeedSourcePollStore feedSources,
        ArticleContentStore contents,
        DeliverySafetyService deliverySafetyService,
        MailConfigurationStatusProvider mailStatusProvider,
        StorageStatusReader storageStatusReader,
        BackupStatusReader backupStatusReader,
        CleanupAuditStore cleanupAuditStore,
        PollingProperties pollingProperties,
        ContentFetchProperties contentFetchProperties,
        DeliveryAutomationProperties deliveryAutomationProperties,
        OperationsRecoveryProperties recoveryProperties,
        OperationsCleanupProperties cleanupProperties,
        Clock clock) {
        this.schedulerStatusReader = schedulerStatusReader;
        this.feedSources = feedSources;
        this.contents = contents;
        this.deliverySafetyService = deliverySafetyService;
        this.mailStatusProvider = mailStatusProvider;
        this.storageStatusReader = storageStatusReader;
        this.backupStatusReader = backupStatusReader;
        this.cleanupAuditStore = cleanupAuditStore;
        this.pollingProperties = pollingProperties;
        this.contentFetchProperties = contentFetchProperties;
        this.deliveryAutomationProperties = deliveryAutomationProperties;
        this.recoveryProperties = recoveryProperties;
        this.cleanupProperties = cleanupProperties;
        this.clock = clock;
    }

    /**
     * 读取实例级运行摘要与当前会话用户投递批次状态。
     */
    public OperationsStatus statusForUser(UUID userId) {
        if (userId == null) {
            throw new IllegalArgumentException("userId must not be null");
        }
        Instant now = clock.instant();
        SchedulerStatus scheduler = schedulerStatusReader.readStatus();
        AutomationFlags automation = new AutomationFlags(
            pollingProperties.isEnabled(),
            contentFetchProperties.isEnabled(),
            deliveryAutomationProperties.isEnabled(),
            deliveryAutomationProperties.isAutoSendEnabled(),
            recoveryProperties.isEnabled(),
            cleanupProperties.isEnabled());
        FeedSourceStatusSummary feeds = feedSources.statusSummary(now);
        ArticleContentStatusSummary content = contents.statusSummary(now);
        DeliverySafetyStatus deliverySafety = deliverySafetyService.statusForUser(userId);
        MailConfigurationStatus mail = mailStatusProvider.status();
        StorageStatusSummary storage = storageStatusReader.readStatus();
        BackupStatusSummary backup = backupStatusReader.readStatus();
        CleanupRunSummary latestCleanup = cleanupAuditStore.findLatest().orElse(null);
        return new OperationsStatus(
            now,
            scheduler,
            automation,
            feeds,
            content,
            deliverySafety,
            mail,
            storage,
            backup,
            latestCleanup);
    }
}
