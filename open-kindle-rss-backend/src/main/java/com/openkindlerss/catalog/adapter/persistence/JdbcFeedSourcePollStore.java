package com.openkindlerss.catalog.adapter.persistence;

import com.openkindlerss.catalog.application.FeedSourcePollStore;
import com.openkindlerss.catalog.application.FeedSourceStatusSummary;
import com.openkindlerss.catalog.application.PollableFeedSource;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Feed 源轮询租约的 JDBC 持久化适配器。
 *
 * <p>使用 {@code UPDATE ... WHERE} 条件更新原子领取租约，避免多个 worker 同时轮询同一源；
 * 外部网络调用不在数据库事务内进行。
 *
 * @author zhangjie
 */
@Component
public class JdbcFeedSourcePollStore implements FeedSourcePollStore {

    private final JdbcTemplate jdbcTemplate;

    public JdbcFeedSourcePollStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<UUID> findDueSourceIds(Instant now, int limit) {
        return jdbcTemplate.query(
            "SELECT id FROM app.feed_source "
                + "WHERE status = 'ACTIVE' "
                + "AND (poll_status = 'POLLING' "
                + "OR (poll_status IN ('IDLE', 'RETRY_WAIT') "
                + "AND (next_poll_at IS NULL OR next_poll_at <= ?))) "
                + "AND (lease_until IS NULL OR lease_until <= ?) "
                + "ORDER BY next_poll_at NULLS FIRST, id "
                + "LIMIT ?",
            (rs, rowNum) -> rs.getObject("id", UUID.class),
            Timestamp.from(now),
            Timestamp.from(now),
            limit);
    }

    @Override
    public Optional<PollableFeedSource> findPollable(UUID id) {
        List<PollableFeedSource> rows = jdbcTemplate.query(
            "SELECT id, feed_url, status, etag, last_modified, failure_count, next_poll_at "
                + "FROM app.feed_source WHERE id = ?",
            (rs, rowNum) -> new PollableFeedSource(
                rs.getObject("id", UUID.class),
                rs.getString("feed_url"),
                rs.getString("status"),
                rs.getString("etag"),
                rs.getString("last_modified"),
                rs.getInt("failure_count"),
                instant(rs, "next_poll_at")),
            id);
        return rows.stream().findFirst();
    }

    @Override
    public Optional<PollableFeedSource> claim(
        UUID id, String owner, Instant now, Duration lease, boolean force) {
        String dueCondition = force ? "" : "AND (next_poll_at IS NULL OR next_poll_at <= ?) ";
        Object[] arguments = force
            ? new Object[] {
                owner,
                Timestamp.from(now.plus(lease)),
                Timestamp.from(now),
                id,
                Timestamp.from(now)
            }
            : new Object[] {
                owner,
                Timestamp.from(now.plus(lease)),
                Timestamp.from(now),
                id,
                Timestamp.from(now),
                Timestamp.from(now)
            };
        int updated = jdbcTemplate.update(
            "UPDATE app.feed_source "
                + "SET poll_status = 'POLLING', lease_owner = ?, lease_until = ?, updated_at = ? "
                + "WHERE id = ? AND status = 'ACTIVE' "
                + "AND (lease_until IS NULL OR lease_until <= ?) "
                + dueCondition,
            arguments);
        if (updated != 1) {
            return Optional.empty();
        }
        return findPollable(id);
    }

    @Override
    public boolean markSuccess(
        UUID id,
        String owner,
        Instant now,
        Instant nextPollAt,
        String etag,
        String lastModified) {
        return jdbcTemplate.update(
            "UPDATE app.feed_source "
                + "SET status = 'ACTIVE', poll_status = 'IDLE', failure_count = 0, "
                + "last_error_code = NULL, lease_owner = NULL, lease_until = NULL, "
                + "last_polled_at = ?, next_poll_at = ?, "
                + "etag = ?, last_modified = ?, "
                + "updated_at = ? "
                + "WHERE id = ? AND lease_owner = ?",
            Timestamp.from(now),
            Timestamp.from(nextPollAt),
            etag,
            lastModified,
            Timestamp.from(now),
            id,
            owner) == 1;
    }

    @Override
    public boolean markFailure(
        UUID id,
        String owner,
        Instant now,
        Instant nextPollAt,
        String errorCode,
        boolean invalid) {
        return jdbcTemplate.update(
            "UPDATE app.feed_source "
                + "SET status = CASE WHEN ? THEN 'INVALID' ELSE status END, "
                + "poll_status = CASE WHEN ? THEN 'IDLE' ELSE 'RETRY_WAIT' END, "
                + "failure_count = failure_count + 1, last_error_code = ?, "
                + "last_polled_at = ?, next_poll_at = ?, lease_owner = NULL, lease_until = NULL, "
                + "updated_at = ? "
                + "WHERE id = ? AND lease_owner = ?",
            invalid,
            invalid,
            errorCode,
            Timestamp.from(now),
            nextPollAt == null ? null : Timestamp.from(nextPollAt),
            Timestamp.from(now),
            id,
            owner) == 1;
    }

    @Override
    public int countStalePollingLeases(Instant now) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.feed_source WHERE poll_status = 'POLLING' "
                + "AND (lease_until IS NULL OR lease_until <= ?)",
            Integer.class,
            Timestamp.from(now));
        return count == null ? 0 : count;
    }

    @Override
    public FeedSourceStatusSummary statusSummary(Instant now) {
        return jdbcTemplate.queryForObject(
            "SELECT count(*) AS total_sources, "
                + "count(*) FILTER (WHERE status = 'ACTIVE') AS active_sources, "
                + "count(*) FILTER (WHERE status = 'DISABLED') AS disabled_sources, "
                + "count(*) FILTER (WHERE status = 'INVALID') AS invalid_sources, "
                + "count(*) FILTER (WHERE poll_status = 'IDLE') AS idle_sources, "
                + "count(*) FILTER (WHERE poll_status = 'POLLING') AS polling_sources, "
                + "count(*) FILTER (WHERE poll_status = 'RETRY_WAIT') AS retry_wait_sources, "
                + "count(*) FILTER (WHERE failure_count > 0) AS sources_with_failures, "
                + "count(*) FILTER (WHERE poll_status = 'POLLING' "
                + "AND (lease_until IS NULL OR lease_until <= ?)) AS stale_polling_leases "
                + "FROM app.feed_source",
            (rs, rowNum) -> new FeedSourceStatusSummary(
                rs.getInt("total_sources"),
                rs.getInt("active_sources"),
                rs.getInt("disabled_sources"),
                rs.getInt("invalid_sources"),
                rs.getInt("idle_sources"),
                rs.getInt("polling_sources"),
                rs.getInt("retry_wait_sources"),
                rs.getInt("sources_with_failures"),
                rs.getInt("stale_polling_leases")),
            Timestamp.from(now));
    }

    private static Instant instant(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }
}
