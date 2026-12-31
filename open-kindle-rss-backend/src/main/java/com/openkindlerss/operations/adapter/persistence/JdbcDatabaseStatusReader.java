package com.openkindlerss.operations.adapter.persistence;

import com.openkindlerss.operations.application.DatabaseStatusReader;
import com.openkindlerss.operations.application.DatabaseStatusSummary;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 基于 JDBC 连接元数据的数据库状态读取适配器。
 *
 * <p>仅返回数据库产品名称与版本，不返回 JDBC URL、主机、数据库名、用户名、密码或驱动属性；
 * 连接或元数据读取异常被隔离并降级为不可用，日志仅记录异常类名。
 *
 * @author zhangjie
 */
@Component
public class JdbcDatabaseStatusReader implements DatabaseStatusReader {

    private static final Logger log =
        LoggerFactory.getLogger(JdbcDatabaseStatusReader.class);

    private final DataSource dataSource;

    public JdbcDatabaseStatusReader(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public DatabaseStatusSummary readStatus() {
        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData metadata = connection.getMetaData();
            if (metadata == null) {
                return unavailable();
            }
            String productName = safeText(metadata.getDatabaseProductName(), 128);
            String productVersion = safeText(metadata.getDatabaseProductVersion(), 128);
            return new DatabaseStatusSummary(true, productName, productVersion);
        } catch (SQLException | RuntimeException exception) {
            log.warn(
                "Database status read failed errorType={}",
                exception.getClass().getName());
            return unavailable();
        }
    }

    private static DatabaseStatusSummary unavailable() {
        return new DatabaseStatusSummary(false, null, null);
    }

    private static String safeText(String value, int maxLength) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String stripped = value.strip();
        return stripped.length() > maxLength ? stripped.substring(0, maxLength) : stripped;
    }
}
