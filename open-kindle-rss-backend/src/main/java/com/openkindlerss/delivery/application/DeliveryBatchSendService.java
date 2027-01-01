package com.openkindlerss.delivery.application;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.AppProperties;
import com.openkindlerss.config.DeliveryProperties;
import com.openkindlerss.delivery.domain.DeliveryAttempt;
import com.openkindlerss.delivery.domain.DeliveryAttemptStatus;
import com.openkindlerss.delivery.domain.DeliveryBatch;
import com.openkindlerss.delivery.domain.DeliveryBatchItem;
import com.openkindlerss.delivery.domain.DeliveryBatchItemImage;
import com.openkindlerss.delivery.domain.DeliveryBatchStatus;
import com.openkindlerss.delivery.domain.DeliveryBatchTriggerType;
import com.openkindlerss.delivery.domain.DeliveryPlan;
import com.openkindlerss.mail.application.MailAttachment;
import com.openkindlerss.mail.application.MailDeliveryException;
import com.openkindlerss.mail.application.MailMessage;
import com.openkindlerss.mail.application.MailSender;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 手动 SMTP 发送与显式重发应用服务。
 *
 * <p>仅 {@code READY} 批次可在原批次上直接发送：事务内登记 {@code SENDING} 尝试、将批次条件转为
 * {@code SENDING} 并取得发送租约，事务外校验 EPUB 大小/SHA-256 后调用 {@link MailSender}，
 * 再以条件更新回写 {@code ACCEPTED}/{@code REJECTED}/{@code UNKNOWN} 与批次
 * {@code SENT}/{@code FAILED}/{@code UNCERTAIN}。SMTP 接受只表示服务器接收，不代表 Kindle 已阅读。
 * {@code SENT}/{@code FAILED}/{@code UNCERTAIN} 批次禁止隐式重发，必须显式确认并克隆原不可变快照
 * 创建带 {@code resentFromBatchId} 的新批次；租约过期的 {@code SENDING} 批次保守转为
 * {@code UNCERTAIN}，绝不自动盲目重发。日志、错误与响应不输出完整收件邮箱、邮件正文、附件字节或
 * SMTP secret。
 *
 * @author zhangjie
 */
@Service
public class DeliveryBatchSendService {

    private static final Logger log = LoggerFactory.getLogger(DeliveryBatchSendService.class);

    private static final String EPUB_MEDIA_TYPE = "application/epub+zip";
    private static final String CODE_DELIVERY_EPUB_UNAVAILABLE = "DELIVERY_EPUB_UNAVAILABLE";
    private static final String CODE_SMTP_RESULT_UNKNOWN = "SMTP_RESULT_UNKNOWN";
    private static final String CODE_MAIL_NOT_CONFIGURED = "MAIL_NOT_CONFIGURED";
    private static final String CODE_MAIL_SEND_REJECTED = "MAIL_SEND_REJECTED";
    private static final String CODE_MAIL_SEND_FAILED = "MAIL_SEND_FAILED";
    private static final String CODE_MAIL_SEND_UNCERTAIN = "MAIL_SEND_UNCERTAIN";

    private final DeliveryBatchStore batches;
    private final DeliveryPlanStore plans;
    private final DeliveryBatchService batchService;
    private final DeliveryBatchBuildService buildService;
    private final EpubArtifactStore artifacts;
    private final DeliveryProperties deliveryProperties;
    private final AppProperties appProperties;
    private final MailSender mailSender;
    private final Clock clock;

    public DeliveryBatchSendService(
        DeliveryBatchStore batches,
        DeliveryPlanStore plans,
        DeliveryBatchService batchService,
        DeliveryBatchBuildService buildService,
        EpubArtifactStore artifacts,
        DeliveryProperties deliveryProperties,
        AppProperties appProperties,
        MailSender mailSender,
        Clock clock) {
        this.batches = batches;
        this.plans = plans;
        this.batchService = batchService;
        this.buildService = buildService;
        this.artifacts = artifacts;
        this.deliveryProperties = deliveryProperties;
        this.appProperties = appProperties;
        this.mailSender = mailSender;
        this.clock = clock;
    }

