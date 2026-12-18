package com.openkindlerss.ingestion.adapter.persistence;

import com.openkindlerss.ingestion.application.FeedEntryDraft;
import com.openkindlerss.ingestion.application.FeedEntryStore;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Feed 条目 JDBC 持久化适配器。
 *
 * <p>插入使用 {@code ON CONFLICT (feed_source_id, dedupe_key) DO NOTHING}，保证重复轮询或并发
 * 触发不会产生重复条目；随后批量更新已存在条目的最近可见时间和可变元数据。
 *
 * @author zhangjie
 */
@Component
public class JdbcFeedEntryStore implements FeedEntryStore {

    private final JdbcTemplate jdbcTemplate;

    public JdbcFeedEntryStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public SaveResult saveEntries(UUID sourceId, List<FeedEntryDraft> entries, Instant now) {
        if (entries == null || entries.isEmpty()) {
            return new SaveResult(0, 0);
        }
        String insertSql = "INSERT INTO app.feed_entry ("
            + "id, feed_source_id, dedupe_key, external_id, canonical_url, title, author, summary, "
            + "published_at, updated_at_source, first_seen_at, last_seen_at, content_hash, raw_metadata"
            + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, NULL) "
            + "ON CONFLICT (feed_source_id, dedupe_key) DO NOTHING";
        int[] insertCounts = jdbcTemplate.batchUpdate(insertSql, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int index) throws SQLException {
                FeedEntryDraft entry = entries.get(index);
                ps.setObject(1, UUID.randomUUID());
                ps.setObject(2, sourceId);
                ps.setString(3, entry.dedupeKey());
                ps.setString(4, entry.externalId());
                ps.setString(5, entry.canonicalUrl());
                ps.setString(6, entry.title());
                ps.setString(7, entry.author());
                ps.setString(8, entry.summary());
                setInstant(ps, 9, entry.publishedAt());
                setInstant(ps, 10, entry.updatedAtSource());
                setInstant(ps, 11, now);
                setInstant(ps, 12, now);
            }

            @Override
            public int getBatchSize() {
                return entries.size();
            }
        });
        int inserted = (int) Arrays.stream(insertCounts).filter(count -> count > 0).count();

        String updateSql = "UPDATE app.feed_entry SET "
            + "last_seen_at = ?, title = ?, author = COALESCE(?, author), "
            + "summary = COALESCE(?, summary), canonical_url = COALESCE(?, canonical_url), "
            + "external_id = COALESCE(?, external_id), "
            + "published_at = COALESCE(?, published_at), "
            + "updated_at_source = COALESCE(?, updated_at_source) "
            + "WHERE feed_source_id = ? AND dedupe_key = ?";
        jdbcTemplate.batchUpdate(updateSql, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int index) throws SQLException {
                FeedEntryDraft entry = entries.get(index);
                setInstant(ps, 1, now);
                ps.setString(2, entry.title());
                ps.setString(3, entry.author());
                ps.setString(4, entry.summary());
                ps.setString(5, entry.canonicalUrl());
                ps.setString(6, entry.externalId());
                setInstant(ps, 7, entry.publishedAt());
                setInstant(ps, 8, entry.updatedAtSource());
                ps.setObject(9, sourceId);
                ps.setString(10, entry.dedupeKey());
            }

            @Override
            public int getBatchSize() {
                return entries.size();
            }
        });
        return new SaveResult(inserted, entries.size() - inserted);
    }

    private static void setInstant(PreparedStatement ps, int index, Instant value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.TIMESTAMP_WITH_TIMEZONE);
        } else {
            ps.setTimestamp(index, Timestamp.from(value));
        }
    }
}
