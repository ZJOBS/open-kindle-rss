package com.openkindlerss.operations.adapter.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.openkindlerss.operations.application.DatabaseStatusSummary;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

/**
 * JDBC 数据库状态读取适配器单元测试。
 */
class JdbcDatabaseStatusReaderTest {

    @Test
    void readsProductNameAndVersionWithoutConnectionDetails() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        DatabaseMetaData metadata = mock(DatabaseMetaData.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metadata);
        when(metadata.getDatabaseProductName()).thenReturn(" PostgreSQL ");
        when(metadata.getDatabaseProductVersion()).thenReturn("17.12.0");

        DatabaseStatusSummary summary = new JdbcDatabaseStatusReader(dataSource).readStatus();

        assertThat(summary).isEqualTo(
            new DatabaseStatusSummary(true, "PostgreSQL", "17.12.0"));
        assertThat(summary.toString())
            .doesNotContain("jdbc:")
            .doesNotContain("password")
            .doesNotContain("user");
    }

    @Test
    void connectionOrMetadataFailureDegradesWithoutLeakingMessage() throws Exception {
        DataSource failing = mock(DataSource.class);
        SQLException failure = new SQLException(
            "jdbc:postgresql://db.internal/open_kindle_rss password=secret");
        when(failing.getConnection()).thenThrow(failure);

        DatabaseStatusSummary summary = new JdbcDatabaseStatusReader(failing).readStatus();

        assertThat(summary).isEqualTo(new DatabaseStatusSummary(false, null, null));
        assertThat(summary.toString())
            .doesNotContain("jdbc:postgresql")
            .doesNotContain("secret")
            .doesNotContain("db.internal");

        DataSource nullMetadata = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(nullMetadata.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(null);
        assertThat(new JdbcDatabaseStatusReader(nullMetadata).readStatus())
            .isEqualTo(new DatabaseStatusSummary(false, null, null));
    }
}