    /**
     * 发送当前用户批次，或在显式确认后创建审计关联的新批次重发。
     *
     * @param userId        当前会话用户
     * @param batchId       目标批次（重发时为来源批次）
     * @param confirmResend 是否明确确认重发会产生重复书籍
     */
    public DeliveryBatchSendResult send(UUID userId, UUID batchId, boolean confirmResend) {
        Instant now = clock.instant();
        DeliveryBatch batch = batches.findOwned(batchId, userId)
            .orElseThrow(DeliveryBatchSendService::batchNotFound);
        if (isResendableFinal(batch.status())) {
            if (!confirmResend) {
                throw resendConfirmationRequired();
            }
            return resend(userId, batch, now);
        }
        if (batch.status() == DeliveryBatchStatus.SENDING) {
            DeliveryBatchSendReconcileOutcome outcome =
                batches.reconcileStaleSending(batchId, userId, now);
            switch (outcome.status()) {
                case NOT_FOUND -> throw batchNotFound();
                case STILL_ACTIVE -> throw sendInProgress();
                case RECONCILED -> throw sendUncertain();
                case NOT_SENDING -> throw notSendable();
            }
        }
        if (batch.status() != DeliveryBatchStatus.READY) {
            throw notSendable();
        }
        return sendReady(userId, batchId);
    }

    private DeliveryBatchSendResult resend(UUID userId, DeliveryBatch original, Instant now) {
        // 重发前先确认投递计划仍存在，避免缺失收件地址时遗留孤立 PLANNED 批次。
        plans.findByUserId(userId)
            .orElseThrow(DeliveryBatchSendService::planNotFound);
        List<DeliveryBatchItem> originalItems = batches.listItems(original.id());
        UUID newBatchId = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();
        DeliveryBatch newBatch = new DeliveryBatch(
            newBatchId,
            userId,
            DeliveryBatchTriggerType.MANUAL,
            requestId,
            original.windowStart(),
            original.windowEnd(),
            original.timezone(),
            original.planVersion(),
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
            original.id());
        List<DeliveryBatchItem> clonedItems = new ArrayList<>(originalItems.size());
        for (DeliveryBatchItem item : originalItems) {
            List<DeliveryBatchItemImage> clonedImages = item.images().stream()
                .map(image -> new DeliveryBatchItemImage(
                    newBatchId,
                    item.feedEntryId(),
                    image.ordinal(),
                    image.sourceUrl(),
                    image.contentHash(),
                    image.mediaType(),
                    image.width(),
                    image.height(),
                    image.bytes()))
                .toList();
            clonedItems.add(new DeliveryBatchItem(
                newBatchId,
                item.feedEntryId(),
                item.ordinal(),
                item.titleSnapshot(),
                item.authorSnapshot(),
                item.sourceTitleSnapshot(),
                item.urlSnapshot(),
                item.publishedAtSnapshot(),
                item.sanitizedContentSnapshot(),
                item.contentSource(),
                clonedImages));
        }
        DeliveryBatchCreateOutcome created = batches.createManual(newBatch, clonedItems);
        UUID createdId = created.batch().id();
        String buildOwner = "resend-build-" + createdId;
        Optional<DeliveryBatch> built = buildService.buildOwnedNow(
            createdId, userId, buildOwner, now);
        DeliveryBatch afterBuild = built
            .or(() -> batches.findOwned(createdId, userId))
            .orElseThrow(DeliveryBatchSendService::batchNotFound);
        if (afterBuild.status() != DeliveryBatchStatus.READY) {
            return batchResult(userId, createdId, true);
        }
        return sendReady(userId, createdId, true);
    }

    private DeliveryBatchSendResult sendReady(UUID userId, UUID batchId) {
        return sendReady(userId, batchId, false);
    }

