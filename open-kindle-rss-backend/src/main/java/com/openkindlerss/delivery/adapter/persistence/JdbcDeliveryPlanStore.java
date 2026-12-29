package com.openkindlerss.delivery.adapter.persistence;

import com.openkindlerss.delivery.application.DeliveryPlanDraft;
import com.openkindlerss.delivery.application.DeliveryPlanStore;
import com.openkindlerss.delivery.domain.DeliveryPlan;
import com.openkindlerss.delivery.domain.DeliveryWindow;
import com.openkindlerss.delivery.domain.DeliveryWindowPolicy;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 投递计划 JDBC 持久化适配器。
 *
 * <p>每个用户最多一条记录，使用 {@code ON CONFLICT (user_id) DO UPDATE} 原子保存并递增
 * {@code plan_version}；所有读写以用户 ID 为条件，{@code schedule_config} 只写入服务端校验后的
 * 规范化 JSON。SMTP 凭据不属于该表。
 *
 * @author zhangjie
 */
@Component
public class JdbcDeliveryPlanStore implements DeliveryPlanStore {

    private static final String PLAN_COLUMNS =
        "id, user_id, enabled, kindle_email, timezone, local_time, "
            + "schedule_config->>'windowPolicy' AS window_policy, "
            + "rule_version, plan_version, updated_at, next_window_start, next_window_end, "
            + "backlog_hold_since, backlog_released_through";

    private static final RowMapper<DeliveryPlan> PLAN_ROW_MAPPER =
        (rs, rowNum) -> mapPlan(rs);

    private final JdbcTemplate jdbcTemplate;

    public JdbcDeliveryPlanStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<DeliveryPlan> findByUserId(UUID userId) {
        return jdbcTemplate.query(
            "SELECT " + PLAN_COLUMNS + " FROM app.delivery_plan WHERE user_id = ?",
            PLAN_ROW_MAPPER,
            userId).stream().findFirst();
    }

    @Override
    public Optional<DeliveryPlan> lockByUserId(UUID userId) {
        return jdbcTemplate.query(
            "SELECT " + PLAN_COLUMNS + " FROM app.delivery_plan "
                + "WHERE user_id = ? FOR UPDATE",
            PLAN_ROW_MAPPER,
            userId).stream().findFirst();
    }

    @Override
    public List<DeliveryPlan> findDueSchedules(Instant now, int limit) {
        return jdbcTemplate.query(
            "SELECT " + PLAN_COLUMNS + " FROM app.delivery_plan "
                + "WHERE enabled = true AND backlog_hold_since IS NULL "
                + "AND (next_window_end IS NULL OR next_window_end <= ?) "
                + "ORDER BY COALESCE(next_window_end, updated_at) ASC, user_id ASC LIMIT ?",
            PLAN_ROW_MAPPER,
            Timestamp.from(now),
            limit);
    }

    @Override
    @Transactional
    public DeliveryPlan upsert(DeliveryPlanDraft draft) {
        Optional<DeliveryPlan> existing = lockByUserId(draft.userId());
        boolean preserveCursor = existing.isPresent()
            && existing.get().enabled()
            && draft.enabled()
            && existing.get().nextWindowStart() != null
            && existing.get().nextWindowEnd() != null
            && existing.get().timezone().equals(draft.timezone())
            && existing.get().localTime().equals(draft.localTime())
            && existing.get().windowPolicy() == draft.windowPolicy();
        Instant nextWindowStart = null;
        Instant nextWindowEnd = null;
        Instant backlogHoldSince = null;
        Instant backlogReleasedThrough = null;
        if (draft.enabled()) {
            if (preserveCursor) {
                nextWindowStart = existing.get().nextWindowStart();
                nextWindowEnd = existing.get().nextWindowEnd();
                // 非调度规则编辑保留积压挂起/释放状态，避免通过改邮箱意外绕过或重置人工确认。
                backlogHoldSince = existing.get().backlogHoldSince();
                backlogReleasedThrough = existing.get().backlogReleasedThrough();
            } else {
                // 首次启用、重新启用或计划时间规则变更时，从当前时刻之后的下一个日边界开始。
                DeliveryWindow window = draft.windowPolicy().nextWindowAt(
                    draft.updatedAt(), draft.localTime(), ZoneId.of(draft.timezone()));
                nextWindowStart = window.start();
                nextWindowEnd = window.end();
            }
        }
        String scheduleConfigJson = "{\"windowPolicy\":\"" + draft.windowPolicy().name() + "\"}";
        String sql = "INSERT INTO app.delivery_plan ("
            + "id, user_id, enabled, kindle_email, timezone, local_time, schedule_config, "
            + "rule_version, plan_version, updated_at, next_window_start, next_window_end, "
            + "backlog_hold_since, backlog_released_through"
            + ") VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?, 1, ?, ?, ?, ?, ?) "
            + "ON CONFLICT (user_id) DO UPDATE SET "
            + "enabled = EXCLUDED.enabled, "
            + "kindle_email = EXCLUDED.kindle_email, "
            + "timezone = EXCLUDED.timezone, "
            + "local_time = EXCLUDED.local_time, "
            + "schedule_config = EXCLUDED.schedule_config, "
            + "rule_version = EXCLUDED.rule_version, "
            + "plan_version = delivery_plan.plan_version + 1, "
            + "updated_at = EXCLUDED.updated_at, "
            + "next_window_start = EXCLUDED.next_window_start, "
            + "next_window_end = EXCLUDED.next_window_end, "
            + "backlog_hold_since = EXCLUDED.backlog_hold_since, "
            + "backlog_released_through = EXCLUDED.backlog_released_through "
            + "RETURNING " + PLAN_COLUMNS;
        return jdbcTemplate.queryForObject(
            sql,
            PLAN_ROW_MAPPER,
            UUID.randomUUID(),
            draft.userId(),
            draft.enabled(),
            draft.kindleEmail(),
            draft.timezone(),
            draft.localTime(),
            scheduleConfigJson,
            draft.windowPolicy().policyVersion(),
            Timestamp.from(draft.updatedAt()),
            nextWindowStart == null ? null : Timestamp.from(nextWindowStart),
            nextWindowEnd == null ? null : Timestamp.from(nextWindowEnd),
            backlogHoldSince == null ? null : Timestamp.from(backlogHoldSince),
            backlogReleasedThrough == null ? null : Timestamp.from(backlogReleasedThrough));
    }

