package com.openkindlerss.database;

import static org.assertj.core.api.Assertions.assertThat;

import com.openkindlerss.support.PostgresIntegrationTest;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
class DatabaseMigrationIntegrationTest extends PostgresIntegrationTest {

    private static final List<String> BUSINESS_TABLES = List.of(
            "app_user",
            "article_content",
            "delivery_attempt",
            "delivery_batch",
            "delivery_batch_item",
            "delivery_plan",
            "favorite",
            "feed_entry",
            "feed_source",
            "filter_rule",
            "login_token",
            "poll_run",
            "subscription",
            "user_feed_group",
            "user_session");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void baselineMigrationIsAppliedAndSucceeded() {
        List<String> applied = jdbcTemplate.queryForList(
                "SELECT version FROM app.flyway_schema_history "
                        + "WHERE success = true AND version = '1'",
                String.class);

        assertThat(applied).containsExactly("1");
    }

    @Test
    void allBusinessTablesExistInAppSchema() {
        List<String> tables = jdbcTemplate.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'app'",
                String.class);

        assertThat(tables).containsAll(BUSINESS_TABLES);
    }

    @Test
    void businessTimestampsUseUtcTimestamptz() {
        List<String> timestampTypes = jdbcTemplate.queryForList(
                "SELECT data_type FROM information_schema.columns "
                        + "WHERE table_schema = 'app' AND table_name = 'delivery_batch' "
                        + "AND column_name IN ('window_start', 'window_end', 'created_at') "
                        + "ORDER BY column_name",
                String.class);

        assertThat(timestampTypes).containsExactly("timestamp with time zone", "timestamp with time zone",
                "timestamp with time zone");
    }
}
