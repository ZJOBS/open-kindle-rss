package com.openkindlerss.operations.application;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 脱敏运维诊断摘要应用服务。
 *
 * <p>只读聚合应用运行信息、数据库产品版本、迁移状态、健康状态码与既有运维状态摘要；不发起
 * 网络请求、不发送邮件、不修改任何状态。每个观测点独立隔离异常并降级为安全默认值，日志仅
 * 记录异常类名，不输出连接信息、路径、凭据或异常消息。
 *
 * @author zhangjie
 */
@Service
public class OperationsDiagnosticsService {

    private static final Logger log =
        LoggerFactory.getLogger(OperationsDiagnosticsService.class);

    private final ApplicationInfoProvider applicationInfoProvider;
    private final DatabaseStatusReader databaseStatusReader;
    private final MigrationStatusReader migrationStatusReader;
    private final HealthStatusReader healthStatusReader;
    private final OperationsStatusService operationsStatusService;
    private final Clock clock;

    public OperationsDiagnosticsService(
        ApplicationInfoProvider applicationInfoProvider,
        DatabaseStatusReader databaseStatusReader,
        MigrationStatusReader migrationStatusReader,
        HealthStatusReader healthStatusReader,
        OperationsStatusService operationsStatusService,
        Clock clock) {
        this.applicationInfoProvider = applicationInfoProvider;
        this.databaseStatusReader = databaseStatusReader;
        this.migrationStatusReader = migrationStatusReader;
        this.healthStatusReader = healthStatusReader;
        this.operationsStatusService = operationsStatusService;
        this.clock = clock;
    }

    /**
     * 读取脱敏诊断摘要；当前用户仅影响其中既有运维状态摘要的批次计数范围。
     */
    public OperationsDiagnostics diagnosticsForUser(UUID userId) {
        if (userId == null) {
            throw new IllegalArgumentException("userId must not be null");
        }
        Instant observedAt = clock.instant();
        ApplicationInfo application = readApplicationInfo();
        DatabaseStatusSummary database = readDatabaseStatus();
        MigrationStatusSummary migrations = readMigrationStatus();
        HealthStatusSummary health = readHealthStatus();
        OperationsStatus status = readOperationsStatus(userId);
        return new OperationsDiagnostics(
            observedAt,
            application,
            database,
            migrations,
            health,
            status);
    }

    private ApplicationInfo readApplicationInfo() {
        try {
            ApplicationInfo info = applicationInfoProvider.readInfo();
            if (info != null
                && info.name() != null
                && info.version() != null
                && info.javaVersion() != null) {
                return info;
            }
        } catch (RuntimeException exception) {
            log.warn(
                "Operations diagnostics read failed section=application errorType={}",
                exception.getClass().getName());
        }
        return new ApplicationInfo("unknown", "unknown", Runtime.version().toString());
    }

    private DatabaseStatusSummary readDatabaseStatus() {
        try {
            DatabaseStatusSummary status = databaseStatusReader.readStatus();
            if (status != null) {
                return status;
            }
        } catch (RuntimeException exception) {
            log.warn(
                "Operations diagnostics read failed section=database errorType={}",
                exception.getClass().getName());
        }
        return new DatabaseStatusSummary(false, null, null);
    }

    private MigrationStatusSummary readMigrationStatus() {
        try {
            MigrationStatusSummary status = migrationStatusReader.readStatus();
            if (status != null) {
                return status;
            }
        } catch (RuntimeException exception) {
            log.warn(
                "Operations diagnostics read failed section=migrations errorType={}",
                exception.getClass().getName());
        }
        return new MigrationStatusSummary(false, null, 0, 0, false);
    }

    private HealthStatusSummary readHealthStatus() {
        try {
            HealthStatusSummary status = healthStatusReader.readStatus();
            if (status != null) {
                return status;
            }
        } catch (RuntimeException exception) {
            log.warn(
                "Operations diagnostics read failed section=health errorType={}",
                exception.getClass().getName());
        }
        return new HealthStatusSummary("UNKNOWN", "UNKNOWN");
    }

    private OperationsStatus readOperationsStatus(UUID userId) {
        try {
            return operationsStatusService.statusForUser(userId);
        } catch (RuntimeException exception) {
            log.warn(
                "Operations diagnostics read failed section=status errorType={}",
                exception.getClass().getName());
            return null;
        }
    }
}
