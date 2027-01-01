package com.openkindlerss.delivery.adapter.persistence;

import com.openkindlerss.delivery.application.ArtifactCleanupCandidate;
import com.openkindlerss.delivery.application.DeliveryBatchCancelOutcome;
import com.openkindlerss.delivery.application.DeliveryBatchCreateOutcome;
import com.openkindlerss.delivery.application.DeliveryBatchSendClaim;
import com.openkindlerss.delivery.application.DeliveryBatchSendReconcileOutcome;
import com.openkindlerss.delivery.application.DeliveryBatchStore;
import com.openkindlerss.delivery.application.DeliveryBatchSummary;
import com.openkindlerss.delivery.application.StaleSendingBatch;
import com.openkindlerss.delivery.domain.DeliveryAttempt;
import com.openkindlerss.delivery.domain.DeliveryAttemptStatus;
import com.openkindlerss.delivery.domain.DeliveryBatch;
import com.openkindlerss.delivery.domain.DeliveryBatchItem;
import com.openkindlerss.delivery.domain.DeliveryBatchItemImage;
import com.openkindlerss.delivery.domain.DeliveryBatchStatus;
import com.openkindlerss.delivery.domain.DeliveryBatchTriggerType;
import com.openkindlerss.delivery.domain.DeliveryItemContentSource;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 投递批次与不可变条目快照的 JDBC 持久化适配器。
 *
 * <p>手动批次通过部分唯一索引 {@code (user_id, trigger_request_id) WHERE trigger_type='MANUAL'}
 * 实现幂等；自动批次通过 {@code (user_id, window_start, window_end, plan_version)
 * WHERE trigger_type='SCHEDULED'} 唯一。创建批次与写入条目快照在同一事务内完成；租约领取使用
 * {@code FOR UPDATE SKIP LOCKED}，续租/完成/失败与取消均使用状态条件更新。所有查询都带当前
 * 用户 ID 或已确认归属的批次 ID，不使用数据库级联删除。
 *
 * @author zhangjie
 */
@Component
public class JdbcDeliveryBatchStore implements DeliveryBatchStore {

    private static final String BATCH_COLUMNS =
        "id, user_id, trigger_type, trigger_request_id, window_start, window_end, timezone, "
            + "plan_version, status, created_at, build_started_at, ready_at, sent_at, "
            + "epub_filename, epub_sha256, epub_size_bytes, epub_generator_version, "
            + "epub_template_version, artifact_location, last_error_code, lease_owner, "
            + "lease_until, resent_from_batch_id";

    private static final String BATCH_COLUMNS_ALIASED =
        "b.id, b.user_id, b.trigger_type, b.trigger_request_id, b.window_start, b.window_end, "
            + "b.timezone, b.plan_version, b.status, b.created_at, b.build_started_at, b.ready_at, "
            + "b.sent_at, b.epub_filename, b.epub_sha256, b.epub_size_bytes, "
            + "b.epub_generator_version, b.epub_template_version, b.artifact_location, "
            + "b.last_error_code, b.lease_owner, b.lease_until, b.resent_from_batch_id";

    private static final RowMapper<DeliveryBatch> BATCH_ROW_MAPPER =
        (rs, rowNum) -> mapBatch(rs);

    private static final String ARTIFACT_CLEANUP_CONDITION = """
        status IN ('SENT', 'PARTIAL', 'FAILED', 'CANCELLED')
        AND artifact_location IS NOT NULL
        AND artifact_purged_at IS NULL
        AND COALESCE(sent_at, ready_at, created_at) < ?
        """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcDeliveryBatchStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<DeliveryBatch> findOwned(UUID batchId, UUID userId) {
        return jdbcTemplate.query(
            "SELECT " + BATCH_COLUMNS + " FROM app.delivery_batch "
                + "WHERE id = ? AND user_id = ?",
            BATCH_ROW_MAPPER,
            batchId,
            userId).stream().findFirst();
    }

    @Override
    public Optional<DeliveryBatch> findManualByRequest(UUID userId, UUID requestId) {
        return jdbcTemplate.query(
            "SELECT " + BATCH_COLUMNS + " FROM app.delivery_batch "
                + "WHERE user_id = ? AND trigger_type = 'MANUAL' AND trigger_request_id = ?",
            BATCH_ROW_MAPPER,
            userId,
            requestId).stream().findFirst();
    }

