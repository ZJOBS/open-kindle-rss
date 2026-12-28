package com.openkindlerss.delivery.application;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.DeliverySafetyProperties;
import com.openkindlerss.delivery.domain.DeliveryBatchStatus;
import com.openkindlerss.delivery.domain.DeliverySafetyEvent;
import com.openkindlerss.delivery.domain.DeliverySafetyEventType;
import com.openkindlerss.delivery.domain.DeliverySafetyPauseReason;
import com.openkindlerss.delivery.domain.DeliverySafetyState;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 自动投递安全门控应用服务。
 *
 * <p>门控持久化在 {@code app.delivery_safety_state}，默认处于暂停状态。该门控只阻断自动计划
 * 扫描、自动构建与自动发送，不阻断用户显式发起的手动批次与手动发送端点。人工恢复必须显式
 * 确认已核查积压，且当前不能存在 {@code SENDING} 批次；恢复/暂停均写入审计事件与当时
 * {@code UNCERTAIN}/{@code SENDING} 数量快照，恢复不会自动重发任何 {@code UNCERTAIN} 批次。
 *
 * <p>启动时比较数据库实例令牌与本地卷标记文件：数据库已初始化但本地文件缺失、损坏或令牌不同
 * 时视为疑似备份恢复，自动暂停自动投递并轮换令牌。日志不输出令牌、邮箱、正文或 secret。
 *
 * @author zhangjie
 */
@Service
public class DeliverySafetyService {

    private static final Logger log = LoggerFactory.getLogger(DeliverySafetyService.class);

