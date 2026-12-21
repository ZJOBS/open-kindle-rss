package com.openkindlerss.library.adapter.persistence;

import com.openkindlerss.library.application.EntrySummary;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;

/**
 * 把条目查询结果集映射为应用层 {@link EntrySummary}。
 *
 * <p>查询列别名必须包含 {@code id}、{@code feed_source_id}、{@code source_title}、
 * {@code source_site_url}、{@code title}、{@code author}、{@code summary}、
 * {@code canonical_url}、{@code published_at}、{@code first_seen_at}、
 * {@code last_seen_at} 与 {@code favorite}。
 *
 * @author zhangjie
 */
final class EntrySummaryRowMapper {

    private EntrySummaryRowMapper() {
    }

    static EntrySummary map(ResultSet rs) throws SQLException {
        return new EntrySummary(
            rs.getObject("id", java.util.UUID.class),
            rs.getObject("feed_source_id", java.util.UUID.class),
            rs.getString("source_title"),
            rs.getString("source_site_url"),
            rs.getString("title"),
            rs.getString("author"),
            rs.getString("summary"),
            rs.getString("canonical_url"),
            instant(rs, "published_at"),
            instant(rs, "first_seen_at"),
            instant(rs, "last_seen_at"),
            rs.getBoolean("favorite"));
    }

    static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }
}
