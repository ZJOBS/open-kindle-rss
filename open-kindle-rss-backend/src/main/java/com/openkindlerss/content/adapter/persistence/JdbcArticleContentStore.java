package com.openkindlerss.content.adapter.persistence;

import com.openkindlerss.content.application.ArticleContentRecord;
import com.openkindlerss.content.application.ArticleContentStatusSummary;
import com.openkindlerss.content.application.ArticleContentStore;
import com.openkindlerss.content.application.ArticleFetchTarget;
import com.openkindlerss.content.application.ArticleImage;
import com.openkindlerss.content.domain.ArticleContentStatus;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 条目正文 JDBC 持久化适配器。
 *
 * <p>领取任务使用 {@code FOR UPDATE SKIP LOCKED} 与条件更新租约，避免并发实例重复抓取；
 * 过期 FETCHING 租约可被后续任务回收。所有回写都校验当前租约持有者与 FETCHING 状态，
 * 防止慢任务覆盖其他实例已经完成的结果。
 *
 * @author zhangjie
 */
@Component
public class JdbcArticleContentStore implements ArticleContentStore {

    private static final String CLEANUP_ELIGIBLE_CONDITION = """
        c.status IN ('READY', 'UNAVAILABLE')
        AND c.updated_at < ?
        AND (c.sanitized_html IS NOT NULL OR c.plain_text IS NOT NULL)
        AND NOT EXISTS (
            SELECT 1 FROM app.favorite f WHERE f.feed_entry_id = c.feed_entry_id
        )
        AND NOT EXISTS (
            SELECT 1
            FROM app.delivery_batch_item i
            JOIN app.delivery_batch b ON b.id = i.batch_id
            WHERE i.feed_entry_id = c.feed_entry_id
              AND b.status IN ('PLANNED', 'BUILDING', 'READY', 'SENDING', 'UNCERTAIN')
        )
        """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcArticleContentStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public int countCleanupEligible(Instant cutoff) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.article_content c WHERE " + CLEANUP_ELIGIBLE_CONDITION,
            Integer.class,
            Timestamp.from(cutoff));
        return count == null ? 0 : count;
    }

    @Override
    public List<UUID> findCleanupEligibleEntryIds(Instant cutoff, int limit) {
        return jdbcTemplate.query(
            "SELECT c.feed_entry_id FROM app.article_content c WHERE "
                + CLEANUP_ELIGIBLE_CONDITION
                + " ORDER BY c.updated_at ASC, c.feed_entry_id ASC LIMIT ?",
            (rs, rowNum) -> rs.getObject("feed_entry_id", UUID.class),
            Timestamp.from(cutoff),
            limit);
    }

    @Override
    @Transactional
    public boolean purgeCleanupEligible(UUID entryId, Instant cutoff, Instant now) {
        if (entryId == null || cutoff == null || now == null) {
            return false;
        }
        // 先锁条目行，阻止清理判定后新增收藏或不可变批次快照引用。
        List<UUID> lockedEntries = jdbcTemplate.query(
            "SELECT id FROM app.feed_entry WHERE id = ? FOR UPDATE",
            (rs, rowNum) -> rs.getObject("id", UUID.class),
            entryId);
        if (lockedEntries.isEmpty()) {
            return false;
        }
        List<UUID> lockedContents = jdbcTemplate.query(
            "SELECT c.feed_entry_id FROM app.article_content c WHERE c.feed_entry_id = ? AND "
                + CLEANUP_ELIGIBLE_CONDITION + " FOR UPDATE",
            (rs, rowNum) -> rs.getObject("feed_entry_id", UUID.class),
            entryId,
            Timestamp.from(cutoff));
        if (lockedContents.isEmpty()) {
            return false;
        }
        int updated = jdbcTemplate.update(
            "UPDATE app.article_content SET status = 'UNAVAILABLE', sanitized_html = NULL, "
                + "plain_text = NULL, extractor_name = NULL, processor_version = NULL, "
                + "fetched_at = NULL, next_attempt_at = NULL, "
                + "last_error_code = 'CONTENT_RETENTION_EXPIRED', lease_owner = NULL, "
                + "lease_until = NULL, updated_at = ? "
                + "WHERE feed_entry_id = ? AND status IN ('READY', 'UNAVAILABLE')",
            Timestamp.from(now),
            entryId);
        if (updated != 1) {
            return false;
        }
        jdbcTemplate.update(
            "DELETE FROM app.article_image WHERE feed_entry_id = ?", entryId);
        jdbcTemplate.update(
            "UPDATE app.feed_entry SET content_hash = NULL WHERE id = ?", entryId);
        return true;
    }

    @Override
    public int enqueueMissing(int limit, Instant now) {
        String sql = """
            INSERT INTO app.article_content (feed_entry_id, status, attempt_count, updated_at)
            SELECT e.id, 'PENDING', 0, ?
            FROM app.feed_entry e
            LEFT JOIN app.article_content c ON c.feed_entry_id = e.id
            WHERE c.feed_entry_id IS NULL
            ORDER BY e.first_seen_at ASC, e.id ASC
            LIMIT ?
            ON CONFLICT (feed_entry_id) DO NOTHING
            """;
        return jdbcTemplate.update(sql, Timestamp.from(now), limit);
    }

    @Override
    public List<ArticleFetchTarget> claimDue(
        String ownerId, Instant now, Duration leaseDuration, int limit) {
        String sql = """
            WITH due AS (
                SELECT c.feed_entry_id
                FROM app.article_content c
                WHERE (
                    c.status IN ('PENDING', 'RETRY_WAIT')
                    AND (c.next_attempt_at IS NULL OR c.next_attempt_at <= ?)
                ) OR (
                    c.status = 'FETCHING'
                    AND c.lease_until IS NOT NULL
                    AND c.lease_until < ?
                )
                ORDER BY COALESCE(c.next_attempt_at, c.updated_at), c.feed_entry_id
                FOR UPDATE SKIP LOCKED
                LIMIT ?
            )
            UPDATE app.article_content c
            SET status = 'FETCHING',
                lease_owner = ?,
                lease_until = ?,
                attempt_count = c.attempt_count + 1,
                updated_at = ?
            FROM due
            WHERE c.feed_entry_id = due.feed_entry_id
            RETURNING c.feed_entry_id, c.attempt_count
            """;
        Instant leaseUntil = now.plus(leaseDuration);
        List<ClaimedRow> claimed = jdbcTemplate.query(connection -> {
            PreparedStatement ps = connection.prepareStatement(sql);
            ps.setTimestamp(1, Timestamp.from(now));
            ps.setTimestamp(2, Timestamp.from(now));
            ps.setInt(3, limit);
            ps.setString(4, ownerId);
            ps.setTimestamp(5, Timestamp.from(leaseUntil));
            ps.setTimestamp(6, Timestamp.from(now));
            return ps;
        }, (rs, rowNum) -> new ClaimedRow(
            rs.getObject("feed_entry_id", UUID.class),
            rs.getInt("attempt_count")));
        if (claimed.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = claimed.stream().map(ClaimedRow::entryId).toList();
        String placeholders = ids.stream().map(id -> "?").collect(Collectors.joining(","));
        Map<UUID, EntryRow> entries = new HashMap<>();
        jdbcTemplate.query(
            "SELECT id, canonical_url, title FROM app.feed_entry WHERE id IN (" + placeholders + ")",
            rs -> {
                UUID id = rs.getObject("id", UUID.class);
                entries.put(id, new EntryRow(
                    id, rs.getString("canonical_url"), rs.getString("title")));
            },
            ids.toArray());
        List<ArticleFetchTarget> targets = new ArrayList<>(claimed.size());
        for (ClaimedRow row : claimed) {
            EntryRow entry = entries.get(row.entryId());
            if (entry != null) {
                targets.add(new ArticleFetchTarget(
                    row.entryId(), entry.canonicalUrl(), entry.title(), row.attemptCount()));
            }
        }
        return targets;
    }

    @Override
    @Transactional
    public void markReady(
        UUID entryId,
        String ownerId,
        String sanitizedHtml,
        String plainText,
        String extractorName,
        String processorVersion,
        byte[] contentHash,
        Instant fetchedAt,
        List<ArticleImage> images) {
        int updated = jdbcTemplate.update(
            "UPDATE app.article_content SET status = 'READY', sanitized_html = ?, plain_text = ?, "
                + "extractor_name = ?, processor_version = ?, fetched_at = ?, next_attempt_at = NULL, "
                + "last_error_code = NULL, lease_owner = NULL, lease_until = NULL, updated_at = ? "
                + "WHERE feed_entry_id = ? AND lease_owner = ? AND status = 'FETCHING'",
            sanitizedHtml,
            plainText,
            extractorName,
            processorVersion,
            Timestamp.from(fetchedAt),
            Timestamp.from(fetchedAt),
            entryId,
            ownerId);
        if (updated == 1) {
            jdbcTemplate.update(
                "DELETE FROM app.article_image WHERE feed_entry_id = ?", entryId);
            insertImages(entryId, images, fetchedAt);
            jdbcTemplate.update(
                "UPDATE app.feed_entry SET content_hash = ? WHERE id = ?", contentHash, entryId);
        }
    }

    private void insertImages(UUID entryId, List<ArticleImage> images, Instant createdAt) {
        if (images == null || images.isEmpty()) {
            return;
        }
        List<ArticleImage> immutable = List.copyOf(images);
        String sql = "INSERT INTO app.article_image ("
            + "feed_entry_id, image_ordinal, source_url, content_hash, media_type, width, height, "
            + "size_bytes, payload, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        jdbcTemplate.batchUpdate(sql, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int index) throws SQLException {
                ArticleImage image = immutable.get(index);
                ps.setObject(1, entryId);
                ps.setInt(2, index);
                ps.setString(3, image.sourceUrl());
                ps.setString(4, image.contentHash());
                ps.setString(5, image.mediaType());
                ps.setInt(6, image.width());
                ps.setInt(7, image.height());
                ps.setInt(8, image.bytes().length);
                ps.setBytes(9, image.bytes());
                ps.setTimestamp(10, Timestamp.from(createdAt));
            }

            @Override
            public int getBatchSize() {
                return immutable.size();
            }
        });
    }

    @Override
    public void markRetry(
        UUID entryId, String ownerId, String errorCode, Instant nextAttemptAt, Instant updatedAt) {
        jdbcTemplate.update(
            "UPDATE app.article_content SET status = 'RETRY_WAIT', next_attempt_at = ?, "
                + "last_error_code = ?, lease_owner = NULL, lease_until = NULL, updated_at = ? "
                + "WHERE feed_entry_id = ? AND lease_owner = ? AND status = 'FETCHING'",
            Timestamp.from(nextAttemptAt),
            errorCode,
            Timestamp.from(updatedAt),
            entryId,
            ownerId);
    }

    @Override
    public void markUnavailable(
        UUID entryId, String ownerId, String errorCode, Instant updatedAt) {
        jdbcTemplate.update(
            "UPDATE app.article_content SET status = 'UNAVAILABLE', next_attempt_at = NULL, "
                + "last_error_code = ?, lease_owner = NULL, lease_until = NULL, updated_at = ? "
                + "WHERE feed_entry_id = ? AND lease_owner = ? AND status = 'FETCHING'",
            errorCode,
            Timestamp.from(updatedAt),
            entryId,
            ownerId);
    }

    @Override
    public Optional<ArticleContentRecord> findByEntryId(UUID entryId) {
        return jdbcTemplate.query(
            "SELECT feed_entry_id, status, sanitized_html, plain_text, extractor_name, "
                + "processor_version, fetched_at, attempt_count, next_attempt_at, last_error_code, "
                + "updated_at FROM app.article_content WHERE feed_entry_id = ?",
            (rs, rowNum) -> mapRecord(rs),
            entryId).stream().findFirst();
    }

    @Override
    @Transactional
    public void resetForRetry(UUID entryId, Instant now) {
        jdbcTemplate.update(
            "DELETE FROM app.article_image WHERE feed_entry_id = ?", entryId);
        jdbcTemplate.update(
            "INSERT INTO app.article_content ("
                + "feed_entry_id, status, attempt_count, next_attempt_at, updated_at"
                + ") VALUES (?, 'PENDING', 0, ?, ?) "
                + "ON CONFLICT (feed_entry_id) DO UPDATE SET "
                + "status = 'PENDING', sanitized_html = NULL, plain_text = NULL, "
                + "extractor_name = NULL, processor_version = NULL, fetched_at = NULL, "
                + "attempt_count = 0, next_attempt_at = EXCLUDED.next_attempt_at, "
                + "last_error_code = NULL, lease_owner = NULL, lease_until = NULL, "
                + "updated_at = EXCLUDED.updated_at",
            entryId,
            Timestamp.from(now),
            Timestamp.from(now));
        jdbcTemplate.update(
            "UPDATE app.feed_entry SET content_hash = NULL WHERE id = ?", entryId);
    }

    private static ArticleContentRecord mapRecord(ResultSet rs) throws SQLException {
        return new ArticleContentRecord(
            rs.getObject("feed_entry_id", UUID.class),
            ArticleContentStatus.valueOf(rs.getString("status")),
            rs.getString("sanitized_html"),
            rs.getString("plain_text"),
            rs.getString("extractor_name"),
            rs.getString("processor_version"),
            instant(rs, "fetched_at"),
            rs.getInt("attempt_count"),
            instant(rs, "next_attempt_at"),
            rs.getString("last_error_code"),
            instant(rs, "updated_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }

    private record ClaimedRow(UUID entryId, int attemptCount) {
    }

    private record EntryRow(UUID id, String canonicalUrl, String title) {
    }

    @Override
    public int countStaleFetchingLeases(Instant now) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.article_content WHERE status = 'FETCHING' "
                + "AND (lease_until IS NULL OR lease_until <= ?)",
            Integer.class,
            Timestamp.from(now));
        return count == null ? 0 : count;
    }

    @Override
    public ArticleContentStatusSummary statusSummary(Instant now) {
        return jdbcTemplate.queryForObject(
            "SELECT count(*) AS total_contents, "
                + "count(*) FILTER (WHERE status = 'PENDING') AS pending, "
                + "count(*) FILTER (WHERE status = 'FETCHING') AS fetching, "
                + "count(*) FILTER (WHERE status = 'READY') AS ready, "
                + "count(*) FILTER (WHERE status = 'UNAVAILABLE') AS unavailable, "
                + "count(*) FILTER (WHERE status = 'RETRY_WAIT') AS retry_wait, "
                + "count(*) FILTER (WHERE status = 'FETCHING' "
                + "AND (lease_until IS NULL OR lease_until <= ?)) AS stale_fetching_leases "
                + "FROM app.article_content",
            (rs, rowNum) -> new ArticleContentStatusSummary(
                rs.getInt("total_contents"),
                rs.getInt("pending"),
                rs.getInt("fetching"),
                rs.getInt("ready"),
                rs.getInt("unavailable"),
                rs.getInt("retry_wait"),
                rs.getInt("stale_fetching_leases")),
            Timestamp.from(now));
    }

}
