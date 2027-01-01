package com.openkindlerss.database;

import static org.assertj.core.api.Assertions.assertThat;

import com.openkindlerss.support.PostgresIntegrationTest;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
class DatabaseMigrationIntegrationTest extends PostgresIntegrationTest {

    private static final List<String> BUSINESS_TABLES = List.of(
        "app_user",
        "article_content",
        "article_image",
        "cleanup_run",
        "delivery_attempt",
        "delivery_backlog_release",
        "delivery_batch",
        "delivery_batch_item",
        "delivery_batch_item_image",
        "delivery_plan",
        "delivery_safety_event",
        "delivery_safety_state",
        "delivery_schedule_run",
        "favorite",
        "feed_entry",
        "feed_source",
        "filter_rule",
        "login_token",
        "poll_run",
        "privacy_deletion_audit",
        "runtime_instance_state",
        "subscription",
        "user_feed_group",
        "user_session");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void baselineAndCommentMigrationsAreApplied() {
        List<String> applied = jdbcTemplate.queryForList(
            "SELECT version FROM app.flyway_schema_history "
                + "WHERE success = true AND version IN ('1', '2', '3', '4', '5', '6', '7', '8', '9', '10', '11', '12') "
                + "ORDER BY installed_rank",
            String.class);

        assertThat(applied)
            .containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12");
    }

    @Test
    void privacyDeletionAuditMigrationHasConstraintsCommentsAndNoCascade() {
        assertThat(columnCount("privacy_deletion_audit")).isEqualTo(17);
        Map<String, Map<String, Object>> columns = columns("privacy_deletion_audit");
        assertThat(columns.get("id").get("data_type")).isEqualTo("uuid");
        assertThat(columns.get("user_id").get("data_type")).isEqualTo("uuid");
        assertThat(columns.get("deleted_at").get("data_type"))
            .isEqualTo("timestamp with time zone");
        for (String countColumn : new String[] {
            "login_tokens", "sessions", "subscriptions", "feed_groups", "filter_rules", "favorites",
            "delivery_plans", "delivery_batches", "delivery_batch_items", "delivery_attempts",
            "delivery_schedule_runs", "delivery_backlog_releases",
            "delivery_resend_links_unlinked", "artifact_files"
        }) {
            assertThat(columns.get(countColumn).get("data_type")).isEqualTo("integer");
            assertThat(columns.get(countColumn).get("is_nullable")).isEqualTo("NO");
        }

        assertThat(constraintDefinition("uq_privacy_deletion_audit_user"))
            .contains("UNIQUE").contains("user_id");
        String countsCheck = constraintDefinition("ck_privacy_deletion_audit_counts");
        assertThat(countsCheck)
            .contains("login_tokens >= 0")
            .contains("delivery_resend_links_unlinked >= 0")
            .contains("artifact_files >= 0");

        Integer comments = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM pg_catalog.pg_class c "
                + "JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace "
                + "JOIN pg_catalog.pg_attribute a ON a.attrelid = c.oid "
                + "WHERE n.nspname = 'app' AND c.relname = 'privacy_deletion_audit' "
                + "AND a.attnum > 0 AND NOT a.attisdropped "
                + "AND col_description(c.oid, a.attnum) IS NOT NULL "
                + "AND btrim(col_description(c.oid, a.attnum)) <> ''",
            Integer.class);
        assertThat(comments).isEqualTo(17);
        String tableComment = jdbcTemplate.queryForObject(
            "SELECT pg_catalog.obj_description(c.oid, 'pg_class') FROM pg_catalog.pg_class c "
                + "JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace "
                + "WHERE n.nspname = 'app' AND c.relname = 'privacy_deletion_audit'",
            String.class);
        assertThat(tableComment).contains("隐私删除");

        List<Map<String, Object>> foreignKeys = jdbcTemplate.queryForList(
            "SELECT conname, confdeltype FROM pg_catalog.pg_constraint "
                + "WHERE conname = 'privacy_deletion_audit_user_id_fkey'");
        assertThat(foreignKeys).hasSize(1);
        assertThat(foreignKeys.get(0).get("confdeltype")).isEqualTo("a");

