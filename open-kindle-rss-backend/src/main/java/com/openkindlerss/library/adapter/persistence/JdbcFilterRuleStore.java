package com.openkindlerss.library.adapter.persistence;

import com.openkindlerss.library.application.FilterCandidate;
import com.openkindlerss.library.application.FilterRuleDraft;
import com.openkindlerss.library.application.FilterRuleStore;
import com.openkindlerss.library.domain.FilterField;
import com.openkindlerss.library.domain.FilterOperator;
import com.openkindlerss.library.domain.FilterRule;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 过滤规则与预览候选条目 JDBC 持久化适配器。
 *
 * <p>所有规则读写都带当前 {@code user_id} 条件；排序使用
 * {@code position ASC, created_at ASC, id ASC} 保证顺序稳定。创建时 position 追加到当前用户末尾。
 * 预览候选只读取当前用户订阅关系覆盖的来源条目，BODY 纯文本仅在 {@code article_content.status='READY'}
 * 时返回，不读取原始 HTML。
 *
 * @author zhangjie
 */
@Component
public class JdbcFilterRuleStore implements FilterRuleStore {

    private static final String RULE_COLUMNS =
        "id, user_id, subscription_id, name, field, operator, value, enabled, position, "
            + "created_at, updated_at";

    private static final String CANDIDATE_SELECT = """
        SELECT e.id,
               e.feed_source_id,
               fs.title AS source_title,
               fs.site_url AS source_site_url,
               e.title,
               e.author,
               e.summary,
               e.canonical_url,
               e.published_at,
               e.first_seen_at,
               e.last_seen_at,
               EXISTS (
                   SELECT 1 FROM app.favorite f
                   WHERE f.user_id = ? AND f.feed_entry_id = e.id
               ) AS favorite,
               CASE WHEN ac.status = 'READY' THEN ac.plain_text ELSE NULL END AS body_text
        FROM app.feed_entry e
        JOIN app.feed_source fs ON fs.id = e.feed_source_id
        LEFT JOIN app.article_content ac ON ac.feed_entry_id = e.id
        WHERE EXISTS (
            SELECT 1 FROM app.subscription s
            WHERE s.user_id = ? AND s.feed_source_id = e.feed_source_id
        )
        ORDER BY COALESCE(e.published_at, e.first_seen_at) DESC, e.id DESC
        LIMIT ?
        """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcFilterRuleStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<FilterRule> listForUser(UUID userId) {
        return jdbcTemplate.query(
            "SELECT " + RULE_COLUMNS + " FROM app.filter_rule "
                + "WHERE user_id = ? "
                + "ORDER BY position ASC, created_at ASC, id ASC",
            (rs, rowNum) -> mapRule(rs),
            userId);
    }

    @Override
    public Optional<FilterRule> findOwned(UUID id, UUID userId) {
        return jdbcTemplate.query(
            "SELECT " + RULE_COLUMNS + " FROM app.filter_rule "
                + "WHERE id = ? AND user_id = ?",
            (rs, rowNum) -> mapRule(rs),
            id,
            userId).stream().findFirst();
    }

    @Override
    @Transactional
    public FilterRule create(FilterRuleDraft draft) {
        Integer nextPosition = jdbcTemplate.queryForObject(
            "SELECT COALESCE(MAX(position), -1) + 1 FROM app.filter_rule WHERE user_id = ?",
            Integer.class,
            draft.userId());
        int position = nextPosition == null ? 0 : nextPosition;
        jdbcTemplate.update(
            "INSERT INTO app.filter_rule ("
                + "id, user_id, subscription_id, name, field, operator, value, enabled, "
                + "position, created_at, updated_at"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            ps -> {
                ps.setObject(1, draft.id());
                ps.setObject(2, draft.userId());
                setNullableUuid(ps, 3, draft.subscriptionId());
                ps.setString(4, draft.name());
                ps.setString(5, draft.field().name());
                ps.setString(6, draft.operator().name());
                ps.setString(7, draft.value());
                ps.setBoolean(8, draft.enabled());
                ps.setInt(9, position);
                Timestamp now = Timestamp.from(draft.now());
                ps.setTimestamp(10, now);
                ps.setTimestamp(11, now);
            });
        return new FilterRule(
            draft.id(),
            draft.userId(),
            draft.subscriptionId(),
            draft.name(),
            draft.field(),
            draft.operator(),
            draft.value(),
            draft.enabled(),
            position,
            draft.now(),
            draft.now());
    }

    @Override
    public Optional<FilterRule> update(
        UUID id,
        UUID userId,
        UUID subscriptionId,
        String name,
        FilterField field,
        FilterOperator operator,
        String value,
        boolean enabled,
        int position,
        Instant now) {
        int updated = jdbcTemplate.update(
            "UPDATE app.filter_rule SET "
                + "subscription_id = ?, name = ?, field = ?, operator = ?, value = ?, "
                + "enabled = ?, position = ?, updated_at = ? "
                + "WHERE id = ? AND user_id = ?",
            ps -> {
                setNullableUuid(ps, 1, subscriptionId);
                ps.setString(2, name);
                ps.setString(3, field.name());
                ps.setString(4, operator.name());
                ps.setString(5, value);
                ps.setBoolean(6, enabled);
                ps.setInt(7, position);
                ps.setTimestamp(8, Timestamp.from(now));
                ps.setObject(9, id);
                ps.setObject(10, userId);
            });
        if (updated == 0) {
            return Optional.empty();
        }
        return findOwned(id, userId);
    }

    @Override
    public boolean delete(UUID id, UUID userId) {
        return jdbcTemplate.update(
            "DELETE FROM app.filter_rule WHERE id = ? AND user_id = ?",
            id,
            userId) == 1;
    }

    @Override
    @Transactional
    public int deleteScopedToSubscription(UUID userId, UUID subscriptionId) {
        return jdbcTemplate.update(
            "DELETE FROM app.filter_rule WHERE user_id = ? AND subscription_id = ?",
            userId,
            subscriptionId);
    }

    @Override
    public int countByUserId(UUID userId) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.filter_rule WHERE user_id = ?",
            Integer.class,
            userId);
        return count == null ? 0 : count;
    }

    @Override
    public int deleteByUserId(UUID userId) {
        return jdbcTemplate.update("DELETE FROM app.filter_rule WHERE user_id = ?", userId);
    }

    @Override
    public List<FilterCandidate> listRecentVisible(UUID userId, int limit) {
        return jdbcTemplate.query(
            CANDIDATE_SELECT,
            (rs, rowNum) -> new FilterCandidate(
                EntrySummaryRowMapper.map(rs),
                rs.getString("body_text")),
            userId,
            userId,
            limit);
    }

    private static void setNullableUuid(PreparedStatement ps, int index, UUID value)
        throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.OTHER);
        } else {
            ps.setObject(index, value);
        }
    }

    private static FilterRule mapRule(ResultSet rs) throws SQLException {
        return new FilterRule(
            rs.getObject("id", UUID.class),
            rs.getObject("user_id", UUID.class),
            rs.getObject("subscription_id", UUID.class),
            rs.getString("name"),
            FilterField.valueOf(rs.getString("field")),
            FilterOperator.valueOf(rs.getString("operator")),
            rs.getString("value"),
            rs.getBoolean("enabled"),
            rs.getInt("position"),
            EntrySummaryRowMapper.instant(rs, "created_at"),
            EntrySummaryRowMapper.instant(rs, "updated_at"));
    }
}
