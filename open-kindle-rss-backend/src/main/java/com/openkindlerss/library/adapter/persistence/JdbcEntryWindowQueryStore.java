package com.openkindlerss.library.adapter.persistence;

import com.openkindlerss.library.application.EntrySummary;
import com.openkindlerss.library.application.EntryWindowQueryStore;
import com.openkindlerss.library.application.WindowEntryCandidate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 投递窗口候选条目 JDBC 读取适配器。
 *
 * <p>只读取当前用户启用订阅关系覆盖的来源条目；窗口按
 * {@code COALESCE(published_at, first_seen_at)} 的半开区间过滤，并按同一时间键倒序、
 * 主键倒序稳定排序。正文只读取 {@code article_content.status='READY'} 的净化 HTML 与纯文本，
 * 不读取原始抓取 HTML；所有查询条件均带当前会话用户 ID，不返回其他用户数据。
 *
 * @author zhangjie
 */
@Component
public class JdbcEntryWindowQueryStore implements EntryWindowQueryStore {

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
               CASE WHEN ac.status = 'READY' THEN ac.plain_text ELSE NULL END AS body_text,
               CASE WHEN ac.status = 'READY' THEN ac.sanitized_html ELSE NULL END AS sanitized_html
        FROM app.feed_entry e
        JOIN app.feed_source fs ON fs.id = e.feed_source_id
        LEFT JOIN app.article_content ac ON ac.feed_entry_id = e.id
        WHERE EXISTS (
            SELECT 1 FROM app.subscription s
            WHERE s.user_id = ? AND s.enabled = true AND s.feed_source_id = e.feed_source_id
        )
          AND COALESCE(e.published_at, e.first_seen_at) >= ?
          AND COALESCE(e.published_at, e.first_seen_at) < ?
        ORDER BY COALESCE(e.published_at, e.first_seen_at) DESC, e.id DESC
        LIMIT ?
        """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcEntryWindowQueryStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<WindowEntryCandidate> listWindowCandidates(
        UUID userId,
        Instant windowStart,
        Instant windowEnd,
        int limit) {
        return jdbcTemplate.query(
            CANDIDATE_SELECT,
            (rs, rowNum) -> new WindowEntryCandidate(
                mapEntry(rs),
                rs.getString("body_text"),
                rs.getString("sanitized_html")),
            userId,
            userId,
            Timestamp.from(windowStart),
            Timestamp.from(windowEnd),
            limit);
    }

    private static EntrySummary mapEntry(ResultSet rs) throws SQLException {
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