        String index = jdbcTemplate.queryForObject(
            "SELECT indexdef FROM pg_catalog.pg_indexes "
                + "WHERE schemaname = 'app' AND indexname = 'idx_privacy_deletion_audit_deleted_at'",
            String.class);
        assertThat(index).contains("deleted_at");
    }

    @Test
    void deliveryBacklogHoldAndReleaseMigrationHasConstraintsCommentsAndNoCascade() {
        Map<String, Map<String, Object>> planColumns = columns("delivery_plan");
        assertThat(planColumns.get("backlog_hold_since").get("data_type"))
            .isEqualTo("timestamp with time zone");
        assertThat(planColumns.get("backlog_released_through").get("data_type"))
            .isEqualTo("timestamp with time zone");
        List<Map<String, Object>> planNullable = jdbcTemplate.queryForList(
            "SELECT column_name, is_nullable FROM information_schema.columns "
                + "WHERE table_schema = 'app' AND table_name = 'delivery_plan' "
                + "AND column_name IN ('backlog_hold_since', 'backlog_released_through')");
        assertThat(planNullable).hasSize(2);
        for (Map<String, Object> column : planNullable) {
            assertThat(column.get("is_nullable")).isEqualTo("YES");
        }
        assertThat(constraintDefinition("ck_delivery_plan_backlog_state"))
            .contains("backlog_hold_since")
            .contains("backlog_released_through")
            .contains("enabled = true")
            .contains("next_window_end IS NOT NULL");

        assertThat(columnCount("delivery_backlog_release")).isEqualTo(7);
        Map<String, Map<String, Object>> releaseColumns = columns("delivery_backlog_release");
        assertThat(releaseColumns.get("id").get("data_type")).isEqualTo("uuid");
        assertThat(releaseColumns.get("user_id").get("data_type")).isEqualTo("uuid");
        assertThat(releaseColumns.get("plan_version").get("data_type")).isEqualTo("integer");
        assertThat(releaseColumns.get("released_through").get("data_type"))
            .isEqualTo("timestamp with time zone");
        assertThat(releaseColumns.get("pending_windows").get("data_type")).isEqualTo("integer");
        assertThat(releaseColumns.get("actor_user_id").get("data_type")).isEqualTo("uuid");
        assertThat(releaseColumns.get("released_at").get("data_type"))
            .isEqualTo("timestamp with time zone");

        assertThat(constraintDefinition("ck_delivery_backlog_release_plan_version"))
            .contains("plan_version > 0");
        assertThat(constraintDefinition("ck_delivery_backlog_release_pending"))
            .contains("pending_windows > 0");

        Integer comments = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM pg_catalog.pg_class c "
                + "JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace "
                + "JOIN pg_catalog.pg_attribute a ON a.attrelid = c.oid "
                + "WHERE n.nspname = 'app' AND c.relname = 'delivery_backlog_release' "
                + "AND a.attnum > 0 AND NOT a.attisdropped "
                + "AND col_description(c.oid, a.attnum) IS NOT NULL "
                + "AND btrim(col_description(c.oid, a.attnum)) <> ''",
            Integer.class);
        assertThat(comments).isEqualTo(7);
        String tableComment = jdbcTemplate.queryForObject(
            "SELECT pg_catalog.obj_description(c.oid, 'pg_class') FROM pg_catalog.pg_class c "
                + "JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace "
                + "WHERE n.nspname = 'app' AND c.relname = 'delivery_backlog_release'",
            String.class);
        assertThat(tableComment).contains("人工释放");

        List<Map<String, Object>> foreignKeys = jdbcTemplate.queryForList(
            "SELECT conname, confdeltype FROM pg_catalog.pg_constraint "
                + "WHERE conname IN ("
                + "'delivery_backlog_release_user_id_fkey', "
                + "'delivery_backlog_release_actor_user_id_fkey') "
                + "ORDER BY conname");
        assertThat(foreignKeys).hasSize(2);
        for (Map<String, Object> foreignKey : foreignKeys) {
            assertThat(foreignKey.get("confdeltype")).isEqualTo("a");
        }
        String index = jdbcTemplate.queryForObject(
            "SELECT indexdef FROM pg_catalog.pg_indexes "
                + "WHERE schemaname = 'app' AND indexname = 'idx_delivery_backlog_release_user_released'",
            String.class);
        assertThat(index).contains("user_id").contains("released_at");
    }

    @Test
    void deliveryBatchEpubMetadataColumnsHaveTypesCommentsAndSizeCheck() {
        List<Map<String, Object>> columns = jdbcTemplate.queryForList(
            "SELECT column_name, data_type, is_nullable, character_maximum_length "
                + "FROM information_schema.columns "
                + "WHERE table_schema = 'app' AND table_name = 'delivery_batch' "
                + "AND column_name IN ("
                + "'epub_size_bytes', 'epub_generator_version', 'epub_template_version') "
                + "ORDER BY column_name");
        assertThat(columns).hasSize(3);
        Map<String, Map<String, Object>> byName = new java.util.HashMap<>();
        for (Map<String, Object> column : columns) {
            byName.put((String) column.get("column_name"), column);
        }

        assertThat(byName.get("epub_size_bytes").get("data_type")).isEqualTo("bigint");
        assertThat(byName.get("epub_size_bytes").get("is_nullable")).isEqualTo("YES");
        assertThat(byName.get("epub_generator_version").get("data_type"))
            .isEqualTo("character varying");
        assertThat(byName.get("epub_generator_version").get("character_maximum_length"))
            .isEqualTo(64);
        assertThat(byName.get("epub_generator_version").get("is_nullable")).isEqualTo("YES");
        assertThat(byName.get("epub_template_version").get("data_type"))
            .isEqualTo("character varying");
        assertThat(byName.get("epub_template_version").get("character_maximum_length"))
            .isEqualTo(64);
        assertThat(byName.get("epub_template_version").get("is_nullable")).isEqualTo("YES");

        List<String> comments = jdbcTemplate.queryForList(
            "SELECT col_description(c.oid, a.attnum) "
                + "FROM pg_catalog.pg_class c "
                + "JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace "
                + "JOIN pg_catalog.pg_attribute a ON a.attrelid = c.oid "
                + "WHERE n.nspname = 'app' AND c.relname = 'delivery_batch' "
                + "AND a.attname IN ("
                + "'epub_size_bytes', 'epub_generator_version', 'epub_template_version') "
                + "AND col_description(c.oid, a.attnum) IS NOT NULL "
                + "AND btrim(col_description(c.oid, a.attnum)) <> '' "
                + "ORDER BY a.attname",
            String.class);
        assertThat(comments).hasSize(3);

        String definition = jdbcTemplate.queryForObject(
            "SELECT pg_get_constraintdef(oid) FROM pg_catalog.pg_constraint "
                + "WHERE conname = 'ck_delivery_batch_epub_size'",
            String.class);
        assertThat(definition)
            .contains("epub_size_bytes")
            .contains("> 0");
    }

    @Test
    void deliveryScheduleCursorAndRunTableHaveConstraintsCommentsAndNoCascade() {
        List<Map<String, Object>> cursorColumns = jdbcTemplate.queryForList(
            "SELECT column_name, data_type, is_nullable "
                + "FROM information_schema.columns "
                + "WHERE table_schema = 'app' AND table_name = 'delivery_plan' "
                + "AND column_name IN ('next_window_start', 'next_window_end') "
                + "ORDER BY column_name");
        assertThat(cursorColumns).hasSize(2);
        for (Map<String, Object> column : cursorColumns) {
            assertThat(column.get("data_type")).isEqualTo("timestamp with time zone");
            assertThat(column.get("is_nullable")).isEqualTo("YES");
        }
        String cursorCheck = jdbcTemplate.queryForObject(
            "SELECT pg_get_constraintdef(oid) FROM pg_catalog.pg_constraint "
                + "WHERE conname = 'ck_delivery_plan_next_window'",
            String.class);
        assertThat(cursorCheck)
            .contains("next_window_start")
            .contains("next_window_end");

        String dueIndex = jdbcTemplate.queryForObject(
            "SELECT indexdef FROM pg_catalog.pg_indexes "
                + "WHERE schemaname = 'app' AND indexname = 'idx_delivery_plan_due_schedule'",
            String.class);
        assertThat(dueIndex)
            .contains("next_window_end")
            .contains("WHERE")
            .contains("enabled");

        List<Map<String, Object>> runColumns = jdbcTemplate.queryForList(
            "SELECT column_name, data_type, is_nullable, character_maximum_length "
                + "FROM information_schema.columns "
                + "WHERE table_schema = 'app' AND table_name = 'delivery_schedule_run' "
                + "ORDER BY ordinal_position");
        assertThat(runColumns).hasSize(8);
        Map<String, Map<String, Object>> byName = new java.util.HashMap<>();
        for (Map<String, Object> column : runColumns) {
            byName.put((String) column.get("column_name"), column);
        }
        assertThat(byName.get("id").get("data_type")).isEqualTo("uuid");
        assertThat(byName.get("user_id").get("data_type")).isEqualTo("uuid");
        assertThat(byName.get("plan_version").get("data_type")).isEqualTo("integer");
        assertThat(byName.get("window_start").get("data_type"))
            .isEqualTo("timestamp with time zone");
        assertThat(byName.get("window_end").get("data_type"))
            .isEqualTo("timestamp with time zone");
        assertThat(byName.get("outcome").get("data_type")).isEqualTo("character varying");
        assertThat(byName.get("outcome").get("character_maximum_length")).isEqualTo(32);
        assertThat(byName.get("batch_id").get("data_type")).isEqualTo("uuid");
        assertThat(byName.get("batch_id").get("is_nullable")).isEqualTo("YES");
        assertThat(byName.get("processed_at").get("data_type"))
            .isEqualTo("timestamp with time zone");

        Integer comments = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM pg_catalog.pg_class c "
                + "JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace "
                + "JOIN pg_catalog.pg_attribute a ON a.attrelid = c.oid "
                + "WHERE n.nspname = 'app' AND c.relname = 'delivery_schedule_run' "
                + "AND a.attnum > 0 AND NOT a.attisdropped "
                + "AND col_description(c.oid, a.attnum) IS NOT NULL "
                + "AND btrim(col_description(c.oid, a.attnum)) <> ''",
            Integer.class);
        assertThat(comments).isEqualTo(8);

        String outcomeCheck = jdbcTemplate.queryForObject(
            "SELECT pg_get_constraintdef(oid) FROM pg_catalog.pg_constraint "
                + "WHERE conname = 'ck_delivery_schedule_run_outcome'",
            String.class);
        assertThat(outcomeCheck)
            .contains("BATCH_CREATED")
            .contains("BATCH_EXISTING")
            .contains("WINDOW_EMPTY");
        String batchCheck = jdbcTemplate.queryForObject(
            "SELECT pg_get_constraintdef(oid) FROM pg_catalog.pg_constraint "
                + "WHERE conname = 'ck_delivery_schedule_run_batch'",
            String.class);
        assertThat(batchCheck)
            .contains("WINDOW_EMPTY")
            .contains("batch_id IS NULL");
        String uniqueDefinition = jdbcTemplate.queryForObject(
            "SELECT pg_get_constraintdef(oid) FROM pg_catalog.pg_constraint "
                + "WHERE conname = 'uq_delivery_schedule_run_window'",
            String.class);
        assertThat(uniqueDefinition)
            .contains("UNIQUE")
            .contains("user_id")
            .contains("plan_version")
            .contains("window_start")
            .contains("window_end");

        List<Map<String, Object>> foreignKeys = jdbcTemplate.queryForList(
            "SELECT conname, confdeltype FROM pg_catalog.pg_constraint "
                + "WHERE conname IN ("
                + "'delivery_schedule_run_user_id_fkey', "
                + "'delivery_schedule_run_batch_id_fkey') "
                + "ORDER BY conname");
        assertThat(foreignKeys).hasSize(2);
        for (Map<String, Object> foreignKey : foreignKeys) {
            assertThat(foreignKey.get("confdeltype")).isEqualTo("a");
        }
    }

    @Test
    void deliverySafetyAndRuntimeInstanceTablesHaveConstraintsCommentsAndNoCascade() {
        assertThat(columnCount("runtime_instance_state")).isEqualTo(3);
        assertThat(columnCount("delivery_safety_state")).isEqualTo(7);
        assertThat(columnCount("delivery_safety_event")).isEqualTo(7);

        Map<String, Map<String, Object>> safetyColumns = columns("delivery_safety_state");
        assertThat(safetyColumns.get("id").get("data_type")).isEqualTo("smallint");
        assertThat(safetyColumns.get("auto_delivery_paused").get("data_type")).isEqualTo("boolean");
        assertThat(safetyColumns.get("pause_reason").get("data_type"))
            .isEqualTo("character varying");
        assertThat(safetyColumns.get("pause_reason").get("character_maximum_length"))
            .isEqualTo(64);
        assertThat(safetyColumns.get("paused_at").get("data_type"))
            .isEqualTo("timestamp with time zone");
        assertThat(safetyColumns.get("last_resumed_at").get("data_type"))
            .isEqualTo("timestamp with time zone");
        assertThat(safetyColumns.get("last_resumed_by_user_id").get("data_type"))
            .isEqualTo("uuid");

        Map<String, Map<String, Object>> eventColumns = columns("delivery_safety_event");
        assertThat(eventColumns.get("id").get("data_type")).isEqualTo("uuid");
        assertThat(eventColumns.get("event_type").get("data_type"))
            .isEqualTo("character varying");
        assertThat(eventColumns.get("event_type").get("character_maximum_length")).isEqualTo(32);
        assertThat(eventColumns.get("actor_user_id").get("data_type")).isEqualTo("uuid");
        assertThat(eventColumns.get("uncertain_batch_count").get("data_type")).isEqualTo("integer");
        assertThat(eventColumns.get("sending_batch_count").get("data_type")).isEqualTo("integer");
        assertThat(eventColumns.get("occurred_at").get("data_type"))
            .isEqualTo("timestamp with time zone");

        assertThat(constraintDefinition("ck_runtime_instance_state_singleton"))
            .contains("id = 1");
        assertThat(constraintDefinition("ck_delivery_safety_state_singleton"))
            .contains("id = 1");
        assertThat(constraintDefinition("ck_delivery_safety_state_pause_consistency"))
            .contains("auto_delivery_paused")
            .contains("pause_reason")
            .contains("paused_at");
        assertThat(constraintDefinition("ck_delivery_safety_state_pause_reason"))
            .contains("INITIAL_SAFE_DEFAULT")
            .contains("BACKUP_RESTORE_SUSPECTED")
            .contains("MANUAL_PAUSE");
        assertThat(constraintDefinition("ck_delivery_safety_event_type"))
            .contains("INITIAL_PAUSED")
            .contains("BACKUP_RESTORE_DETECTED")
            .contains("MANUAL_PAUSE")
            .contains("MANUAL_RESUME");
        assertThat(constraintDefinition("ck_delivery_safety_event_pause_reason"))
            .contains("MANUAL_RESUME")
            .contains("pause_reason IS NULL");
        assertThat(constraintDefinition("ck_delivery_safety_event_actor"))
            .contains("MANUAL_PAUSE")
            .contains("MANUAL_RESUME")
            .contains("actor_user_id");
        assertThat(constraintDefinition("ck_delivery_safety_event_counts"))
            .contains("uncertain_batch_count >= 0")
            .contains("sending_batch_count >= 0");

        Integer comments = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM pg_catalog.pg_class c "
                + "JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace "
                + "JOIN pg_catalog.pg_attribute a ON a.attrelid = c.oid "
                + "WHERE n.nspname = 'app' "
                + "AND c.relname IN ("
                + "'runtime_instance_state', 'delivery_safety_state', 'delivery_safety_event') "
                + "AND a.attnum > 0 AND NOT a.attisdropped "
                + "AND col_description(c.oid, a.attnum) IS NOT NULL "
                + "AND btrim(col_description(c.oid, a.attnum)) <> ''",
            Integer.class);
        assertThat(comments).isEqualTo(17);

        List<Map<String, Object>> foreignKeys = jdbcTemplate.queryForList(
            "SELECT conname, confdeltype FROM pg_catalog.pg_constraint "
                + "WHERE conname IN ("
                + "'delivery_safety_state_last_resumed_by_user_id_fkey', "
                + "'delivery_safety_event_actor_user_id_fkey') "
                + "ORDER BY conname");
        assertThat(foreignKeys).hasSize(2);
        for (Map<String, Object> foreignKey : foreignKeys) {
            assertThat(foreignKey.get("confdeltype")).isEqualTo("a");
        }

        String index = jdbcTemplate.queryForObject(
            "SELECT indexdef FROM pg_catalog.pg_indexes "
                + "WHERE schemaname = 'app' AND indexname = 'idx_delivery_safety_event_occurred'",
            String.class);
        assertThat(index).contains("occurred_at");
    }

    @Test
    void cleanupRetentionMigrationHasConstraintsCommentsAndNoCascade() {
        Map<String, Map<String, Object>> batchColumns = columns("delivery_batch");
        assertThat(batchColumns.get("artifact_purged_at").get("data_type"))
            .isEqualTo("timestamp with time zone");
        assertThat(constraintDefinition("ck_delivery_batch_artifact_purged"))
            .contains("artifact_location IS NULL")
            .contains("SENT")
            .contains("PARTIAL")
            .contains("FAILED")
            .contains("CANCELLED");

        assertThat(columnCount("cleanup_run")).isEqualTo(22);
        Map<String, Map<String, Object>> cleanupColumns = columns("cleanup_run");
        assertThat(cleanupColumns.get("id").get("data_type")).isEqualTo("uuid");
        assertThat(cleanupColumns.get("mode").get("data_type")).isEqualTo("character varying");
        assertThat(cleanupColumns.get("mode").get("character_maximum_length")).isEqualTo(16);
        assertThat(cleanupColumns.get("trigger_type").get("data_type"))
            .isEqualTo("character varying");
        assertThat(cleanupColumns.get("trigger_type").get("character_maximum_length"))
            .isEqualTo(16);
        assertThat(cleanupColumns.get("actor_user_id").get("data_type")).isEqualTo("uuid");
        assertThat(cleanupColumns.get("started_at").get("data_type"))
            .isEqualTo("timestamp with time zone");
        assertThat(cleanupColumns.get("finished_at").get("data_type"))
            .isEqualTo("timestamp with time zone");
        assertThat(cleanupColumns.get("artifact_candidates").get("data_type"))
            .isEqualTo("integer");
        assertThat(cleanupColumns.get("temp_file_candidates").get("data_type"))
            .isEqualTo("integer");
        assertThat(cleanupColumns.get("temp_file_candidates").get("is_nullable"))
            .isEqualTo("NO");
        assertThat(cleanupColumns.get("temp_file_affected").get("data_type"))
            .isEqualTo("integer");
        assertThat(cleanupColumns.get("temp_file_affected").get("is_nullable"))
            .isEqualTo("NO");
        assertThat(cleanupColumns.get("failures").get("data_type")).isEqualTo("integer");

        Integer tempFileComments = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM pg_catalog.pg_class c "
                + "JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace "
                + "JOIN pg_catalog.pg_attribute a ON a.attrelid = c.oid "
                + "WHERE n.nspname = 'app' AND c.relname = 'cleanup_run' "
                + "AND a.attname IN ('temp_file_candidates', 'temp_file_affected') "
                + "AND col_description(c.oid, a.attnum) IS NOT NULL "
                + "AND btrim(col_description(c.oid, a.attnum)) <> ''",
            Integer.class);
        assertThat(tempFileComments).isEqualTo(2);

        assertThat(constraintDefinition("ck_cleanup_run_mode"))
            .contains("DRY_RUN")
            .contains("APPLY");
        assertThat(constraintDefinition("ck_cleanup_run_trigger_type"))
            .contains("MANUAL")
            .contains("SCHEDULED");
        assertThat(constraintDefinition("ck_cleanup_run_dry_run_no_affected"))
            .contains("DRY_RUN")
            .contains("artifact_affected = 0")
            .contains("temp_file_affected = 0");
        assertThat(constraintDefinition("ck_cleanup_run_affected_within_candidates"))
            .contains("temp_file_affected <= temp_file_candidates");
        assertThat(constraintDefinition("ck_cleanup_run_counts_non_negative"))
            .contains("temp_file_candidates >= 0")
            .contains("temp_file_affected >= 0");
        assertThat(constraintDefinition("ck_cleanup_run_actor"))
            .contains("actor_user_id IS NOT NULL");
        assertThat(constraintDefinition("ck_cleanup_run_scheduled_dry_run"))
            .contains("SCHEDULED")
            .contains("DRY_RUN");

        Map<String, Object> foreignKey = jdbcTemplate.queryForMap(
            "SELECT conname, confdeltype FROM pg_catalog.pg_constraint "
                + "WHERE conname = 'cleanup_run_actor_user_id_fkey'");
        assertThat(foreignKey.get("confdeltype")).isEqualTo("a");
        String index = jdbcTemplate.queryForObject(
            "SELECT indexdef FROM pg_catalog.pg_indexes "
                + "WHERE schemaname = 'app' AND indexname = 'idx_cleanup_run_started_at'",
            String.class);
        assertThat(index).contains("started_at");
    }

    @Test
    void articleAndBatchImagesMigrationHasConstraintsCommentsAndNoCascade() {
        Map<String, Map<String, Object>> articleImage = columns("article_image");
        assertThat(articleImage.keySet()).containsExactlyInAnyOrder(
            "feed_entry_id", "image_ordinal", "source_url", "content_hash", "media_type",
            "width", "height", "size_bytes", "payload", "created_at");
        assertThat(articleImage.get("feed_entry_id").get("data_type")).isEqualTo("uuid");
        assertThat(articleImage.get("image_ordinal").get("data_type")).isEqualTo("integer");
        assertThat(articleImage.get("source_url").get("data_type")).isEqualTo("text");
        assertThat(articleImage.get("content_hash").get("data_type")).isEqualTo("character");
        assertThat(articleImage.get("content_hash").get("character_maximum_length")).isEqualTo(64);
        assertThat(articleImage.get("media_type").get("data_type")).isEqualTo("character varying");
        assertThat(articleImage.get("media_type").get("character_maximum_length")).isEqualTo(32);
        assertThat(articleImage.get("payload").get("data_type")).isEqualTo("bytea");
        assertThat(articleImage.get("created_at").get("data_type"))
            .isEqualTo("timestamp with time zone");

        assertThat(constraintDefinition("article_image_pkey")).contains("PRIMARY KEY")
            .contains("feed_entry_id").contains("image_ordinal");
        assertThat(constraintDefinition("uq_article_image_source_url")).contains("UNIQUE")
            .contains("source_url");
        assertThat(constraintDefinition("ck_article_image_media_type"))
            .contains("image/jpeg").contains("image/png");
        assertThat(constraintDefinition("ck_article_image_content_hash"))
            .contains("[0-9a-f]{64}");
        assertThat(constraintDefinition("ck_article_image_size"))
            .contains("size_bytes > 0").contains("octet_length(payload) = size_bytes");
        assertThat(constraintDefinition("ck_article_image_dimensions"))
            .contains("width > 0").contains("height > 0");
        assertThat(constraintDefinition("ck_article_image_ordinal"))
            .contains("image_ordinal >= 0");
        assertThat(constraintDefinition("ck_article_image_source_url_not_blank"))
            .contains("length(btrim(source_url)) > 0");

        Map<String, Map<String, Object>> snapshotImage = columns("delivery_batch_item_image");
        assertThat(snapshotImage.keySet()).containsExactlyInAnyOrder(
            "batch_id", "feed_entry_id", "image_ordinal", "source_url", "content_hash",
            "media_type", "width", "height", "size_bytes", "payload", "created_at");
        assertThat(snapshotImage.get("batch_id").get("data_type")).isEqualTo("uuid");
        assertThat(snapshotImage.get("feed_entry_id").get("data_type")).isEqualTo("uuid");
        assertThat(constraintDefinition("delivery_batch_item_image_pkey"))
            .contains("PRIMARY KEY").contains("batch_id").contains("feed_entry_id")
            .contains("image_ordinal");
        assertThat(constraintDefinition("fk_delivery_batch_item_image_item"))
            .contains("FOREIGN KEY (batch_id, feed_entry_id)")
            .contains("delivery_batch_item");
        assertThat(constraintDefinition("uq_delivery_batch_item_image_source_url"))
            .contains("UNIQUE").contains("source_url");

        List<Map<String, Object>> foreignKeys = jdbcTemplate.queryForList(
            "SELECT conname, confdeltype FROM pg_catalog.pg_constraint "
                + "WHERE conname IN ("
                + "'article_image_feed_entry_id_fkey', 'fk_delivery_batch_item_image_item')");
        assertThat(foreignKeys).hasSize(2);
        for (Map<String, Object> foreignKey : foreignKeys) {
            assertThat(foreignKey.get("confdeltype")).isEqualTo("a");
            assertThat(foreignKey.get("conname")).isNotNull();
        }

        Integer savedImageComments = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM pg_catalog.pg_class c "
                + "JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace "
                + "WHERE n.nspname = 'app' AND c.relname IN ('article_image', 'delivery_batch_item_image') "
                + "AND pg_catalog.obj_description(c.oid, 'pg_class') IS NOT NULL",
            Integer.class);
        assertThat(savedImageComments).isEqualTo(2);
        Integer savedImageColumnComments = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM pg_catalog.pg_class c "
                + "JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace "
                + "JOIN pg_catalog.pg_attribute a ON a.attrelid = c.oid "
                + "WHERE n.nspname = 'app' AND c.relname IN ('article_image', 'delivery_batch_item_image') "
                + "AND a.attnum > 0 AND NOT a.attisdropped "
                + "AND col_description(c.oid, a.attnum) IS NOT NULL "
                + "AND btrim(col_description(c.oid, a.attnum)) <> ''",
            Integer.class);
        assertThat(savedImageColumnComments).isEqualTo(21);

        assertThat(jdbcTemplate.queryForObject(
            "SELECT indexdef FROM pg_catalog.pg_indexes "
                + "WHERE schemaname = 'app' AND indexname = 'idx_article_image_entry_ordinal'",
            String.class)).contains("feed_entry_id").contains("image_ordinal");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT indexdef FROM pg_catalog.pg_indexes "
                + "WHERE schemaname = 'app' AND indexname = 'idx_delivery_batch_item_image_batch'",
            String.class)).contains("batch_id").contains("feed_entry_id");
    }

    private int columnCount(String table) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM information_schema.columns "
                + "WHERE table_schema = 'app' AND table_name = ?",
            Integer.class,
            table);
        return count == null ? 0 : count;
    }

    private Map<String, Map<String, Object>> columns(String table) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            "SELECT column_name, data_type, is_nullable, character_maximum_length "
                + "FROM information_schema.columns "
                + "WHERE table_schema = 'app' AND table_name = ?",
            table);
        Map<String, Map<String, Object>> byName = new java.util.HashMap<>();
        for (Map<String, Object> row : rows) {
            byName.put((String) row.get("column_name"), row);
        }
        return byName;
    }

    private String constraintDefinition(String name) {
        return jdbcTemplate.queryForObject(
            "SELECT pg_get_constraintdef(oid) FROM pg_catalog.pg_constraint "
                + "WHERE conname = ?",
            String.class,
            name);
    }

    @Test
    void deliveryBatchItemContentSourceColumnHasConstraintAndComment() {
        String dataType = jdbcTemplate.queryForObject(
            "SELECT data_type FROM information_schema.columns "
                + "WHERE table_schema = 'app' AND table_name = 'delivery_batch_item' "
                + "AND column_name = 'content_source'",
            String.class);
        assertThat(dataType).isEqualTo("character varying");

        String comment = jdbcTemplate.queryForObject(
            "SELECT col_description(c.oid, a.attnum) "
                + "FROM pg_catalog.pg_class c "
                + "JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace "
                + "JOIN pg_catalog.pg_attribute a ON a.attrelid = c.oid "
                + "WHERE n.nspname = 'app' AND c.relname = 'delivery_batch_item' "
                + "AND a.attname = 'content_source'",
            String.class);
        assertThat(comment).contains("FULL_TEXT").contains("SUMMARY");

        String definition = jdbcTemplate.queryForObject(
            "SELECT pg_get_constraintdef(oid) FROM pg_catalog.pg_constraint "
                + "WHERE conname = 'ck_delivery_batch_item_content_source'",
            String.class);
        assertThat(definition).contains("FULL_TEXT").contains("SUMMARY");
    }

    @Test
    void filterRuleSubscriptionForeignKeyDoesNotCascadeDelete() {
        // confdeltype: a = NO ACTION；订阅删除时的过滤规则清理必须由 Java 业务层在同一事务内完成。
        String deleteAction = jdbcTemplate.queryForObject(
            "SELECT c.confdeltype FROM pg_catalog.pg_constraint c "
                + "WHERE c.conname = 'filter_rule_subscription_id_fkey' "
                + "AND c.conrelid = 'app.filter_rule'::regclass",
            String.class);

        assertThat(deleteAction).isEqualTo("a");
    }

    @Test
    void quartzTablesExistAndHaveComments() {
        List<String> tables = jdbcTemplate.queryForList(
            "SELECT table_name FROM information_schema.tables "
                + "WHERE table_schema = 'quartz' ORDER BY table_name",
            String.class);

        assertThat(tables).containsExactlyInAnyOrder(
            "qrtz_blob_triggers",
            "qrtz_calendars",
            "qrtz_cron_triggers",
            "qrtz_fired_triggers",
            "qrtz_job_details",
            "qrtz_locks",
            "qrtz_paused_trigger_grps",
            "qrtz_scheduler_state",
            "qrtz_simple_triggers",
            "qrtz_simprop_triggers",
            "qrtz_triggers");

        List<String> tablesWithoutComments = jdbcTemplate.queryForList(
            "SELECT c.relname FROM pg_catalog.pg_class c "
                + "JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace "
                + "WHERE n.nspname = 'quartz' AND c.relkind = 'r' "
                + "AND (pg_catalog.obj_description(c.oid, 'pg_class') IS NULL "
                + "OR btrim(pg_catalog.obj_description(c.oid, 'pg_class')) = '') "
                + "ORDER BY c.relname",
            String.class);
        assertThat(tablesWithoutComments).isEmpty();

        List<String> columnsWithoutComments = jdbcTemplate.queryForList(
            "SELECT c.relname || '.' || a.attname FROM pg_catalog.pg_class c "
                + "JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace "
                + "JOIN pg_catalog.pg_attribute a ON a.attrelid = c.oid "
                + "AND a.attnum > 0 AND NOT a.attisdropped "
                + "WHERE n.nspname = 'quartz' AND c.relkind = 'r' "
                + "AND (pg_catalog.col_description(c.oid, a.attnum) IS NULL "
                + "OR btrim(pg_catalog.col_description(c.oid, a.attnum)) = '') "
                + "ORDER BY c.relname, a.attnum",
            String.class);
        assertThat(columnsWithoutComments).isEmpty();
    }

    @Test
    void allBusinessTablesExistInAppSchema() {
        List<String> tables = jdbcTemplate.queryForList(
            "SELECT table_name FROM information_schema.tables WHERE table_schema = 'app'",
            String.class);

        assertThat(tables).containsAll(BUSINESS_TABLES);
    }

    @Test
    void allBusinessTablesAndColumnsHaveComments() {
        List<String> tablesWithoutComments = jdbcTemplate.queryForList(
            "SELECT c.relname FROM pg_catalog.pg_class c "
                + "JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace "
                + "WHERE n.nspname = 'app' AND c.relkind = 'r' "
                + "AND c.relname <> 'flyway_schema_history' "
                + "AND (pg_catalog.obj_description(c.oid, 'pg_class') IS NULL "
                + "OR btrim(pg_catalog.obj_description(c.oid, 'pg_class')) = '') "
                + "ORDER BY c.relname",
            String.class);
        assertThat(tablesWithoutComments).isEmpty();

        List<String> columnsWithoutComments = jdbcTemplate.queryForList(
            "SELECT c.relname || '.' || a.attname FROM pg_catalog.pg_class c "
                + "JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace "
                + "JOIN pg_catalog.pg_attribute a ON a.attrelid = c.oid "
                + "AND a.attnum > 0 AND NOT a.attisdropped "
                + "WHERE n.nspname = 'app' AND c.relkind = 'r' "
                + "AND c.relname <> 'flyway_schema_history' "
                + "AND (pg_catalog.col_description(c.oid, a.attnum) IS NULL "
                + "OR btrim(pg_catalog.col_description(c.oid, a.attnum)) = '') "
                + "ORDER BY c.relname, a.attnum",
            String.class);
        assertThat(columnsWithoutComments).isEmpty();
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
