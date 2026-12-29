package com.openkindlerss.operations.adapter.persistence;

import com.openkindlerss.operations.application.PrivacyDeletionAuditRecord;
import com.openkindlerss.operations.application.PrivacyDeletionAuditStore;

import java.sql.Timestamp;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 用户隐私删除审计 JDBC 持久化适配器。
 *
 * @author zhangjie
 */
@Component
public class JdbcPrivacyDeletionAuditStore implements PrivacyDeletionAuditStore {

    private final JdbcTemplate jdbcTemplate;

    public JdbcPrivacyDeletionAuditStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void save(PrivacyDeletionAuditRecord record) {
        jdbcTemplate.update(
            "INSERT INTO app.privacy_deletion_audit ("
                + "id, user_id, deleted_at, login_tokens, sessions, subscriptions, feed_groups, "
                + "filter_rules, favorites, delivery_plans, delivery_batches, delivery_batch_items, "
                + "delivery_attempts, delivery_schedule_runs, delivery_backlog_releases, "
                + "delivery_resend_links_unlinked, artifact_files"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            record.id(),
            record.userId(),
            Timestamp.from(record.deletedAt()),
            record.loginTokens(),
            record.sessions(),
            record.subscriptions(),
            record.feedGroups(),
            record.filterRules(),
            record.favorites(),
            record.deliveryPlans(),
            record.deliveryBatches(),
            record.deliveryBatchItems(),
            record.deliveryAttempts(),
            record.deliveryScheduleRuns(),
            record.deliveryBacklogReleases(),
            record.deliveryResendLinksUnlinked(),
            record.artifactFiles());
    }
}
