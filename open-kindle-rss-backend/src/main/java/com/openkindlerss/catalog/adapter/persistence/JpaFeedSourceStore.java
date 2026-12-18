package com.openkindlerss.catalog.adapter.persistence;

import com.openkindlerss.catalog.application.CatalogCursor;
import com.openkindlerss.catalog.application.CatalogItem;
import com.openkindlerss.catalog.application.CatalogPage;
import com.openkindlerss.catalog.application.FeedSourceInfo;
import com.openkindlerss.catalog.application.FeedSourceMetadata;
import com.openkindlerss.catalog.application.FeedSourceStore;
import com.openkindlerss.catalog.domain.FeedSourceStatus;
import com.openkindlerss.catalog.domain.PollStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Feed 源目录的持久化适配器。
 *
 * <p>写入使用 JPA 映射实体；目录查询使用只读 SQL 左连接当前用户的订阅关系，
 * 以便一次查询返回展示字段和已订阅标记，避免 N+1。
 */
@Component
public class JpaFeedSourceStore implements FeedSourceStore {

    private final FeedSourceRepository repository;
    private final JdbcTemplate jdbcTemplate;

    public JpaFeedSourceStore(FeedSourceRepository repository, JdbcTemplate jdbcTemplate) {
        this.repository = repository;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<FeedSourceInfo> findByFeedUrl(String feedUrl) {
        return repository.findByFeedUrl(feedUrl).map(JpaFeedSourceStore::toInfo);
    }

    @Override
    public Optional<FeedSourceInfo> findById(UUID id) {
        return repository.findById(id).map(JpaFeedSourceStore::toInfo);
    }

    @Override
    public Map<UUID, FeedSourceInfo> findByIds(Collection<UUID> ids) {
        Map<UUID, FeedSourceInfo> result = new LinkedHashMap<>();
        if (ids == null || ids.isEmpty()) {
            return result;
        }
        for (FeedSourceEntity entity : repository.findAllById(ids)) {
            FeedSourceInfo source = toInfo(entity);
            result.put(source.id(), source);
        }
        return result;
    }

    @Override
    public UpsertResult upsertDiscovered(FeedSourceMetadata metadata, Instant now) {
        Optional<FeedSourceEntity> existing = repository.findByFeedUrl(metadata.feedUrl());
        if (existing.isPresent()) {
            FeedSourceEntity entity = existing.get();
            applyMetadata(entity, metadata, now);
            return new UpsertResult(toInfo(repository.saveAndFlush(entity)), false);
        }

        FeedSourceEntity entity = new FeedSourceEntity();
        entity.setFeedUrl(metadata.feedUrl());
        entity.setStatus(FeedSourceStatus.ACTIVE);
        entity.setPollStatus(PollStatus.IDLE);
        entity.setFailureCount(0);
        entity.setNextPollAt(now);
        entity.setCreatedAt(now);
        applyMetadata(entity, metadata, now);
        try {
            return new UpsertResult(toInfo(repository.saveAndFlush(entity)), true);
        } catch (DataIntegrityViolationException exception) {
            // 并发发现同一 URL 时唯一约束保证只有一行；回读并更新已有记录。
            FeedSourceEntity raced = repository.findByFeedUrl(metadata.feedUrl())
                    .orElseThrow(() -> exception);
            applyMetadata(raced, metadata, now);
            return new UpsertResult(toInfo(repository.saveAndFlush(raced)), false);
        }
    }

    @Override
    public CatalogPage search(UUID userId, String query, int limit, CatalogCursor cursor) {
        StringBuilder sql = new StringBuilder(
                "SELECT fs.id, fs.feed_url, fs.site_url, fs.title, fs.description, fs.language, "
                        + "fs.status, fs.poll_status, fs.last_polled_at, fs.next_poll_at, "
                        + "fs.failure_count, fs.last_error_code, fs.created_at, fs.updated_at, "
                        + "s.id AS subscription_id "
                        + "FROM app.feed_source fs "
                        + "LEFT JOIN app.subscription s "
                        + "ON s.feed_source_id = fs.id AND s.user_id = ? "
                        + "WHERE fs.status = 'ACTIVE' ");
        List<Object> arguments = new ArrayList<>();
        arguments.add(userId);

        if (query != null && !query.isBlank()) {
            String pattern = "%" + escapeLike(query) + "%";
            sql.append("AND (fs.title ILIKE ? ESCAPE '\\' "
                    + "OR fs.site_url ILIKE ? ESCAPE '\\' "
                    + "OR fs.feed_url ILIKE ? ESCAPE '\\') ");
            arguments.add(pattern);
            arguments.add(pattern);
            arguments.add(pattern);
        }
        if (cursor != null) {
            sql.append("AND (fs.updated_at, fs.id) < (?, ?) ");
            arguments.add(Timestamp.from(cursor.updatedAt()));
            arguments.add(cursor.id());
        }
        sql.append("ORDER BY fs.updated_at DESC, fs.id DESC LIMIT ?");
        arguments.add(limit + 1);

        List<CatalogRow> rows = jdbcTemplate.query(
                sql.toString(),
                (rs, rowNum) -> mapRow(rs),
                arguments.toArray());
        boolean hasMore = rows.size() > limit;
        List<CatalogRow> pageRows = hasMore ? rows.subList(0, limit) : rows;
        List<CatalogItem> items = pageRows.stream()
                .map(row -> new CatalogItem(row.source(), row.subscriptionId() != null, row.subscriptionId()))
                .toList();
        String nextCursor = null;
        if (hasMore && !pageRows.isEmpty()) {
            CatalogRow last = pageRows.get(pageRows.size() - 1);
            nextCursor = new CatalogCursor(last.source().updatedAt(), last.source().id()).encode();
        }
        return new CatalogPage(items, nextCursor);
    }

    private static void applyMetadata(FeedSourceEntity entity, FeedSourceMetadata metadata, Instant now) {
        entity.setSiteUrl(metadata.siteUrl());
        entity.setTitle(metadata.title());
        entity.setDescription(metadata.description());
        entity.setLanguage(metadata.language());
        entity.setStatus(FeedSourceStatus.ACTIVE);
        entity.setUpdatedAt(now);
    }

    private static FeedSourceInfo toInfo(FeedSourceEntity entity) {
        return new FeedSourceInfo(
                entity.getId(),
                entity.getFeedUrl(),
                entity.getSiteUrl(),
                entity.getTitle(),
                entity.getDescription(),
                entity.getLanguage(),
                entity.getStatus().name(),
                entity.getPollStatus().name(),
                entity.getLastPolledAt(),
                entity.getNextPollAt(),
                entity.getFailureCount(),
                entity.getLastErrorCode(),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }

    private static CatalogRow mapRow(ResultSet rs) throws SQLException {
        UUID subscriptionId = rs.getObject("subscription_id", UUID.class);
        FeedSourceInfo source = new FeedSourceInfo(
                rs.getObject("id", UUID.class),
                rs.getString("feed_url"),
                rs.getString("site_url"),
                rs.getString("title"),
                rs.getString("description"),
                rs.getString("language"),
                rs.getString("status"),
                rs.getString("poll_status"),
                instant(rs, "last_polled_at"),
                instant(rs, "next_poll_at"),
                rs.getInt("failure_count"),
                rs.getString("last_error_code"),
                instant(rs, "created_at"),
                instant(rs, "updated_at"));
        return new CatalogRow(source, subscriptionId);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static String escapeLike(String value) {
        return value
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    private record CatalogRow(FeedSourceInfo source, UUID subscriptionId) {
    }
}