    @Override
    public Optional<DeliveryBatch> findScheduled(
        UUID userId, Instant windowStart, Instant windowEnd, int planVersion) {
        return jdbcTemplate.query(
            "SELECT " + BATCH_COLUMNS + " FROM app.delivery_batch "
                + "WHERE user_id = ? AND trigger_type = 'SCHEDULED' "
                + "AND window_start = ? AND window_end = ? AND plan_version = ?",
            BATCH_ROW_MAPPER,
            userId,
            Timestamp.from(windowStart),
            Timestamp.from(windowEnd),
            planVersion).stream().findFirst();
    }

    @Override
    public List<DeliveryBatch> findReadyScheduledForAutoSend(int limit) {
        // 仅返回当前仍启用计划的 READY 自动批次，避免已暂停计划的遗留批次占满窗口并饿死其他用户。
        return jdbcTemplate.query(
            "SELECT " + BATCH_COLUMNS_ALIASED + " FROM app.delivery_batch b "
                + "JOIN app.delivery_plan p ON p.user_id = b.user_id "
                + "WHERE b.trigger_type = 'SCHEDULED' AND b.status = 'READY' "
                + "AND p.enabled = true "
                + "ORDER BY b.created_at ASC, b.id ASC LIMIT ?",
            BATCH_ROW_MAPPER,
            limit);
    }

    @Override
    public List<DeliveryBatchSummary> listByUser(
        UUID userId, Instant beforeCreatedAt, UUID beforeId, int limit) {
        StringBuilder sql = new StringBuilder(
            "SELECT " + BATCH_COLUMNS_ALIASED + ", "
                + "(SELECT count(*) FROM app.delivery_batch_item i WHERE i.batch_id = b.id) "
                + "AS item_count "
                + "FROM app.delivery_batch b WHERE b.user_id = ?");
        Object[] arguments;
        if (beforeCreatedAt != null && beforeId != null) {
            sql.append(" AND (b.created_at, b.id) < (?, ?)");
            arguments = new Object[] {
                userId,
                Timestamp.from(beforeCreatedAt),
                beforeId,
                limit
            };
        } else {
            arguments = new Object[] {userId, limit};
        }
        sql.append(" ORDER BY b.created_at DESC, b.id DESC LIMIT ?");
        return jdbcTemplate.query(
            sql.toString(),
            (rs, rowNum) -> new DeliveryBatchSummary(mapBatch(rs), rs.getInt("item_count")),
            arguments);
    }

    @Override
    public List<DeliveryBatchItem> listItems(UUID batchId) {
        List<DeliveryBatchItem> items = jdbcTemplate.query(
            "SELECT batch_id, feed_entry_id, ordinal, title_snapshot, author_snapshot, "
                + "source_title_snapshot, url_snapshot, published_at_snapshot, "
                + "sanitized_content_snapshot, content_source "
                + "FROM app.delivery_batch_item WHERE batch_id = ? ORDER BY ordinal ASC",
            (rs, rowNum) -> new DeliveryBatchItem(
                rs.getObject("batch_id", UUID.class),
                rs.getObject("feed_entry_id", UUID.class),
                rs.getInt("ordinal"),
                rs.getString("title_snapshot"),
                rs.getString("author_snapshot"),
                rs.getString("source_title_snapshot"),
                rs.getString("url_snapshot"),
                instant(rs, "published_at_snapshot"),
                rs.getString("sanitized_content_snapshot"),
                DeliveryItemContentSource.valueOf(rs.getString("content_source"))),
            batchId);
        if (items.isEmpty()) {
            return items;
        }
        Map<UUID, List<DeliveryBatchItemImage>> imagesByEntry = new HashMap<>();
        jdbcTemplate.query(
            "SELECT batch_id, feed_entry_id, image_ordinal, source_url, content_hash, media_type, "
                + "width, height, payload FROM app.delivery_batch_item_image "
                + "WHERE batch_id = ? ORDER BY feed_entry_id, image_ordinal",
            rs -> {
                DeliveryBatchItemImage image = new DeliveryBatchItemImage(
                    rs.getObject("batch_id", UUID.class),
                    rs.getObject("feed_entry_id", UUID.class),
                    rs.getInt("image_ordinal"),
                    rs.getString("source_url"),
                    rs.getString("content_hash"),
                    rs.getString("media_type"),
                    rs.getInt("width"),
                    rs.getInt("height"),
                    rs.getBytes("payload"));
                imagesByEntry.computeIfAbsent(image.feedEntryId(), key -> new ArrayList<>())
                    .add(image);
            },
            batchId);
        List<DeliveryBatchItem> result = new ArrayList<>(items.size());
        for (DeliveryBatchItem item : items) {
            List<DeliveryBatchItemImage> images = imagesByEntry.getOrDefault(
                item.feedEntryId(), List.of());
            result.add(new DeliveryBatchItem(
                item.batchId(),
                item.feedEntryId(),
                item.ordinal(),
                item.titleSnapshot(),
                item.authorSnapshot(),
                item.sourceTitleSnapshot(),
                item.urlSnapshot(),
                item.publishedAtSnapshot(),
                item.sanitizedContentSnapshot(),
                item.contentSource(),
                images.stream().map(image -> new DeliveryBatchItemImage(
                    image.batchId(),
                    image.feedEntryId(),
                    image.ordinal(),
                    image.sourceUrl(),
                    image.contentHash(),
                    image.mediaType(),
                    image.width(),
                    image.height(),
                    image.bytes())).toList()));
        }
        return result;
    }

