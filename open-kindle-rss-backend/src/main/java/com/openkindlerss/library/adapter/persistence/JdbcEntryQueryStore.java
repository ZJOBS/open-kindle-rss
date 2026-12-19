package com.openkindlerss.library.adapter.persistence;

import com.openkindlerss.library.application.EntryQueryStore;
import com.openkindlerss.library.application.EntrySummary;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 条目详情 JDBC 查询适配器。
 *
 * <p>可见性条件与元数据查询在同一条 SQL 中完成：用户必须订阅条目所属源，或已收藏该条目；
 * 不满足条件时返回空，由应用服务统一映射为 404。
 *
 * @author zhangjie
 */
@Component
public class JdbcEntryQueryStore implements EntryQueryStore {

    private final JdbcTemplate jdbcTemplate;

    public JdbcEntryQueryStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<EntrySummary> findVisible(UUID userId, UUID entryId) {
        String sql = """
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
                   ) AS favorite
            FROM app.feed_entry e
            JOIN app.feed_source fs ON fs.id = e.feed_source_id
            WHERE e.id = ?
              AND (
                  EXISTS (
                      SELECT 1 FROM app.subscription s
                      WHERE s.user_id = ? AND s.feed_source_id = e.feed_source_id
                  )
                  OR EXISTS (
                      SELECT 1 FROM app.favorite f2
                      WHERE f2.user_id = ? AND f2.feed_entry_id = e.id
                  )
              )
            """;
        return jdbcTemplate.query(
            sql,
            (rs, rowNum) -> map(rs),
            userId,
            entryId,
            userId,
            userId).stream().findFirst();
    }

    private static EntrySummary map(ResultSet rs) throws SQLException {
        return new EntrySummary(
            rs.getObject("id", UUID.class),
            rs.getObject("feed_source_id", UUID.class),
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

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }
}
