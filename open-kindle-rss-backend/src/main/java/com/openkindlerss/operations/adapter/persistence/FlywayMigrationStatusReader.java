package com.openkindlerss.operations.adapter.persistence;

import com.openkindlerss.operations.application.MigrationStatusReader;
import com.openkindlerss.operations.application.MigrationStatusSummary;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationInfoService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 基于 Flyway 运行时迁移信息的迁移状态读取适配器。
 *
 * <p>仅返回当前已应用版本、已应用数量、待应用数量与是否最新，不返回迁移脚本路径、SQL 内容、
 * 连接信息或异常消息；读取异常被隔离并降级为不可用且不认为最新，日志仅记录异常类名。
 *
 * @author zhangjie
 */
@Component
public class FlywayMigrationStatusReader implements MigrationStatusReader {

    private static final Logger log =
        LoggerFactory.getLogger(FlywayMigrationStatusReader.class);

    private final ObjectProvider<Flyway> flywayProvider;

    public FlywayMigrationStatusReader(ObjectProvider<Flyway> flywayProvider) {
        this.flywayProvider = flywayProvider;
    }

    @Override
    public MigrationStatusSummary readStatus() {
        try {
            Flyway flyway = flywayProvider.getIfAvailable();
            if (flyway == null) {
                return unavailable();
            }
            MigrationInfoService infoService = flyway.info();
            if (infoService == null) {
                return unavailable();
            }
            MigrationInfo[] applied = infoService.applied();
            MigrationInfo[] pending = infoService.pending();
            MigrationInfo current = infoService.current();
            int appliedCount = countVersioned(applied);
            int pendingCount = countVersioned(pending);
            String currentVersion = currentVersion(current);
            return new MigrationStatusSummary(
                true,
                currentVersion,
                appliedCount,
                pendingCount,
                pendingCount == 0);
        } catch (RuntimeException exception) {
            log.warn(
                "Migration status read failed errorType={}",
                exception.getClass().getName());
            return unavailable();
        }
    }

    private static int countVersioned(MigrationInfo[] migrations) {
        if (migrations == null) {
            return 0;
        }
        int count = 0;
        for (MigrationInfo migration : migrations) {
            if (migration != null && migration.getVersion() != null) {
                count++;
            }
        }
        return count;
    }

    private static String currentVersion(MigrationInfo current) {
        if (current == null) {
            return null;
        }
        if (current.getVersion() != null && StringUtils.hasText(current.getVersion().getVersion())) {
            return current.getVersion().getVersion();
        }
        String description = current.getDescription();
        return StringUtils.hasText(description) ? description.strip() : null;
    }

    private static MigrationStatusSummary unavailable() {
        return new MigrationStatusSummary(false, null, 0, 0, false);
    }
}