    private final DeliverySafetyStore store;
    private final DeliveryBatchStore batches;
    private final DeliverySafetyProperties properties;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public DeliverySafetyService(
        DeliverySafetyStore store,
        DeliveryBatchStore batches,
        DeliverySafetyProperties properties,
        PlatformTransactionManager transactionManager,
        Clock clock) {
        this.store = store;
        this.batches = batches;
        this.properties = properties;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /**
     * 当前自动投递是否处于暂停状态；查询异常时不视为已恢复（由调度入口隔离并记录失败）。
     */
    public boolean isAutomationPaused() {
        return store.findState().paused();
    }

    /**
     * 读取当前安全门控状态与指定用户的批次统计快照，供运维 API 使用。
     */
    public DeliverySafetyStatus statusForUser(UUID userId) {
        if (userId == null) {
            throw new IllegalArgumentException("userId must not be null");
        }
        DeliverySafetyState state = store.findState();
        return new DeliverySafetyStatus(
            state.paused(),
            state.pauseReason() == null ? null : state.pauseReason().name(),
            state.pausedAt(),
            state.updatedAt(),
            state.lastResumedAt(),
            toBatchCounts(batches.countByUser(userId)));
    }

    /**
     * 已认证用户显式暂停自动投递；已暂停时幂等返回当前状态且不覆盖既有暂停原因。
     */
    public DeliverySafetyStatus pauseByUser(UUID actorUserId) {
        if (actorUserId == null) {
            throw new IllegalArgumentException("actorUserId must not be null");
        }
        Instant now = clock.instant();
        return transactionTemplate.execute(status -> {
            DeliverySafetyState current = store.lockState();
            if (current.paused()) {
                return toStatus(current, actorUserId);
            }
            Map<DeliveryBatchStatus, Integer> counts = batches.countAllByStatus();
            store.updatePaused(DeliverySafetyPauseReason.MANUAL_PAUSE, now, now);
            store.insertEvent(new DeliverySafetyEvent(
                UUID.randomUUID(),
                DeliverySafetyEventType.MANUAL_PAUSE,
                actorUserId,
                DeliverySafetyPauseReason.MANUAL_PAUSE,
                count(counts, DeliveryBatchStatus.UNCERTAIN),
                count(counts, DeliveryBatchStatus.SENDING),
                now));
            log.info(
                "Delivery automation paused manually actorUserId={} uncertainBatches={} "
                    + "sendingBatches={}",
                actorUserId,
                count(counts, DeliveryBatchStatus.UNCERTAIN),
                count(counts, DeliveryBatchStatus.SENDING));
            return toStatus(store.findState(), actorUserId);
        });
    }

    /**
     * 已认证用户在明确确认已核查积压后恢复自动投递。
     *
     * <p>未确认返回 409 {@code DELIVERY_SAFETY_CONFIRMATION_REQUIRED}；仍存在 {@code SENDING}
     * 批次时返回 409 {@code DELIVERY_SAFETY_SENDING_IN_PROGRESS}，需先等待完成或由恢复作业核对为
     * {@code UNCERTAIN}。已恢复时幂等返回当前状态。
     */
    public DeliverySafetyStatus resumeByUser(UUID actorUserId, boolean confirmBacklogReviewed) {
        if (actorUserId == null) {
            throw new IllegalArgumentException("actorUserId must not be null");
        }
        if (!confirmBacklogReviewed) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "DELIVERY_SAFETY_CONFIRMATION_REQUIRED",
                "恢复自动投递前必须显式确认已人工核查积压批次与 UNCERTAIN 批次");
        }
        Instant now = clock.instant();
        return transactionTemplate.execute(status -> {
            DeliverySafetyState current = store.lockState();
            if (!current.paused()) {
                return toStatus(current, actorUserId);
            }
            Map<DeliveryBatchStatus, Integer> counts = batches.countAllByStatus();
            int sending = count(counts, DeliveryBatchStatus.SENDING);
            int uncertain = count(counts, DeliveryBatchStatus.UNCERTAIN);
            if (sending > 0) {
                throw new ApiException(
                    HttpStatus.CONFLICT,
                    "DELIVERY_SAFETY_SENDING_IN_PROGRESS",
                    "仍有 SENDING 批次，请等待发送完成或先运行恢复作业核对后再恢复自动投递");
            }
            store.updateResumed(now, actorUserId, now);
            store.insertEvent(new DeliverySafetyEvent(
                UUID.randomUUID(),
                DeliverySafetyEventType.MANUAL_RESUME,
                actorUserId,
                null,
                uncertain,
                sending,
                now));
            log.info(
                "Delivery automation resumed manually actorUserId={} uncertainBatches={}",
                actorUserId,
                uncertain);
            return toStatus(store.findState(), actorUserId);
        });
    }

    /**
     * 启动时核对实例运行标记，初始化令牌或在疑似备份恢复时暂停自动投递。
     */
    public InstanceMarkerOutcome verifyInstanceMarker() {
        Instant now = clock.instant();
        Optional<UUID> databaseToken = store.findInstanceToken();
        if (databaseToken.isEmpty()) {
            UUID token = UUID.randomUUID();
            transactionTemplate.executeWithoutResult(status -> store.saveInstanceToken(token, now));
            writeMarkerFile(token);
            log.info("Delivery safety instance marker initialized databaseTokenPresent=false");
            return InstanceMarkerOutcome.INITIALIZED;
        }
        Optional<UUID> fileToken = readMarkerFile();
        if (fileToken.isPresent() && fileToken.get().equals(databaseToken.get())) {
            return InstanceMarkerOutcome.MATCHED;
        }
        UUID newToken = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(status -> {
            // 锁定安全状态行，确保疑似恢复暂停与审计事件在同一事务内写入。
            store.lockState();
            Map<DeliveryBatchStatus, Integer> counts = batches.countAllByStatus();
            store.updatePaused(DeliverySafetyPauseReason.BACKUP_RESTORE_SUSPECTED, now, now);
            store.insertEvent(new DeliverySafetyEvent(
                UUID.randomUUID(),
                DeliverySafetyEventType.BACKUP_RESTORE_DETECTED,
                null,
                DeliverySafetyPauseReason.BACKUP_RESTORE_SUSPECTED,
                count(counts, DeliveryBatchStatus.UNCERTAIN),
                count(counts, DeliveryBatchStatus.SENDING),
                now));
            store.saveInstanceToken(newToken, now);
        });
        writeMarkerFile(newToken);
        log.warn(
            "Delivery safety backup restore suspected databaseTokenPresent=true "
                + "markerFileReadable={} autoDeliveryPaused=true reason={}",
            fileToken.isPresent(),
            DeliverySafetyPauseReason.BACKUP_RESTORE_SUSPECTED);
        return InstanceMarkerOutcome.RESTORE_SUSPECTED;
    }

    private Optional<UUID> readMarkerFile() {
        Path path = Path.of(properties.getInstanceMarkerFile());
        try {
            if (!Files.isRegularFile(path)) {
                return Optional.empty();
            }
            String content = Files.readString(path, StandardCharsets.UTF_8).trim();
            return Optional.of(UUID.fromString(content));
        } catch (IOException | IllegalArgumentException exception) {
            log.warn(
                "Delivery safety instance marker unreadable errorType={}",
                exception.getClass().getName());
            return Optional.empty();
        }
    }

    private void writeMarkerFile(UUID token) {
        Path path = Path.of(properties.getInstanceMarkerFile());
        Path parent = path.toAbsolutePath().getParent();
        Path temporary = null;
        try {
            if (parent != null) {
                Files.createDirectories(parent);
            }
            temporary = Files.createTempFile(parent, "instance-token-", ".tmp");
            Files.writeString(temporary, token.toString() + "\n", StandardCharsets.UTF_8);
            try {
                Files.move(
                    temporary,
                    path,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException ignored) {
                    // 忽略临时文件清理失败，下一次启动会保守判定为疑似恢复。
                }
            }
            log.warn(
                "Delivery safety instance marker write failed errorType={}",
                exception.getClass().getName());
        }
    }

    private DeliverySafetyStatus toStatus(DeliverySafetyState state, UUID userId) {
        return new DeliverySafetyStatus(
            state.paused(),
            state.pauseReason() == null ? null : state.pauseReason().name(),
            state.pausedAt(),
            state.updatedAt(),
            state.lastResumedAt(),
            toBatchCounts(batches.countByUser(userId)));
    }

    private static DeliveryBatchCounts toBatchCounts(Map<DeliveryBatchStatus, Integer> counts) {
        return new DeliveryBatchCounts(
            count(counts, DeliveryBatchStatus.PLANNED),
            count(counts, DeliveryBatchStatus.BUILDING),
            count(counts, DeliveryBatchStatus.READY),
            count(counts, DeliveryBatchStatus.SENDING),
            count(counts, DeliveryBatchStatus.SENT),
            count(counts, DeliveryBatchStatus.PARTIAL),
            count(counts, DeliveryBatchStatus.FAILED),
            count(counts, DeliveryBatchStatus.UNCERTAIN),
            count(counts, DeliveryBatchStatus.CANCELLED));
    }

    private static int count(Map<DeliveryBatchStatus, Integer> counts, DeliveryBatchStatus status) {
        return counts.getOrDefault(status, 0);
    }

    /**
     * 启动实例标记核对结果。
     */
    public enum InstanceMarkerOutcome {
        /** 首次初始化数据库与本地标记文件，未判定为恢复。 */
        INITIALIZED,
        /** 数据库与本地标记一致，未判定为恢复。 */
        MATCHED,
        /** 数据库与本地标记不一致或本地标记缺失，已暂停自动投递。 */
        RESTORE_SUSPECTED
    }
}