    @Override
    public List<DeliveryAttempt> listAttempts(UUID batchId) {
        return jdbcTemplate.query(
            "SELECT id, batch_id, attempt_no, status, started_at, finished_at, "
                + "smtp_message_id, error_code, sanitized_detail "
                + "FROM app.delivery_attempt WHERE batch_id = ? ORDER BY attempt_no ASC",
            (rs, rowNum) -> new DeliveryAttempt(
                rs.getObject("id", UUID.class),
                rs.getObject("batch_id", UUID.class),
                rs.getInt("attempt_no"),
                DeliveryAttemptStatus.valueOf(rs.getString("status")),
                instant(rs, "started_at"),
                instant(rs, "finished_at"),
                rs.getString("smtp_message_id"),
                rs.getString("error_code"),
                rs.getString("sanitized_detail")),
            batchId);
    }

    @Override
    @Transactional
    public DeliveryBatchCreateOutcome createManual(
        DeliveryBatch batch, List<DeliveryBatchItem> items) {
        int inserted = insertBatch(
            batch,
            "ON CONFLICT (user_id, trigger_request_id) WHERE trigger_type = 'MANUAL' DO NOTHING");
        if (inserted == 1) {
            insertItems(batch.id(), items);
            return new DeliveryBatchCreateOutcome(batch, true);
        }
        DeliveryBatch existing = findManualByRequest(batch.userId(), batch.triggerRequestId())
            .orElseThrow(() -> new IllegalStateException(
                "Manual batch conflict without existing row"));
        return new DeliveryBatchCreateOutcome(existing, false);
    }

    @Override
    @Transactional
    public DeliveryBatchCreateOutcome createScheduled(
        DeliveryBatch batch, List<DeliveryBatchItem> items) {
        int inserted = insertBatch(
            batch,
            "ON CONFLICT (user_id, window_start, window_end, plan_version) "
                + "WHERE trigger_type = 'SCHEDULED' DO NOTHING");
        if (inserted == 1) {
            insertItems(batch.id(), items);
            return new DeliveryBatchCreateOutcome(batch, true);
        }
        DeliveryBatch existing = findScheduled(
            batch.userId(), batch.windowStart(), batch.windowEnd(), batch.planVersion())
            .orElseThrow(() -> new IllegalStateException(
                "Scheduled batch conflict without existing row"));
        return new DeliveryBatchCreateOutcome(existing, false);
    }

