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
import org.springframework.transaction.annotation.Transactional;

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

    private static final String CLEANUP_ELIGIBLE_CONDITION = """
        e.first_seen_at < ?
        AND NOT EXISTS (
            SELECT 1 FROM app.favorite f WHERE f.feed_entry_id = e.id
        )
        AND NOT EXISTS (
            SELECT 1 FROM app.delivery_batch_item i WHERE i.feed_entry_id = e.id
        )
        AND NOT EXISTS (
            SELECT 1 FROM app.article_content c
            WHERE c.feed_entry_id = e.id
              AND c.status IN ('PENDING', 'FETCHING', 'RETRY_WAIT')
        )
        """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcFeedEntryStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public int countCleanupEligible(Instant cutoff) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.feed_entry e WHERE " + CLEANUP_ELIGIBLE_CONDITION,
            Integer.class,
            Timestamp.from(cutoff));
        return count == null ? 0 : count;
    }

    @Override
    public List<UUID> findCleanupEligibleIds(Instant cutoff, int limit) {
        return jdbcTemplate.query(
            "SELECT e.id FROM app.feed_entry e WHERE " + CLEANUP_ELIGIBLE_CONDITION
                + " ORDER BY e.first_seen_at ASC, e.id ASC LIMIT ?",
            (rs, rowNum) -> rs.getObject("id", UUID.class),
            Timestamp.from(cutoff),
            limit);
    }

    @Override
    @Transactional
    public boolean deleteCleanupEligible(UUID entryId, Instant cutoff) {
        if (entryId == null || cutoff == null) {
            return false;
        }
        List<UUID> locked = jdbcTemplate.query(
            "SELECT e.id FROM app.feed_entry e WHERE e.id = ? AND "
                + CLEANUP_ELIGIBLE_CONDITION + " FOR UPDATE",
            (rs, rowNum) -> rs.getObject("id", UUID.class),
            entryId,
            Timestamp.from(cutoff));
        if (locked.isEmpty()) {
            return false;
        }
        // 锁定该条目的正文行并再次确认无进行中的正文任务，避免与领取/重试竞争。
        List<String> contentStatuses = jdbcTemplate.query(
            "SELECT status FROM app.article_content WHERE feed_entry_id = ? FOR UPDATE",
            (rs, rowNum) -> rs.getString("status"),
            entryId);
        boolean hasActiveContent = contentStatuses.stream().anyMatch(status ->
            "PENDING".equals(status) || "FETCHING".equals(status) || "RETRY_WAIT".equals(status));
        if (hasActiveContent) {
            return false;
        }
        jdbcTemplate.update("DELETE FROM app.article_image WHERE feed_entry_id = ?", entryId);
        jdbcTemplate.update("DELETE FROM app.article_content WHERE feed_entry_id = ?", entryId);
        int deleted = jdbcTemplate.update("DELETE FROM app.feed_entry WHERE id = ?", entryId);
        if (deleted != 1) {
            throw new IllegalStateException("Cleanup eligible entry disappeared during deletion");
        }
        return true;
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