    private DeliveryBatchSendResult sendReady(UUID userId, UUID batchId, boolean created) {
        DeliveryPlan plan = plans.findByUserId(userId)
            .orElseThrow(DeliveryBatchSendService::planNotFound);
        byte[] recipientHash = sha256(plan.kindleEmail().getBytes(StandardCharsets.UTF_8));
        Instant now = clock.instant();
        String owner = "send-" + UUID.randomUUID();
        Optional<DeliveryBatchSendClaim> maybeClaim = batches.claimReadyForSend(
            batchId,
            userId,
            owner,
            now,
            deliveryProperties.getSendLeaseDuration(),
            recipientHash);
        if (maybeClaim.isEmpty()) {
            DeliveryBatch current = batches.findOwned(batchId, userId)
                .orElseThrow(DeliveryBatchSendService::batchNotFound);
            if (current.status() == DeliveryBatchStatus.SENDING) {
                throw sendInProgress();
            }
            if (isResendableFinal(current.status())) {
                throw resendConfirmationRequired();
            }
            throw notSendable();
        }
        DeliveryBatchSendClaim claim = maybeClaim.get();
        DeliveryBatch batch = claim.batch();
        DeliveryAttempt attempt = claim.attempt();
        byte[] epubBytes = loadVerifiedArtifact(batch);
        if (epubBytes == null) {
            finish(
                batch,
                attempt,
                owner,
                DeliveryAttemptStatus.REJECTED,
                null,
                CODE_DELIVERY_EPUB_UNAVAILABLE,
                "EPUB artifact is missing or failed size/SHA-256 verification.");
            return batchResult(userId, batchId, created);
        }
        MailMessage message;
        try {
            int itemCount = batches.listItems(batch.id()).size();
            message = buildMessage(plan, batch, itemCount, epubBytes);
        } catch (IllegalArgumentException exception) {
            finish(
                batch,
                attempt,
                owner,
                DeliveryAttemptStatus.REJECTED,
                null,
                CODE_DELIVERY_EPUB_UNAVAILABLE,
                "EPUB attachment metadata is invalid.");
            return batchResult(userId, batchId, created);
        }
        try {
            mailSender.send(message);
            finish(
                batch,
                attempt,
                owner,
                DeliveryAttemptStatus.ACCEPTED,
                message.smtpMessageId(),
                null,
                null);
        } catch (MailDeliveryException exception) {
            String code = exception.getCode();
            if (CODE_MAIL_NOT_CONFIGURED.equals(code)
                || CODE_MAIL_SEND_REJECTED.equals(code)
                || CODE_MAIL_SEND_FAILED.equals(code)) {
                finish(
                    batch,
                    attempt,
                    owner,
                    DeliveryAttemptStatus.REJECTED,
                    null,
                    code,
                    rejectedDetail(code));
            } else if (CODE_MAIL_SEND_UNCERTAIN.equals(code)) {
                finish(
                    batch,
                    attempt,
                    owner,
                    DeliveryAttemptStatus.UNKNOWN,
                    null,
                    CODE_MAIL_SEND_UNCERTAIN,
                    uncertainDetail(CODE_MAIL_SEND_UNCERTAIN));
            } else {
                finish(
                    batch,
                    attempt,
                    owner,
                    DeliveryAttemptStatus.UNKNOWN,
                    null,
                    CODE_SMTP_RESULT_UNKNOWN,
                    uncertainDetail(CODE_SMTP_RESULT_UNKNOWN));
            }
        } catch (RuntimeException exception) {
            // 发送调用抛出非预期运行时异常时无法确认 SMTP 是否已接收，保守按结果不确定处理。
            finish(
                batch,
                attempt,
                owner,
                DeliveryAttemptStatus.UNKNOWN,
                null,
                CODE_SMTP_RESULT_UNKNOWN,
                uncertainDetail(CODE_SMTP_RESULT_UNKNOWN));
        }
        return batchResult(userId, batchId, created);
    }

    private MailMessage buildMessage(
        DeliveryPlan plan, DeliveryBatch batch, int itemCount, byte[] epubBytes) {
        // 窗口结束时刻在计划时区的本地日期视为本次投递日（半开窗口的右端点为日边界）。
        String localDate = DateTimeFormatter.ISO_LOCAL_DATE.format(
            batch.windowEnd().atZone(ZoneId.of(batch.timezone())).toLocalDate());
        String subject = "Open Kindle RSS delivery " + localDate
            + " (" + itemCount + (itemCount == 1 ? " item)" : " items)");
        String body = "Open Kindle RSS delivery for " + localDate + "\n\n"
            + "Batch: " + batch.id() + "\n"
            + "Items: " + itemCount + "\n"
            + "Timezone: " + batch.timezone() + "\n\n"
            + "The EPUB is attached. If you did not expect this delivery, "
            + "review your Open Kindle RSS delivery settings.\n";
        MailAttachment attachment = new MailAttachment(
            batch.epubFilename(), EPUB_MEDIA_TYPE, epubBytes);
        return new MailMessage(
            appProperties.getMailFromAddress(),
            plan.kindleEmail(),
            subject,
            body,
            attachment);
    }