    @Override
    @Transactional
    public DeliveryBatchCancelOutcome cancelOwned(UUID batchId, UUID userId, Instant now) {
        List<DeliveryBatch> rows = jdbcTemplate.query(
            "SELECT " + BATCH_COLUMNS + " FROM app.delivery_batch "
                + "WHERE id = ? AND user_id = ? FOR UPDATE",
            BATCH_ROW_MAPPER,
            batchId,
            userId);
        if (rows.isEmpty()) {
            return new DeliveryBatchCancelOutcome(
                DeliveryBatchCancelOutcome.CancelStatus.NOT_FOUND, null);
        }
        DeliveryBatch batch = rows.get(0);
        if (batch.status() == DeliveryBatchStatus.CANCELLED) {
            return new DeliveryBatchCancelOutcome(
                DeliveryBatchCancelOutcome.CancelStatus.ALREADY_CANCELLED, batch);
        }
        if (!batch.status().cancellable()) {
            return new DeliveryBatchCancelOutcome(
                DeliveryBatchCancelOutcome.CancelStatus.NOT_CANCELLABLE, null);
        }
        int updated = jdbcTemplate.update(
            "UPDATE app.delivery_batch SET status = 'CANCELLED', lease_owner = NULL, lease_until = NULL "
                + "WHERE id = ? AND user_id = ? AND status = ?",
            batchId,
            userId,
            batch.status().name());
        if (updated != 1) {
            throw new IllegalStateException("Delivery batch cancellation raced with another update");
        }
        DeliveryBatch cancelled = findOwned(batchId, userId)
            .orElseThrow(() -> new IllegalStateException("Cancelled batch disappeared"));
        return new DeliveryBatchCancelOutcome(
            DeliveryBatchCancelOutcome.CancelStatus.CANCELLED, cancelled);
    }

    @Override
    public Optional<DeliveryBatch> claimNextBuildable(
        String owner, Instant now, Duration leaseDuration) {
        String sql = """
            WITH candidate AS (
                SELECT id
                FROM app.delivery_batch
                WHERE status = 'PLANNED'
                   OR (status = 'BUILDING' AND lease_until IS NOT NULL AND lease_until <= ?)
                ORDER BY created_at ASC, id ASC
                FOR UPDATE SKIP LOCKED
                LIMIT 1
            )
            UPDATE app.delivery_batch b
            SET status = 'BUILDING',
                build_started_at = COALESCE(b.build_started_at, ?),
                lease_owner = ?,
                lease_until = ?,
                last_error_code = NULL
            FROM candidate
            WHERE b.id = candidate.id
            RETURNING b.id, b.user_id, b.trigger_type, b.trigger_request_id, b.window_start,
                      b.window_end, b.timezone, b.plan_version, b.status, b.created_at,
                      b.build_started_at, b.ready_at, b.sent_at, b.epub_filename, b.epub_sha256,
                      b.epub_size_bytes, b.epub_generator_version, b.epub_template_version,
                      b.artifact_location, b.last_error_code, b.lease_owner, b.lease_until,
                      b.resent_from_batch_id
            """;
        return jdbcTemplate.query(
            sql,
            BATCH_ROW_MAPPER,
            Timestamp.from(now),
            Timestamp.from(now),
            owner,
            Timestamp.from(now.plus(leaseDuration))).stream().findFirst();
    }

    @Override
    public Optional<DeliveryBatch> claimOwnedBuildable(
        UUID batchId, UUID userId, String owner, Instant now, Duration leaseDuration) {
        int updated = jdbcTemplate.update(
            "UPDATE app.delivery_batch SET status = 'BUILDING', "
                + "build_started_at = COALESCE(build_started_at, ?), lease_owner = ?, "
                + "lease_until = ?, last_error_code = NULL "
                + "WHERE id = ? AND user_id = ? AND status = 'PLANNED'",
            Timestamp.from(now),
            owner,
            Timestamp.from(now.plus(leaseDuration)),
            batchId,
            userId);
        if (updated != 1) {
            return Optional.empty();
        }
        return findOwned(batchId, userId);
    }

    @Override
    public boolean renewLease(UUID batchId, String owner, Instant now, Instant leaseUntil) {
        return jdbcTemplate.update(
            "UPDATE app.delivery_batch SET lease_until = ? "
                + "WHERE id = ? AND status = 'BUILDING' AND lease_owner = ? "
                + "AND lease_until IS NOT NULL AND lease_until > ?",
            Timestamp.from(leaseUntil),
            batchId,
            owner,
            Timestamp.from(now)) == 1;
    }

    @Override
    public boolean markReady(
        UUID batchId,
        String owner,
        Instant now,
        String epubFilename,
        byte[] epubSha256,
        long epubSizeBytes,
        String epubGeneratorVersion,
        String epubTemplateVersion,
        String artifactLocation) {
        return jdbcTemplate.update(
            "UPDATE app.delivery_batch SET status = 'READY', ready_at = ?, epub_filename = ?, "
                + "epub_sha256 = ?, epub_size_bytes = ?, epub_generator_version = ?, "
                + "epub_template_version = ?, artifact_location = ?, last_error_code = NULL, "
                + "lease_owner = NULL, lease_until = NULL "
                + "WHERE id = ? AND status = 'BUILDING' AND lease_owner = ? "
                + "AND lease_until IS NOT NULL AND lease_until > ?",
            Timestamp.from(now),
            epubFilename,
            epubSha256,
            epubSizeBytes,
            epubGeneratorVersion,
            epubTemplateVersion,
            artifactLocation,
            batchId,
            owner,
            Timestamp.from(now)) == 1;
    }

