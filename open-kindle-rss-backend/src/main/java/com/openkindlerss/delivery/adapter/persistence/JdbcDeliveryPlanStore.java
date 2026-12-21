package com.openkindlerss.delivery.adapter.persistence;

import com.openkindlerss.delivery.application.DeliveryPlanDraft;
import com.openkindlerss.delivery.application.DeliveryPlanStore;
import com.openkindlerss.delivery.domain.DeliveryPlan;
import com.openkindlerss.delivery.domain.DeliveryWindowPolicy;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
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
            + "rule_version, plan_version, updated_at";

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
    @Transactional
    public DeliveryPlan upsert(DeliveryPlanDraft draft) {
        String scheduleConfigJson = "{\"windowPolicy\":\"" + draft.windowPolicy().name() + "\"}";
        String sql = "INSERT INTO app.delivery_plan ("
            + "id, user_id, enabled, kindle_email, timezone, local_time, schedule_config, "
            + "rule_version, plan_version, updated_at"
            + ") VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?, 1, ?) "
            + "ON CONFLICT (user_id) DO UPDATE SET "
            + "enabled = EXCLUDED.enabled, "
            + "kindle_email = EXCLUDED.kindle_email, "
            + "timezone = EXCLUDED.timezone, "
            + "local_time = EXCLUDED.local_time, "
            + "schedule_config = EXCLUDED.schedule_config, "
            + "rule_version = EXCLUDED.rule_version, "
            + "plan_version = delivery_plan.plan_version + 1, "
            + "updated_at = EXCLUDED.updated_at "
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
            Timestamp.from(draft.updatedAt()));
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
            updated);
    }
}