    private byte[] loadVerifiedArtifact(DeliveryBatch batch) {
        if (batch.epubFilename() == null || batch.epubFilename().isBlank()
            || batch.epubSha256() == null || batch.epubSha256().length != 32
            || batch.epubSizeBytes() == null || batch.epubSizeBytes() <= 0
            || batch.artifactLocation() == null || batch.artifactLocation().isBlank()) {
            return null;
        }
        byte[] expectedHash = batch.epubSha256();
        Optional<byte[]> maybeBytes = artifacts.read(
            batch.artifactLocation(), deliveryProperties.getMaxEpubBytes());
        if (maybeBytes.isEmpty()) {
            return null;
        }
        byte[] bytes = maybeBytes.get();
        if (bytes.length != batch.epubSizeBytes()
            || !MessageDigest.isEqual(sha256(bytes), expectedHash)) {
            return null;
        }
        return bytes;
    }

    private void finish(
        DeliveryBatch batch,
        DeliveryAttempt attempt,
        String owner,
        DeliveryAttemptStatus resultStatus,
        String smtpMessageId,
        String errorCode,
        String sanitizedDetail) {
        String safeMessageId = sanitizeMessageId(smtpMessageId);
        boolean updated = batches.finishSend(
            batch.id(),
            attempt.id(),
            owner,
            clock.instant(),
            resultStatus,
            safeMessageId,
            errorCode,
            sanitizedDetail);
        if (!updated) {
            log.warn(
                "Delivery send result could not be recorded batchId={} attemptId={} result={} errorCode={}",
                batch.id(),
                attempt.id(),
                resultStatus,
                errorCode);
            return;
        }
        log.info(
            "Delivery send finished batchId={} attemptId={} result={} errorCode={}",
            batch.id(),
            attempt.id(),
            resultStatus,
            errorCode);
    }

    private DeliveryBatchSendResult batchResult(UUID userId, UUID batchId, boolean created) {
        return new DeliveryBatchSendResult(batchService.detail(userId, batchId), created);
    }

    private static String sanitizeMessageId(String messageId) {
        if (messageId == null) {
            return null;
        }
        String trimmed = messageId.strip();
        if (trimmed.isEmpty()
            || trimmed.length() > 998
            || trimmed.chars().anyMatch(Character::isISOControl)) {
            return null;
        }
        return trimmed;
    }

    private static String rejectedDetail(String code) {
        return switch (code) {
            case CODE_MAIL_NOT_CONFIGURED -> "SMTP sender is not configured.";
            case CODE_MAIL_SEND_REJECTED ->
                "SMTP server rejected the message or authentication failed.";
            default -> "Message could not be prepared or SMTP connection was not established.";
        };
    }

    private static String uncertainDetail(String code) {
        return CODE_MAIL_SEND_UNCERTAIN.equals(code)
            ? "SMTP result is unknown after a timeout or connection interruption."
            : "SMTP result is unknown; verify the mailbox before explicitly resending.";
    }

    private static boolean isResendableFinal(DeliveryBatchStatus status) {
        return status == DeliveryBatchStatus.SENT
            || status == DeliveryBatchStatus.FAILED
            || status == DeliveryBatchStatus.UNCERTAIN;
    }

    private static byte[] sha256(byte[] value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    private static ApiException batchNotFound() {
        return new ApiException(
            HttpStatus.NOT_FOUND,
            "DELIVERY_BATCH_NOT_FOUND",
            "Delivery batch not found.",
            false);
    }

    private static ApiException planNotFound() {
        return new ApiException(
            HttpStatus.NOT_FOUND,
            "DELIVERY_PLAN_NOT_FOUND",
            "Delivery plan was not configured.",
            false);
    }

    private static ApiException notSendable() {
        return new ApiException(
            HttpStatus.CONFLICT,
            "DELIVERY_BATCH_NOT_SENDABLE",
            "Delivery batch is not ready to send in its current state.",
            false);
    }

    private static ApiException sendInProgress() {
        return new ApiException(
            HttpStatus.CONFLICT,
            "DELIVERY_BATCH_SEND_IN_PROGRESS",
            "Delivery batch is already being sent.",
            true);
    }

    private static ApiException sendUncertain() {
        return new ApiException(
            HttpStatus.CONFLICT,
            "DELIVERY_BATCH_SEND_UNCERTAIN",
            "Previous send result is unknown; confirm an explicit resend after checking the mailbox.",
            false);
    }

    private static ApiException resendConfirmationRequired() {
        return new ApiException(
            HttpStatus.CONFLICT,
            "DELIVERY_BATCH_RESEND_CONFIRMATION_REQUIRED",
            "Explicit resend confirmation is required because this may create a duplicate book.",
            false);
    }
}
