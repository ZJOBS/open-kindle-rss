package com.openkindlerss.ingestion.adapter.persistence;

import com.openkindlerss.ingestion.application.PollRunStore;
import com.openkindlerss.ingestion.domain.PollRunStatus;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 轮询诊断记录 JDBC 持久化适配器。
 *
 * <p>开始轮询时先写入状态为 FAILED 的占位记录（数据库 CHECK 约束只允许
 * SUCCESS/NOT_MODIFIED/FAILED），完成时回写最终状态与统计；进程中断时占位记录保持 FAILED，
 * 便于运维发现异常未完成轮询。
 *
 * @author zhangjie
 */
@Component
public class JdbcPollRunStore implements PollRunStore {

    private final JdbcTemplate jdbcTemplate;

    public JdbcPollRunStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public UUID start(UUID feedSourceId, Instant startedAt) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.poll_run ("
                + "id, feed_source_id, started_at, finished_at, status, http_status, "
                + "entries_seen, entries_inserted, duration_ms, error_code, "
                + "response_etag, response_last_modified"
                + ") VALUES (?, ?, ?, NULL, 'FAILED', NULL, 0, 0, NULL, NULL, NULL, NULL)",
            id,
            feedSourceId,
            Timestamp.from(startedAt));
        return id;
    }

    @Override
    public void finish(
        UUID pollRunId,
        PollRunStatus status,
        Integer httpStatus,
        int entriesSeen,
        int entriesInserted,
        long durationMs,
        String errorCode,
        String responseEtag,
        String responseLastModified,
        Instant finishedAt) {
        jdbcTemplate.update(
            "UPDATE app.poll_run SET status = ?, http_status = ?, entries_seen = ?, "
                + "entries_inserted = ?, duration_ms = ?, error_code = ?, response_etag = ?, "
                + "response_last_modified = ?, finished_at = ? WHERE id = ?",
            status.name(),
            httpStatus,
            entriesSeen,
            entriesInserted,
            Math.max(0, durationMs),
            errorCode,
            responseEtag,
            responseLastModified,
            Timestamp.from(finishedAt),
            pollRunId);
    }

    @Override
    public int countFinishedBefore(Instant cutoff) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.poll_run WHERE finished_at IS NOT NULL AND finished_at < ?",
            Integer.class,
            Timestamp.from(cutoff));
        return count == null ? 0 : count;
    }

    @Override
    public List<UUID> findFinishedIdsBefore(Instant cutoff, int limit) {
        return jdbcTemplate.query(
            "SELECT id FROM app.poll_run WHERE finished_at IS NOT NULL AND finished_at < ? "
                + "ORDER BY finished_at ASC, id ASC LIMIT ?",
            (rs, rowNum) -> rs.getObject("id", UUID.class),
            Timestamp.from(cutoff),
            limit);
    }

    @Override
    @Transactional
    public int deleteFinishedByIds(List<UUID> pollRunIds, Instant cutoff) {
        if (pollRunIds == null || pollRunIds.isEmpty()) {
            return 0;
        }
        int deleted = 0;
        for (UUID pollRunId : pollRunIds) {
            deleted += jdbcTemplate.update(
                "DELETE FROM app.poll_run "
                    + "WHERE id = ? AND finished_at IS NOT NULL AND finished_at < ?",
                pollRunId,
                Timestamp.from(cutoff));
        }
        return deleted;
    }

    /**
     * 保留供后续清理/诊断查询使用的空值适配方法。
     */
    static void setNullableTimestamp(java.sql.PreparedStatement ps, int index, Instant value)
        throws java.sql.SQLException {
        if (value == null) {
            ps.setNull(index, Types.TIMESTAMP_WITH_TIMEZONE);
        } else {
            ps.setTimestamp(index, Timestamp.from(value));
        }
    }
}
