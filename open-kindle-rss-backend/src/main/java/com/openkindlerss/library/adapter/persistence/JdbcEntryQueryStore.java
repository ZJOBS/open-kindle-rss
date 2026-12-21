package com.openkindlerss.library.adapter.persistence;

import com.openkindlerss.library.application.EntryListFilter;
import com.openkindlerss.library.application.EntryPage;
import com.openkindlerss.library.application.EntryQueryStore;
import com.openkindlerss.library.application.EntrySummary;
import com.openkindlerss.library.application.LibraryCursor;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 条目详情与列表 JDBC 查询适配器。
 *
 * <p>可见性条件与元数据查询在同一条 SQL 中完成：详情要求用户订阅条目所属源或已收藏该条目；
 * 列表仅返回当前用户订阅关系覆盖的条目。所有关键词搜索均使用参数化 {@code ILIKE} 并转义
 * {@code %}/{@code _}/{@code \}，不拼接用户输入。
 *
 * @author zhangjie
 */
@Component
public class JdbcEntryQueryStore implements EntryQueryStore {

    private static final String ENTRY_SUMMARY_COLUMNS = """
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
        """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcEntryQueryStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<EntrySummary> findVisible(UUID userId, UUID entryId) {
        String sql = ENTRY_SUMMARY_COLUMNS
            + """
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
            (rs, rowNum) -> EntrySummaryRowMapper.map(rs),
            userId,
            entryId,
            userId,
            userId).stream().findFirst();
    }

    @Override
    public EntryPage listVisible(
        UUID userId, EntryListFilter filter, int limit, LibraryCursor cursor) {
        StringBuilder sql = new StringBuilder(ENTRY_SUMMARY_COLUMNS)
            .append("LEFT JOIN app.article_content ac ON ac.feed_entry_id = e.id ")
            .append("WHERE EXISTS (")
            .append("SELECT 1 FROM app.subscription s ")
            .append("WHERE s.user_id = ? AND s.feed_source_id = e.feed_source_id")
            .append(") ");
        List<Object> arguments = new ArrayList<>();
        arguments.add(userId);
        arguments.add(userId);

        if (filter.feedSourceId() != null) {
            sql.append("AND e.feed_source_id = ? ");
            arguments.add(filter.feedSourceId());
        }
        if (filter.from() != null) {
            sql.append("AND COALESCE(e.published_at, e.first_seen_at) >= ? ");
            arguments.add(Timestamp.from(filter.from()));
        }
        if (filter.to() != null) {
            sql.append("AND COALESCE(e.published_at, e.first_seen_at) < ? ");
            arguments.add(Timestamp.from(filter.to()));
        }
        if (filter.favorite() != null) {
            sql.append(filter.favorite() ? "AND EXISTS (" : "AND NOT EXISTS (")
                .append("SELECT 1 FROM app.favorite ff ")
                .append("WHERE ff.user_id = ? AND ff.feed_entry_id = e.id")
                .append(") ");
            arguments.add(userId);
        }
        if (filter.query() != null) {
            String pattern = "%" + escapeLike(filter.query()) + "%";
            sql.append("AND (e.title ILIKE ? ESCAPE '\\' ")
                .append("OR e.author ILIKE ? ESCAPE '\\' ")
                .append("OR e.summary ILIKE ? ESCAPE '\\' ")
                .append("OR (ac.status = 'READY' AND ac.plain_text ILIKE ? ESCAPE '\\')) ");
            arguments.add(pattern);
            arguments.add(pattern);
            arguments.add(pattern);
            arguments.add(pattern);
        }
        if (cursor != null) {
            sql.append("AND (COALESCE(e.published_at, e.first_seen_at), e.id) < (?, ?) ");
            arguments.add(Timestamp.from(cursor.timestamp()));
            arguments.add(cursor.id());
        }
        sql.append("ORDER BY COALESCE(e.published_at, e.first_seen_at) DESC, e.id DESC LIMIT ?");
        arguments.add(limit + 1);

        List<EntrySummary> rows = jdbcTemplate.query(
            sql.toString(),
            (rs, rowNum) -> EntrySummaryRowMapper.map(rs),
            arguments.toArray());
        boolean hasMore = rows.size() > limit;
        List<EntrySummary> pageRows = hasMore ? rows.subList(0, limit) : rows;
        String nextCursor = null;
        if (hasMore && !pageRows.isEmpty()) {
            EntrySummary last = pageRows.get(pageRows.size() - 1);
            Instant sortTime = last.publishedAt() != null
                ? last.publishedAt()
                : last.firstSeenAt();
            nextCursor = new LibraryCursor(sortTime, last.id()).encode();
        }
        return new EntryPage(pageRows, nextCursor);
    }

    private static String escapeLike(String value) {
        return value
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_");
    }
}