    @Override
    public boolean initializeSchedule(
        UUID userId, Instant nextWindowStart, Instant nextWindowEnd) {
        return jdbcTemplate.update(
            "UPDATE app.delivery_plan SET next_window_start = ?, next_window_end = ? "
                + "WHERE user_id = ? AND enabled = true AND next_window_end IS NULL",
            Timestamp.from(nextWindowStart),
            Timestamp.from(nextWindowEnd),
            userId) == 1;
    }

    @Override
    public boolean advanceSchedule(
        UUID userId,
        int expectedPlanVersion,
        Instant expectedWindowEnd,
        Instant nextWindowStart,
        Instant nextWindowEnd) {
        return jdbcTemplate.update(
            "UPDATE app.delivery_plan SET next_window_start = ?, next_window_end = ?, "
                + "backlog_released_through = CASE "
                + "WHEN backlog_released_through IS NOT NULL AND ? > backlog_released_through "
                + "THEN NULL ELSE backlog_released_through END "
                + "WHERE user_id = ? AND enabled = true AND plan_version = ? "
                + "AND next_window_end = ?",
            Timestamp.from(nextWindowStart),
            Timestamp.from(nextWindowEnd),
            Timestamp.from(nextWindowEnd),
            userId,
            expectedPlanVersion,
            Timestamp.from(expectedWindowEnd)) == 1;
    }

    @Override
    public boolean markBacklogHold(UUID userId, Instant holdSince) {
        return jdbcTemplate.update(
            "UPDATE app.delivery_plan SET backlog_hold_since = ? "
                + "WHERE user_id = ? AND enabled = true AND next_window_end IS NOT NULL "
                + "AND backlog_hold_since IS NULL",
            Timestamp.from(holdSince),
            userId) == 1;
    }

    @Override
    public boolean releaseBacklog(UUID userId, Instant releasedThrough) {
        return jdbcTemplate.update(
            "UPDATE app.delivery_plan SET backlog_released_through = ?, "
                + "backlog_hold_since = NULL "
                + "WHERE user_id = ? AND enabled = true AND next_window_end IS NOT NULL",
            Timestamp.from(releasedThrough),
            userId) == 1;
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static DeliveryPlan mapPlan(ResultSet rs) throws SQLException {
        int ruleVersion = rs.getInt("rule_version");
        String windowPolicyName = rs.getString("window_policy");
        DeliveryWindowPolicy windowPolicy = windowPolicyName == null
            ? DeliveryWindowPolicy.fromVersion(ruleVersion)
            : DeliveryWindowPolicy.valueOf(windowPolicyName);
        Timestamp updatedAt = rs.getTimestamp("updated_at");
        Instant updated = updatedAt == null ? null : updatedAt.toInstant();
        return new DeliveryPlan(
            rs.getObject("id", UUID.class),
            rs.getObject("user_id", UUID.class),
            rs.getBoolean("enabled"),
            rs.getString("kindle_email"),
            rs.getString("timezone"),
            rs.getObject("local_time", java.time.LocalTime.class),
            windowPolicy,
            ruleVersion,
            rs.getInt("plan_version"),
            updated,
            instant(rs, "next_window_start"),
            instant(rs, "next_window_end"),
            instant(rs, "backlog_hold_since"),
            instant(rs, "backlog_released_through"));
    }
}
