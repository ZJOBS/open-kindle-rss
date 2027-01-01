package com.openkindlerss.delivery.application;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.DeliveryProperties;
import com.openkindlerss.content.application.ArticleImage;
import com.openkindlerss.content.application.ArticleImageQuery;
import com.openkindlerss.delivery.domain.DeliveryAttempt;
import com.openkindlerss.delivery.domain.DeliveryBatch;
import com.openkindlerss.delivery.domain.DeliveryBatchItem;
import com.openkindlerss.delivery.domain.DeliveryBatchItemImage;
import com.openkindlerss.delivery.domain.DeliveryBatchStatus;
import com.openkindlerss.delivery.domain.DeliveryBatchTriggerType;
import com.openkindlerss.delivery.domain.DeliveryItemContentSource;
import com.openkindlerss.delivery.domain.DeliveryPlan;
import com.openkindlerss.delivery.domain.DeliveryWindow;
import com.openkindlerss.library.application.WindowEntryCandidate;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 投递批次登记、不可变快照、查询与取消应用服务。
 *
 * <p>手动批次以 {@code Idempotency-Key}（UUID）映射 {@code trigger_request_id}，重复请求返回既有批次；
 * 自动批次按 {@code (user_id, window_start, window_end, plan_version)} 唯一。批次与条目快照在同一事务内写入，
 * 候选选择复用 {@link DeliveryCandidateSelector} 与 {@link DeliverySelectedContent}，与只读预览保持一致语义。
 * 所有查询与取消均以当前会话用户 ID 为边界；本服务不写入 READY 状态，也不发送邮件。
 *
 * @author zhangjie
 */
@Service
public class DeliveryBatchService {

    private final DeliveryPlanStore plans;
    private final DeliveryBatchStore batches;
    private final DeliveryCandidateSelector candidateSelector;
    private final ArticleImageQuery articleImages;
    private final DeliveryProperties properties;
    private final Clock clock;

