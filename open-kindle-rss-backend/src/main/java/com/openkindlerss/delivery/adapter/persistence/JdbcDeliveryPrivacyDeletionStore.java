package com.openkindlerss.delivery.adapter.persistence;

import com.openkindlerss.delivery.application.DeliveryPrivacyDeletionStore;
import com.openkindlerss.delivery.application.DeliveryPrivacyDeletionSummary;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 投递模块隐私删除 JDBC 持久化适配器。
 *
 * <p>执行删除前按计划行→批次行顺序加行锁，使自动调度与构建/发送领取跳过被锁定批次；
 * 冲突状态由上层应用服务拒绝整个事务。删除按依赖顺序执行，不依赖数据库级联删除。
 *
 * @author zhangjie
 */
@Component
public class JdbcDeliveryPrivacyDeletionStore implements DeliveryPrivacyDeletionStore {

    private final JdbcTemplate jdbcTemplate;

    public JdbcDeliveryPrivacyDeletionStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public DeliveryPrivacyDeletionSummary summarize(UUID userId) {
        return querySummary(userId, false);
    }

    @Override
    public DeliveryPrivacyDeletionSummary lockAndSummarize(UUID userId) {
        // 先锁计划行，阻塞自动调度对同一用户计划的窗口推进/批次创建，再锁全部批次行。
        jdbcTemplate.queryForList(
            "SELECT id FROM app.delivery_plan WHERE user_id = ? FOR UPDATE",
            UUID.class,
            userId);
        List<String> statuses = jdbcTemplate.query(
            "SELECT status FROM app.delivery_batch WHERE user_id = ? ORDER BY id FOR UPDATE",
            (rs, rowNum) -> rs.getString("status"),
            userId);
        boolean inProgress = statuses.stream()
            .anyMatch(status -> "BUILDING".equals(status) || "SENDING".equals(status));
        return querySummary(userId, inProgress);
    }

    private DeliveryPrivacyDeletionSummary querySummary(UUID userId, boolean inProgressBatch) {
        int plans = count("SELECT count(*) FROM app.delivery_plan WHERE user_id = ?", userId);
        int batches = count("SELECT count(*) FROM app.delivery_batch WHERE user_id = ?", userId);
        int batchItems = count(
            "SELECT count(*) FROM app.delivery_batch_item i "
                + "JOIN app.delivery_batch b ON b.id = i.batch_id WHERE b.user_id = ?",
            userId);
        int attempts = count(
            "SELECT count(*) FROM app.delivery_attempt a "
                + "JOIN app.delivery_batch b ON b.id = a.batch_id WHERE b.user_id = ?",
            userId);
        int scheduleRuns = count(
            "SELECT count(*) FROM app.delivery_schedule_run WHERE user_id = ?", userId);
        int backlogReleases = count(
            "SELECT count(*) FROM app.delivery_backlog_release "
                + "WHERE user_id = ? OR actor_user_id = ?",
            userId,
            userId);
        int resendLinksUnlinked = count(
            "SELECT count(*) FROM app.delivery_batch b "
                + "WHERE b.user_id <> ? AND b.resent_from_batch_id IN ("
                + "SELECT id FROM app.delivery_batch WHERE user_id = ?)",
            userId,
            userId);
        List<String> artifactLocations = jdbcTemplate.query(
            "SELECT artifact_location FROM app.delivery_batch "
                + "WHERE user_id = ? AND artifact_location IS NOT NULL "
                + "ORDER BY created_at ASC, id ASC",
            (rs, rowNum) -> rs.getString("artifact_location"),
            userId);
        return new DeliveryPrivacyDeletionSummary(
            plans,
            batches,
            batchItems,
            attempts,
            scheduleRuns,
            backlogReleases,
            resendLinksUnlinked,
            artifactLocations,
            inProgressBatch);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    @Override
    public int deleteAllForUser(UUID userId) {
        // 先解除其他用户批次指向本用户批次的重发审计关联（NO ACTION 外键），并记录解除数量；
        // 同时清空本用户批次之间的重发引用，确保随后按依赖顺序显式删除不依赖数据库级联。
        int resendLinksUnlinked = jdbcTemplate.update(
            "UPDATE app.delivery_batch SET resent_from_batch_id = NULL "
                + "WHERE user_id <> ? AND resent_from_batch_id IN "
                + "(SELECT id FROM app.delivery_batch WHERE user_id = ?)",
            userId,
            userId);
        jdbcTemplate.update(
            "UPDATE app.delivery_batch SET resent_from_batch_id = NULL "
                + "WHERE user_id = ? AND resent_from_batch_id IS NOT NULL",
            userId);
        jdbcTemplate.update(
            "DELETE FROM app.delivery_schedule_run WHERE user_id = ? "
                + "OR batch_id IN (SELECT id FROM app.delivery_batch WHERE user_id = ?)",
            userId,
            userId);
        jdbcTemplate.update(
            "DELETE FROM app.delivery_backlog_release WHERE user_id = ? OR actor_user_id = ?",
            userId,
            userId);
        jdbcTemplate.update(
            "DELETE FROM app.delivery_attempt WHERE batch_id IN "
                + "(SELECT id FROM app.delivery_batch WHERE user_id = ?)",
            userId);
        jdbcTemplate.update(
            "DELETE FROM app.delivery_batch_item_image WHERE batch_id IN "
                + "(SELECT id FROM app.delivery_batch WHERE user_id = ?)",
            userId);
        jdbcTemplate.update(
            "DELETE FROM app.delivery_batch_item WHERE batch_id IN "
                + "(SELECT id FROM app.delivery_batch WHERE user_id = ?)",
            userId);
        jdbcTemplate.update("DELETE FROM app.delivery_batch WHERE user_id = ?", userId);
        jdbcTemplate.update("DELETE FROM app.delivery_plan WHERE user_id = ?", userId);
        return resendLinksUnlinked;
    }
}