    @Override
    public boolean markFailed(UUID batchId, String owner, Instant now, String errorCode) {
        return jdbcTemplate.update(
            "UPDATE app.delivery_batch SET status = 'FAILED', last_error_code = ?, "
                + "lease_owner = NULL, lease_until = NULL "
                + "WHERE id = ? AND status = 'BUILDING' AND lease_owner = ? "
                + "AND lease_until IS NOT NULL AND lease_until > ?",
            errorCode,
            batchId,
            owner,
            Timestamp.from(now)) == 1;
    }

    @Override
    @Transactional
    public Optional<DeliveryBatchSendClaim> claimReadyForSend(
        UUID batchId,
        UUID userId,
        String owner,
        Instant now,
        Duration leaseDuration,
        byte[] recipientHash) {
        List<DeliveryBatch> rows = jdbcTemplate.query(
            "SELECT " + BATCH_COLUMNS + " FROM app.delivery_batch "
                + "WHERE id = ? AND user_id = ? FOR UPDATE",
            BATCH_ROW_MAPPER,
            batchId,
            userId);
        if (rows.isEmpty() || rows.get(0).status() != DeliveryBatchStatus.READY) {
            return Optional.empty();
        }
        int nextAttemptNo = jdbcTemplate.queryForObject(
            "SELECT COALESCE(MAX(attempt_no), 0) + 1 FROM app.delivery_attempt "
                + "WHERE batch_id = ?",
            Integer.class,
            batchId);
        UUID attemptId = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.delivery_attempt ("
                + "id, batch_id, attempt_no, status, started_at, recipient_hash) "
                + "VALUES (?, ?, ?, 'CREATED', ?, ?)",
            attemptId,
            batchId,
            nextAttemptNo,
            Timestamp.from(now),
            recipientHash);
        jdbcTemplate.update(
            "UPDATE app.delivery_attempt SET status = 'SENDING' "
                + "WHERE id = ? AND batch_id = ? AND status = 'CREATED'",
            attemptId,
            batchId);
        int updated = jdbcTemplate.update(
            "UPDATE app.delivery_batch SET status = 'SENDING', lease_owner = ?, lease_until = ?, "
                + "last_error_code = NULL "
                + "WHERE id = ? AND user_id = ? AND status = 'READY'",
            owner,
            Timestamp.from(now.plus(leaseDuration)),
            batchId,
            userId);
        if (updated != 1) {
            throw new IllegalStateException("Delivery batch send claim raced with another update");
        }
        DeliveryBatch claimed = findOwned(batchId, userId)
            .orElseThrow(() -> new IllegalStateException("Claimed delivery batch disappeared"));
        DeliveryAttempt attempt = findAttempt(attemptId)
            .orElseThrow(() -> new IllegalStateException("Claimed delivery attempt disappeared"));
        return Optional.of(new DeliveryBatchSendClaim(claimed, attempt));
    }