    public DeliveryBatchService(
        DeliveryPlanStore plans,
        DeliveryBatchStore batches,
        DeliveryCandidateSelector candidateSelector,
        ArticleImageQuery articleImages,
        DeliveryProperties properties,
        Clock clock) {
        this.plans = plans;
        this.batches = batches;
        this.candidateSelector = candidateSelector;
        this.articleImages = articleImages;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 手动创建当前用户批次；相同幂等键返回既有批次且不重复写入快照。
     *
     * @param userId         当前会话用户
     * @param idempotencyKey 必需 UUID 字符串，映射到 trigger_request_id
     * @param atRaw          可选带偏移 ISO-8601 时间；缺省使用当前时钟
     */
    public DeliveryBatchCreationResult createManual(UUID userId, String idempotencyKey, String atRaw) {
        UUID requestId = parseIdempotencyKey(idempotencyKey);
        Optional<DeliveryBatch> existing = batches.findManualByRequest(userId, requestId);
        if (existing.isPresent()) {
            return new DeliveryBatchCreationResult(detail(userId, existing.get().id()), false);
        }

        DeliveryPlan plan = plans.findByUserId(userId)
            .orElseThrow(DeliveryBatchService::planNotFound);
        Instant at = parseAt(atRaw);
        DeliveryCandidateSelection selection = candidateSelector.select(userId, plan, at);
        if (selection.selectedCandidates().isEmpty()) {
            throw batchEmpty();
        }
        Instant now = clock.instant();
        UUID batchId = UUID.randomUUID();
        DeliveryBatch batch = new DeliveryBatch(
            batchId,
            userId,
            DeliveryBatchTriggerType.MANUAL,
            requestId,
            selection.window().start(),
            selection.window().end(),
            plan.timezone(),
            plan.planVersion(),
            DeliveryBatchStatus.PLANNED,
            now,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null);
        List<DeliveryBatchItem> items = snapshotItems(batchId, selection.selectedCandidates());
        DeliveryBatchCreateOutcome outcome = batches.createManual(batch, items);
        return new DeliveryBatchCreationResult(
            detail(userId, outcome.batch().id()), outcome.created());
    }

    /**
     * 为已启用计划按给定时刻创建自动批次；空窗口或计划未启用时不创建批次。
     *
     * <p>同一用户、窗口与计划版本重复调用返回既有批次；并发触发由数据库部分唯一索引保证只有一个批次。
     *
     * @param userId 当前会话用户
     * @param at     计算窗口使用的时刻（UTC）
     */
    public Optional<DeliveryBatch> createScheduled(UUID userId, Instant at) {
        Optional<DeliveryPlan> maybePlan = plans.findByUserId(userId);
        if (maybePlan.isEmpty() || !maybePlan.get().enabled()) {
            return Optional.empty();
        }
        DeliveryPlan plan = maybePlan.get();
        DeliveryWindow window = plan.windowPolicy()
            .nextWindowAt(at, plan.localTime(), ZoneId.of(plan.timezone()));
        return createScheduledOutcome(userId, plan, window)
            .map(DeliveryBatchCreateOutcome::batch);
    }

    /**
     * 为已启用计划按持久化的确定窗口创建或返回自动批次；用于自动调度在延迟或关机补跑时
     * 保留原计划窗口，不按当前时刻重新选择窗口。
     *
     * <p>空窗口或计划未启用时返回空；命中 {@code (user_id, window_start, window_end,
     * plan_version)} 唯一键时返回既有批次且不重算候选快照。
     *
     * @param userId      当前用户
     * @param windowStart 计划窗口起点（含，UTC）
     * @param windowEnd   计划窗口终点（不含，UTC）
     */
    public Optional<DeliveryBatchCreateOutcome> createScheduledForWindow(
        UUID userId, Instant windowStart, Instant windowEnd) {
        if (userId == null || windowStart == null || windowEnd == null) {
            throw new IllegalArgumentException("userId, windowStart and windowEnd must not be null");
        }
        if (!windowEnd.isAfter(windowStart)) {
            throw new IllegalArgumentException("windowEnd must be after windowStart");
        }
        Optional<DeliveryPlan> maybePlan = plans.findByUserId(userId);
        if (maybePlan.isEmpty() || !maybePlan.get().enabled()) {
            return Optional.empty();
        }
        DeliveryPlan plan = maybePlan.get();
        ZoneId zone = ZoneId.of(plan.timezone());
        DeliveryWindow window = new DeliveryWindow(
            windowStart, windowEnd, zone, plan.windowPolicy());
        DeliveryWindow expected = plan.windowPolicy().windowEndingOn(
            windowEnd.atZone(zone).toLocalDate(), plan.localTime(), zone);
        if (!expected.start().equals(windowStart) || !expected.end().equals(windowEnd)) {
            throw new IllegalArgumentException(
                "Window does not match delivery plan policy and local time");
        }
        return createScheduledOutcome(userId, plan, window);
    }

    private Optional<DeliveryBatchCreateOutcome> createScheduledOutcome(
        UUID userId, DeliveryPlan plan, DeliveryWindow window) {
        Optional<DeliveryBatch> existing = batches.findScheduled(
            userId, window.start(), window.end(), plan.planVersion());
        if (existing.isPresent()) {
            return Optional.of(new DeliveryBatchCreateOutcome(existing.get(), false));
        }

        DeliveryCandidateSelection selection =
            candidateSelector.selectForWindow(userId, plan, window);
        if (selection.selectedCandidates().isEmpty()) {
            return Optional.empty();
        }
        UUID batchId = UUID.randomUUID();
        DeliveryBatch batch = new DeliveryBatch(
            batchId,
            userId,
            DeliveryBatchTriggerType.SCHEDULED,
            null,
            selection.window().start(),
            selection.window().end(),
            plan.timezone(),
            plan.planVersion(),
            DeliveryBatchStatus.PLANNED,
            clock.instant(),
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null);
        List<DeliveryBatchItem> items = snapshotItems(batchId, selection.selectedCandidates());
        return Optional.of(batches.createScheduled(batch, items));
    }

    /**
     * 按创建时间倒序游标分页列出当前用户批次。
     */
    public DeliveryBatchPageView list(UUID userId, Integer limit, String cursorRaw) {
        int pageSize = pageSize(limit);
        DeliveryBatchCursor cursor = cursorRaw == null ? null : DeliveryBatchCursor.decode(cursorRaw);
        List<DeliveryBatchSummary> rows = batches.listByUser(
            userId,
            cursor == null ? null : cursor.createdAt(),
            cursor == null ? null : cursor.id(),
            pageSize + 1);
        boolean hasMore = rows.size() > pageSize;
        List<DeliveryBatchSummary> visible = hasMore ? rows.subList(0, pageSize) : rows;
        List<DeliveryBatchView> items = visible.stream()
            .map(row -> toBatchView(row.batch(), row.itemCount()))
            .toList();
        String nextCursor = null;
        if (hasMore && !visible.isEmpty()) {
            DeliveryBatch last = visible.get(visible.size() - 1).batch();
            nextCursor = new DeliveryBatchCursor(last.createdAt(), last.id()).encode();
        }
        return new DeliveryBatchPageView(items, nextCursor);
    }

    /**
     * 读取当前用户单个批次详情；不存在或属于其他用户统一返回 404。
     */
    public DeliveryBatchDetailView detail(UUID userId, UUID batchId) {
        DeliveryBatch batch = batches.findOwned(batchId, userId)
            .orElseThrow(DeliveryBatchService::batchNotFound);
        return toDetail(batch);
    }

    /**
     * 取消当前用户批次；不可取消状态返回 409，已取消状态按幂等返回。
     */
    public DeliveryBatchDetailView cancel(UUID userId, UUID batchId) {
        Instant now = clock.instant();
        DeliveryBatchCancelOutcome outcome = batches.cancelOwned(batchId, userId, now);
        return switch (outcome.status()) {
            case NOT_FOUND -> throw batchNotFound();
            case NOT_CANCELLABLE -> throw batchNotCancellable();
            case CANCELLED, ALREADY_CANCELLED -> toDetail(outcome.batch());
        };
    }

    private DeliveryBatchDetailView toDetail(DeliveryBatch batch) {
        List<DeliveryBatchItem> items = batches.listItems(batch.id());
        List<DeliveryAttempt> attempts = batches.listAttempts(batch.id());
        return new DeliveryBatchDetailView(
            toBatchView(batch, items.size()),
            items.stream().map(DeliveryBatchService::toItemView).toList(),
            attempts.stream().map(DeliveryBatchService::toAttemptView).toList());
    }

    private List<DeliveryBatchItem> snapshotItems(
        UUID batchId, List<WindowEntryCandidate> candidates) {
        List<UUID> entryIds = candidates.stream()
            .map(candidate -> candidate.entry().id())
            .toList();
        Map<UUID, List<ArticleImage>> imagesByEntry = new HashMap<>(
            articleImages.findByEntryIds(entryIds));
        List<DeliveryBatchItem> items = new ArrayList<>(candidates.size());
        for (int ordinal = 0; ordinal < candidates.size(); ordinal++) {
            WindowEntryCandidate candidate = candidates.get(ordinal);
            DeliverySelectedContent selected = DeliverySelectedContent.from(candidate);
            List<DeliveryBatchItemImage> images = snapshotImages(
                batchId, candidate.entry().id(), selected.source(), imagesByEntry);
            items.add(new DeliveryBatchItem(
                batchId,
                candidate.entry().id(),
                ordinal,
                candidate.entry().title(),
                candidate.entry().author(),
                candidate.entry().sourceTitle(),
                candidate.entry().canonicalUrl(),
                candidate.entry().publishedAt(),
                selected.content(),
                selected.source(),
                images));
        }
        return items;
    }

    private static List<DeliveryBatchItemImage> snapshotImages(
        UUID batchId,
        UUID feedEntryId,
        DeliveryItemContentSource contentSource,
        Map<UUID, List<ArticleImage>> imagesByEntry) {
        if (contentSource != DeliveryItemContentSource.FULL_TEXT) {
            return List.of();
        }
        List<ArticleImage> sourceImages = imagesByEntry.get(feedEntryId);
        if (sourceImages == null || sourceImages.isEmpty()) {
            return List.of();
        }
        List<DeliveryBatchItemImage> images = new ArrayList<>(sourceImages.size());
        for (int index = 0; index < sourceImages.size(); index++) {
            ArticleImage image = sourceImages.get(index);
            images.add(new DeliveryBatchItemImage(
                batchId,
                feedEntryId,
                index,
                image.sourceUrl(),
                image.contentHash(),
                image.mediaType(),
                image.width(),
                image.height(),
                image.bytes()));
        }
        return List.copyOf(images);
    }

    private int pageSize(Integer limit) {
        int pageSize = limit == null ? properties.getBatchPageSizeDefault() : limit;
        if (pageSize < 1 || pageSize > properties.getBatchPageSizeMax()) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "INVALID_PAGE_SIZE",
                "Page size must be between 1 and "
                    + properties.getBatchPageSizeMax() + ".",
                false);
        }
        return pageSize;
    }

    private static UUID parseIdempotencyKey(String raw) {
        if (raw == null || raw.isBlank()) {
            throw invalidIdempotencyKey();
        }
        try {
            return UUID.fromString(raw.strip());
        } catch (IllegalArgumentException exception) {
            throw invalidIdempotencyKey();
        }
    }

    private Instant parseAt(String atRaw) {
        if (atRaw == null) {
            return clock.instant();
        }
        String trimmed = atRaw.strip();
        if (trimmed.isEmpty()) {
            throw invalidBatchTime();
        }
        try {
            return OffsetDateTime.parse(trimmed).toInstant();
        } catch (DateTimeParseException exception) {
            throw invalidBatchTime();
        }
    }

    private static DeliveryBatchView toBatchView(DeliveryBatch batch, int itemCount) {
        return new DeliveryBatchView(
            batch.id(),
            batch.triggerType().name(),
            batch.status().name(),
            batch.windowStart(),
            batch.windowEnd(),
            batch.timezone(),
            batch.planVersion(),
            batch.createdAt(),
            batch.buildStartedAt(),
            batch.readyAt(),
            batch.sentAt(),
            itemCount,
            batch.epubFilename(),
            batch.epubSha256() == null ? null : HexFormat.of().formatHex(batch.epubSha256()),
            batch.epubSizeBytes(),
            batch.epubGeneratorVersion(),
            batch.epubTemplateVersion(),
            batch.lastErrorCode(),
            batch.resentFromBatchId());
    }

    private static DeliveryBatchItemView toItemView(DeliveryBatchItem item) {
        String content = item.sanitizedContentSnapshot();
        return new DeliveryBatchItemView(
            item.feedEntryId(),
            item.ordinal(),
            item.titleSnapshot(),
            item.authorSnapshot(),
            item.sourceTitleSnapshot(),
            item.urlSnapshot(),
            item.publishedAtSnapshot(),
            item.contentSource().name(),
            content.codePointCount(0, content.length()));
    }

    private static DeliveryAttemptView toAttemptView(DeliveryAttempt attempt) {
        return new DeliveryAttemptView(
            attempt.id(),
            attempt.attemptNo(),
            attempt.status().name(),
            attempt.startedAt(),
            attempt.finishedAt(),
            attempt.smtpMessageId(),
            attempt.errorCode(),
            attempt.sanitizedDetail());
    }

    private static ApiException planNotFound() {
        return new ApiException(
            HttpStatus.NOT_FOUND,
            "DELIVERY_PLAN_NOT_FOUND",
            "Delivery plan was not configured.",
            false);
    }

    private static ApiException batchNotFound() {
        return new ApiException(
            HttpStatus.NOT_FOUND,
            "DELIVERY_BATCH_NOT_FOUND",
            "Delivery batch was not found.",
            false);
    }

    private static ApiException batchEmpty() {
        return new ApiException(
            HttpStatus.CONFLICT,
            "DELIVERY_BATCH_EMPTY",
            "Delivery window has no eligible entries.",
            false);
    }

    private static ApiException batchNotCancellable() {
        return new ApiException(
            HttpStatus.CONFLICT,
            "DELIVERY_BATCH_NOT_CANCELLABLE",
            "Delivery batch cannot be cancelled in its current state.",
            false);
    }

    private static ApiException invalidIdempotencyKey() {
        return new ApiException(
            HttpStatus.BAD_REQUEST,
            "INVALID_IDEMPOTENCY_KEY",
            "Idempotency-Key header must be a UUID.",
            false);
    }

    private static ApiException invalidBatchTime() {
        return new ApiException(
            HttpStatus.BAD_REQUEST,
            "INVALID_BATCH_TIME",
            "Batch time must be an ISO-8601 timestamp with offset.",
            false);
    }
}
