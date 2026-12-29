package com.openkindlerss.library.adapter.persistence;

import com.openkindlerss.library.application.EntryPage;
import com.openkindlerss.library.application.EntrySummary;
import com.openkindlerss.library.application.FavoriteStore;
import com.openkindlerss.library.application.LibraryCursor;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 收藏关系 JDBC 持久化适配器。
 *
 * <p>写入使用复合主键 {@code (user_id, feed_entry_id)} 与 {@code ON CONFLICT DO NOTHING}
 * 保证幂等；删除按用户与条目限定。收藏列表按 {@code (favorite.created_at, feed_entry_id)}
 * 倒序游标分页。
 *
 * @author zhangjie
 */
@Component
public class JdbcFavoriteStore implements FavoriteStore {

    private final JdbcTemplate jdbcTemplate;

    public JdbcFavoriteStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void add(UUID userId, UUID entryId, Instant now) {
        jdbcTemplate.update(
            "INSERT INTO app.favorite (user_id, feed_entry_id, created_at) "
                + "VALUES (?, ?, ?) "
                + "ON CONFLICT (user_id, feed_entry_id) DO NOTHING",
            userId,
            entryId,
            Timestamp.from(now));
    }

    @Override
    public void remove(UUID userId, UUID entryId) {
        jdbcTemplate.update(
            "DELETE FROM app.favorite WHERE user_id = ? AND feed_entry_id = ?",
            userId,
            entryId);
    }

    @Override
    public EntryPage listFavorites(UUID userId, int limit, LibraryCursor cursor) {
        StringBuilder sql = new StringBuilder(
            "SELECT e.id, e.feed_source_id, fs.title AS source_title, "
                + "fs.site_url AS source_site_url, e.title, e.author, e.summary, "
                + "e.canonical_url, e.published_at, e.first_seen_at, e.last_seen_at, "
                + "true AS favorite, f.created_at AS favorited_at "
                + "FROM app.favorite f "
                + "JOIN app.feed_entry e ON e.id = f.feed_entry_id "
                + "JOIN app.feed_source fs ON fs.id = e.feed_source_id "
                + "WHERE f.user_id = ? ");
        if (cursor != null) {
            sql.append("AND (f.created_at, f.feed_entry_id) < (?, ?) ");
        }
        sql.append("ORDER BY f.created_at DESC, f.feed_entry_id DESC LIMIT ?");

        Object[] arguments;
        if (cursor == null) {
            arguments = new Object[] {userId, limit + 1};
        } else {
            arguments = new Object[] {
                userId,
                Timestamp.from(cursor.timestamp()),
                cursor.id(),
                limit + 1
            };
        }
        List<FavoriteRow> rows = jdbcTemplate.query(
            sql.toString(),
            (rs, rowNum) -> new FavoriteRow(
                EntrySummaryRowMapper.map(rs),
                EntrySummaryRowMapper.instant(rs, "favorited_at")),
            arguments);
        boolean hasMore = rows.size() > limit;
        List<FavoriteRow> pageRows = hasMore ? rows.subList(0, limit) : rows;
        List<EntrySummary> items = pageRows.stream().map(FavoriteRow::summary).toList();
        String nextCursor = null;
        if (hasMore && !pageRows.isEmpty()) {
            FavoriteRow last = pageRows.get(pageRows.size() - 1);
            nextCursor = new LibraryCursor(last.favoritedAt(), last.summary().id()).encode();
        }
        return new EntryPage(items, nextCursor);
    }

    @Override
    public int countByUserId(UUID userId) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.favorite WHERE user_id = ?",
            Integer.class,
            userId);
        return count == null ? 0 : count;
    }

    @Override
    public int deleteByUserId(UUID userId) {
        return jdbcTemplate.update("DELETE FROM app.favorite WHERE user_id = ?", userId);
    }

    private record FavoriteRow(EntrySummary summary, Instant favoritedAt) {
    }
}
