package com.openkindlerss.delivery.adapter.persistence;

import com.openkindlerss.delivery.application.DeliveryBacklogReleaseStore;
import com.openkindlerss.delivery.domain.DeliveryBacklogRelease;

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
 * 自动投递跨窗口积压人工释放审计 JDBC 适配器。
 *
 * <p>仅保存操作元数据与计数，不保存邮箱、正文或 artifact 路径。
 *
 * @author zhangjie
 */
@Component
public class JdbcDeliveryBacklogReleaseStore implements DeliveryBacklogReleaseStore {

    private static final RowMapper<DeliveryBacklogRelease> ROW_MAPPER =
        (rs, rowNum) -> mapRelease(rs);

    private final JdbcTemplate jdbcTemplate;

    public JdbcDeliveryBacklogReleaseStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void insert(DeliveryBacklogRelease release) {
        jdbcTemplate.update(
            "INSERT INTO app.delivery_backlog_release ("
                + "id, user_id, plan_version, released_through, pending_windows, "
                + "actor_user_id, released_at"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?)",
            release.id(),
            release.userId(),
            release.planVersion(),
            Timestamp.from(release.releasedThrough()),
            release.pendingWindows(),
            release.actorUserId(),
            Timestamp.from(release.releasedAt()));
    }

    @Override
    public Optional<DeliveryBacklogRelease> findLatestByUserId(UUID userId) {
        return jdbcTemplate.query(
            "SELECT id, user_id, plan_version, released_through, pending_windows, "
                + "actor_user_id, released_at "
                + "FROM app.delivery_backlog_release WHERE user_id = ? "
                + "ORDER BY released_at DESC, id DESC LIMIT 1",
            ROW_MAPPER,
            userId).stream().findFirst();
    }

    private static DeliveryBacklogRelease mapRelease(ResultSet rs) throws SQLException {
        return new DeliveryBacklogRelease(
            rs.getObject("id", UUID.class),
            rs.getObject("user_id", UUID.class),
            rs.getInt("plan_version"),
            instant(rs, "released_through"),
            rs.getInt("pending_windows"),
            rs.getObject("actor_user_id", UUID.class),
            instant(rs, "released_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }
}