    @Override
    @Transactional
    public DeliveryBatchSendReconcileOutcome reconcileStaleSending(
        UUID batchId, UUID userId, Instant now) {
        List<DeliveryBatch> rows = jdbcTemplate.query(
            "SELECT " + BATCH_COLUMNS + " FROM app.delivery_batch "
                + "WHERE id = ? AND user_id = ? FOR UPDATE",
            BATCH_ROW_MAPPER,
            batchId,
            userId);
        if (rows.isEmpty()) {
            return new DeliveryBatchSendReconcileOutcome(
                DeliveryBatchSendReconcileOutcome.Status.NOT_FOUND, null);
        }
        DeliveryBatch batch = rows.get(0);
        if (batch.status() != DeliveryBatchStatus.SENDING) {
            return new DeliveryBatchSendReconcileOutcome(
                DeliveryBatchSendReconcileOutcome.Status.NOT_SENDING, batch);
        }
        if (batch.leaseUntil() != null && batch.leaseUntil().isAfter(now)) {
            return new DeliveryBatchSendReconcileOutcome(
                DeliveryBatchSendReconcileOutcome.Status.STILL_ACTIVE, batch);
        }
        List<UUID> sendingAttempts = jdbcTemplate.query(
            "SELECT id FROM app.delivery_attempt WHERE batch_id = ? AND status = 'SENDING' "
                + "ORDER BY attempt_no DESC LIMIT 1 FOR UPDATE",
            (rs, rowNum) -> rs.getObject("id", UUID.class),
            batchId);
        if (!sendingAttempts.isEmpty()) {
            jdbcTemplate.update(
                "UPDATE app.delivery_attempt SET status = 'UNKNOWN', finished_at = ?, "
                    + "error_code = 'SMTP_RESULT_UNKNOWN', sanitized_detail = ? "
                    + "WHERE id = ? AND status = 'SENDING'",
                Timestamp.from(now),
                "Previous send lease expired before an SMTP result was recorded.",
                sendingAttempts.get(0));
        }
        int updated = jdbcTemplate.update(
            "UPDATE app.delivery_batch SET status = 'UNCERTAIN', "
                + "last_error_code = 'SMTP_RESULT_UNKNOWN', lease_owner = NULL, lease_until = NULL "
                + "WHERE id = ? AND user_id = ? AND status = 'SENDING'",
            batchId,
            userId);
        if (updated != 1) {
            throw new IllegalStateException("Stale send reconciliation raced with another update");
        }
        DeliveryBatch reconciled = findOwned(batchId, userId)
            .orElseThrow(() -> new IllegalStateException("Reconciled delivery batch disappeared"));
        return new DeliveryBatchSendReconcileOutcome(
            DeliveryBatchSendReconcileOutcome.Status.RECONCILED, reconciled);
    }

    @Override
    public List<StaleSendingBatch> findStaleSending(Instant now, int limit) {
        return jdbcTemplate.query(
            "SELECT id, user_id FROM app.delivery_batch "
                + "WHERE status = 'SENDING' AND (lease_until IS NULL OR lease_until <= ?) "
                + "ORDER BY lease_until NULLS FIRST, id ASC LIMIT ?",
            (rs, rowNum) -> new StaleSendingBatch(
                rs.getObject("id", UUID.class),
                rs.getObject("user_id", UUID.class)),
            Timestamp.from(now),
            limit);
    }

    @Override
    public Map<DeliveryBatchStatus, Integer> countByUser(UUID userId) {
        return queryStatusCounts(
            "SELECT status, count(*) AS status_count FROM app.delivery_batch "
                + "WHERE user_id = ? GROUP BY status",
            userId);
    }

    @Override
    public Map<DeliveryBatchStatus, Integer> countAllByStatus() {
        return queryStatusCounts(
            "SELECT status, count(*) AS status_count FROM app.delivery_batch GROUP BY status");
    }

