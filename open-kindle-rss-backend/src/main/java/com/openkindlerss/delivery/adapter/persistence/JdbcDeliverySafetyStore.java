package com.openkindlerss.delivery.adapter.persistence;

import com.openkindlerss.delivery.application.DeliverySafetyStore;
import com.openkindlerss.delivery.domain.DeliverySafetyEvent;
import com.openkindlerss.delivery.domain.DeliverySafetyPauseReason;
import com.openkindlerss.delivery.domain.DeliverySafetyState;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;

/**
 * 自动投递安全门控与实例运行标记 JDBC 适配器。
 *
 * <p>安全状态与实例令牌均为单例行；审计事件仅记录事件类型、操作者 ID、原因与积压计数，
 * 不保存邮箱、正文或 secret。所有时间使用 UTC timestamptz。
 *
 * @author zhangjie
 */
@Component
public class JdbcDeliverySafetyStore implements DeliverySafetyStore {

    private static final RowMapper<DeliverySafetyState> STATE_ROW_MAPPER =
        (rs, rowNum) -> mapState(rs);

    private final JdbcTemplate jdbcTemplate;

    public JdbcDeliverySafetyStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public DeliverySafetyState findState() {
        return queryState("SELECT " + STATE_COLUMNS + " FROM app.delivery_safety_state WHERE id = 1");
    }

    @Override
    public DeliverySafetyState lockState() {
        return queryState("SELECT " + STATE_COLUMNS
            + " FROM app.delivery_safety_state WHERE id = 1 FOR UPDATE");
    }

    @Override
    public void updatePaused(
        DeliverySafetyPauseReason reason, Instant pausedAt, Instant updatedAt) {
        int updated = jdbcTemplate.update(
            "UPDATE app.delivery_safety_state SET auto_delivery_paused = true, "
                + "pause_reason = ?, paused_at = ?, updated_at = ? WHERE id = 1",
            reason.name(),
            Timestamp.from(pausedAt),
            Timestamp.from(updatedAt));
        if (updated != 1) {
            throw new IllegalStateException("Delivery safety state singleton row is missing");
        }
    }

    @Override
    public void updateResumed(Instant resumedAt, UUID actorUserId, Instant updatedAt) {
        int updated = jdbcTemplate.update(
            "UPDATE app.delivery_safety_state SET auto_delivery_paused = false, "
                + "pause_reason = NULL, paused_at = NULL, updated_at = ?, "
                + "last_resumed_at = ?, last_resumed_by_user_id = ? WHERE id = 1",
            Timestamp.from(updatedAt),
            Timestamp.from(resumedAt),
            actorUserId);
        if (updated != 1) {
            throw new IllegalStateException("Delivery safety state singleton row is missing");
        }
    }

    @Override
    public void insertEvent(DeliverySafetyEvent event) {
        jdbcTemplate.update(
            "INSERT INTO app.delivery_safety_event ("
                + "id, event_type, actor_user_id, pause_reason, uncertain_batch_count, "
                + "sending_batch_count, occurred_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
            event.id(),
            event.eventType().name(),
            event.actorUserId(),
            event.pauseReason() == null ? null : event.pauseReason().name(),
            event.uncertainBatchCount(),
            event.sendingBatchCount(),
            Timestamp.from(event.occurredAt()));
    }

    @Override
    public Optional<UUID> findInstanceToken() {
        return jdbcTemplate.query(
            "SELECT instance_token FROM app.runtime_instance_state WHERE id = 1",
            (rs, rowNum) -> rs.getObject("instance_token", UUID.class)).stream().findFirst();
    }

    @Override
    public void saveInstanceToken(UUID token, Instant updatedAt) {
        jdbcTemplate.update(
            "INSERT INTO app.runtime_instance_state (id, instance_token, updated_at) "
                + "VALUES (1, ?, ?) ON CONFLICT (id) DO UPDATE SET "
                + "instance_token = EXCLUDED.instance_token, updated_at = EXCLUDED.updated_at",
            token,
            Timestamp.from(updatedAt));
    }

    private static final String STATE_COLUMNS =
        "auto_delivery_paused, pause_reason, paused_at, updated_at, last_resumed_at, "
            + "last_resumed_by_user_id";

    private DeliverySafetyState queryState(String sql) {
        return jdbcTemplate.query(sql, STATE_ROW_MAPPER).stream()
            .findFirst()
            .orElseThrow(() -> new IllegalStateException(
                "Delivery safety state singleton row is missing"));
    }

    private static DeliverySafetyState mapState(ResultSet rs) throws SQLException {
        String reason = rs.getString("pause_reason");
        return new DeliverySafetyState(
            rs.getBoolean("auto_delivery_paused"),
            reason == null ? null : DeliverySafetyPauseReason.valueOf(reason),
            instant(rs, "paused_at"),
            instant(rs, "updated_at"),
            instant(rs, "last_resumed_at"),
            rs.getObject("last_resumed_by_user_id", UUID.class));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }
}