    @Override
    public int countStaleBuildLeases(Instant now) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_batch WHERE status = 'BUILDING' "
                + "AND (lease_until IS NULL OR lease_until <= ?)",
            Integer.class,
            Timestamp.from(now));
        return count == null ? 0 : count;
    }

    private Map<DeliveryBatchStatus, Integer> queryStatusCounts(String sql, Object... arguments) {
        Map<DeliveryBatchStatus, Integer> counts = new EnumMap<>(DeliveryBatchStatus.class);
        for (DeliveryBatchStatus status : DeliveryBatchStatus.values()) {
            counts.put(status, 0);
        }
        jdbcTemplate.query(sql, rs -> {
            DeliveryBatchStatus status = DeliveryBatchStatus.valueOf(rs.getString("status"));
            counts.put(status, rs.getInt("status_count"));
        }, arguments);
        return counts;
    }

    @Override
    @Transactional
    public boolean finishSend(
        UUID batchId,
        UUID attemptId,
        String owner,
        Instant now,
        DeliveryAttemptStatus resultStatus,
        String smtpMessageId,
        String errorCode,
        String sanitizedDetail) {
        DeliveryBatchStatus targetStatus = switch (resultStatus) {
            case ACCEPTED -> DeliveryBatchStatus.SENT;
            case REJECTED -> DeliveryBatchStatus.FAILED;
            case UNKNOWN -> DeliveryBatchStatus.UNCERTAIN;
            default -> throw new IllegalArgumentException(
                "finishSend result status must be ACCEPTED, REJECTED or UNKNOWN");
        };
        List<DeliveryBatch> rows = jdbcTemplate.query(
            "SELECT " + BATCH_COLUMNS + " FROM app.delivery_batch WHERE id = ? FOR UPDATE",
            BATCH_ROW_MAPPER,
            batchId);
        if (rows.isEmpty()) {
            return false;
        }
        DeliveryBatch batch = rows.get(0);
        if (batch.status() != DeliveryBatchStatus.SENDING
            || !owner.equals(batch.leaseOwner())) {
            return false;
        }
        int attemptUpdated = jdbcTemplate.update(
            "UPDATE app.delivery_attempt SET status = ?, finished_at = ?, smtp_message_id = ?, "
                + "error_code = ?, sanitized_detail = ? "
                + "WHERE id = ? AND batch_id = ? AND status = 'SENDING'",
            resultStatus.name(),
            Timestamp.from(now),
            smtpMessageId,
            resultStatus == DeliveryAttemptStatus.ACCEPTED ? null : errorCode,
            resultStatus == DeliveryAttemptStatus.ACCEPTED ? null : sanitizedDetail,
            attemptId,
            batchId);
        if (attemptUpdated != 1) {
            return false;
        }
        int batchUpdated = jdbcTemplate.update(
            "UPDATE app.delivery_batch SET status = ?, "
                + "sent_at = CASE WHEN ? THEN ? ELSE sent_at END, "
                + "last_error_code = ?, lease_owner = NULL, lease_until = NULL "
                + "WHERE id = ? AND status = 'SENDING' AND lease_owner = ?",
            targetStatus.name(),
            resultStatus == DeliveryAttemptStatus.ACCEPTED,
            Timestamp.from(now),
            resultStatus == DeliveryAttemptStatus.ACCEPTED ? null : errorCode,
            batchId,
            owner);
        if (batchUpdated != 1) {
            throw new IllegalStateException("Delivery batch send completion raced with another update");
        }
        return true;
    }

    @Override
    public int countArtifactCleanupEligible(Instant cutoff) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_batch WHERE " + ARTIFACT_CLEANUP_CONDITION,
            Integer.class,
            Timestamp.from(cutoff));
        return count == null ? 0 : count;
    }

    @Override
    public List<ArtifactCleanupCandidate> findArtifactCleanupEligible(
        Instant cutoff, int limit) {
        return jdbcTemplate.query(
            "SELECT id, artifact_location FROM app.delivery_batch WHERE "
                + ARTIFACT_CLEANUP_CONDITION
                + " ORDER BY COALESCE(sent_at, ready_at, created_at) ASC, id ASC LIMIT ?",
            (rs, rowNum) -> new ArtifactCleanupCandidate(
                rs.getObject("id", UUID.class),
                rs.getString("artifact_location")),
            Timestamp.from(cutoff),
            limit);
    }

    @Override
    public boolean markArtifactPurged(UUID batchId, Instant cutoff, Instant now) {
        return jdbcTemplate.update(
            "UPDATE app.delivery_batch SET artifact_location = NULL, artifact_purged_at = ? "
                + "WHERE id = ? AND " + ARTIFACT_CLEANUP_CONDITION,
            Timestamp.from(now),
            batchId,
            Timestamp.from(cutoff)) == 1;
    }

    private Optional<DeliveryAttempt> findAttempt(UUID attemptId) {
        return jdbcTemplate.query(
            "SELECT id, batch_id, attempt_no, status, started_at, finished_at, "
                + "smtp_message_id, error_code, sanitized_detail "
                + "FROM app.delivery_attempt WHERE id = ?",
            (rs, rowNum) -> new DeliveryAttempt(
                rs.getObject("id", UUID.class),
                rs.getObject("batch_id", UUID.class),
                rs.getInt("attempt_no"),
                DeliveryAttemptStatus.valueOf(rs.getString("status")),
                instant(rs, "started_at"),
                instant(rs, "finished_at"),
                rs.getString("smtp_message_id"),
                rs.getString("error_code"),
                rs.getString("sanitized_detail")),
            attemptId).stream().findFirst();
    }

    private int insertBatch(DeliveryBatch batch, String conflictClause) {
        String sql = "INSERT INTO app.delivery_batch ("
            + "id, user_id, trigger_type, trigger_request_id, window_start, window_end, timezone, "
            + "plan_version, status, created_at, resent_from_batch_id) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
            + conflictClause;
        return jdbcTemplate.update(
            sql,
            batch.id(),
            batch.userId(),
            batch.triggerType().name(),
            batch.triggerRequestId(),
            Timestamp.from(batch.windowStart()),
            Timestamp.from(batch.windowEnd()),
            batch.timezone(),
            batch.planVersion(),
            batch.status().name(),
            Timestamp.from(batch.createdAt()),
            batch.resentFromBatchId());
    }

    private void insertItems(UUID batchId, List<DeliveryBatchItem> items) {
        if (items.isEmpty()) {
            return;
        }
        String sql = "INSERT INTO app.delivery_batch_item ("
            + "batch_id, feed_entry_id, ordinal, title_snapshot, author_snapshot, "
            + "source_title_snapshot, url_snapshot, published_at_snapshot, "
            + "sanitized_content_snapshot, content_source) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        jdbcTemplate.batchUpdate(sql, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int index) throws SQLException {
                DeliveryBatchItem item = items.get(index);
                if (!batchId.equals(item.batchId())) {
                    throw new SQLException("Batch item batch id mismatch");
                }
                ps.setObject(1, item.batchId());
                ps.setObject(2, item.feedEntryId());
                ps.setInt(3, item.ordinal());
                ps.setString(4, item.titleSnapshot());
                ps.setString(5, item.authorSnapshot());
                ps.setString(6, item.sourceTitleSnapshot());
                ps.setString(7, item.urlSnapshot());
                setInstant(ps, 8, item.publishedAtSnapshot());
                ps.setString(9, item.sanitizedContentSnapshot());
                ps.setString(10, item.contentSource().name());
            }

            @Override
            public int getBatchSize() {
                return items.size();
            }
        });
        insertItemImages(batchId, items);
    }

    private void insertItemImages(UUID batchId, List<DeliveryBatchItem> items) {
        List<DeliveryBatchItemImage> images = items.stream()
            .flatMap(item -> item.images().stream())
            .toList();
        if (images.isEmpty()) {
            return;
        }
        String sql = "INSERT INTO app.delivery_batch_item_image ("
            + "batch_id, feed_entry_id, image_ordinal, source_url, content_hash, media_type, "
            + "width, height, size_bytes, payload, created_at) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        jdbcTemplate.batchUpdate(sql, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int index) throws SQLException {
                DeliveryBatchItemImage image = images.get(index);
                if (!batchId.equals(image.batchId())) {
                    throw new SQLException("Batch image batch id mismatch");
                }
                ps.setObject(1, image.batchId());
                ps.setObject(2, image.feedEntryId());
                ps.setInt(3, image.ordinal());
                ps.setString(4, image.sourceUrl());
                ps.setString(5, image.contentHash());
                ps.setString(6, image.mediaType());
                ps.setInt(7, image.width());
                ps.setInt(8, image.height());
                ps.setInt(9, image.bytes().length);
                ps.setBytes(10, image.bytes());
                ps.setTimestamp(11, Timestamp.from(Instant.now()));
            }

            @Override
            public int getBatchSize() {
                return images.size();
            }
        });
    }

    private static DeliveryBatch mapBatch(ResultSet rs) throws SQLException {
        return new DeliveryBatch(
            rs.getObject("id", UUID.class),
            rs.getObject("user_id", UUID.class),
            DeliveryBatchTriggerType.valueOf(rs.getString("trigger_type")),
            rs.getObject("trigger_request_id", UUID.class),
            instant(rs, "window_start"),
            instant(rs, "window_end"),
            rs.getString("timezone"),
            rs.getInt("plan_version"),
            DeliveryBatchStatus.valueOf(rs.getString("status")),
            instant(rs, "created_at"),
            instant(rs, "build_started_at"),
            instant(rs, "ready_at"),
            instant(rs, "sent_at"),
            rs.getString("epub_filename"),
            rs.getBytes("epub_sha256"),
            rs.getObject("epub_size_bytes", Long.class),
            rs.getString("epub_generator_version"),
            rs.getString("epub_template_version"),
            rs.getString("artifact_location"),
            rs.getString("last_error_code"),
            rs.getString("lease_owner"),
            instant(rs, "lease_until"),
            rs.getObject("resent_from_batch_id", UUID.class));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static void setInstant(PreparedStatement ps, int index, Instant value)
        throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.TIMESTAMP_WITH_TIMEZONE);
        } else {
            ps.setTimestamp(index, Timestamp.from(value));
        }
    }
}
