package com.openkindlerss.delivery.application;

import com.openkindlerss.config.DeliveryProperties;
import com.openkindlerss.delivery.domain.DeliveryBatch;
import com.openkindlerss.delivery.domain.DeliveryBatchItem;
import com.openkindlerss.epub.application.EpubArticle;
import com.openkindlerss.epub.application.EpubArtifact;
import com.openkindlerss.epub.application.EpubBook;
import com.openkindlerss.epub.application.EpubBuildException;
import com.openkindlerss.epub.application.EpubContentSource;
import com.openkindlerss.epub.application.EpubGenerator;
import com.openkindlerss.epub.application.EpubImage;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 投递批次构建租约与状态转换应用服务。
 *
 * <p>{@code claimNext} 通过 {@code FOR UPDATE SKIP LOCKED} 选择 {@code PLANNED} 或租约过期的
 * {@code BUILDING} 批次；续租、完成与失败都必须匹配当前 {@code lease_owner}。{@link #buildNext}
 * 在租约内读取不可变条目快照、调用 EPUB 3 生成器、续租、写入受控 artifact 目录并以条件更新记录
 * {@code READY}；生成、结构校验或存储失败时仅由租约持有者写入稳定错误码并转为 {@code FAILED}。
 * 完成前若租约丢失或批次被取消，不覆盖既有状态并清理本次写入的 artifact。本服务不发送邮件。
 *
 * @author zhangjie
 */
@Service
public class DeliveryBatchBuildService {

    private static final Logger log = LoggerFactory.getLogger(DeliveryBatchBuildService.class);

    private final DeliveryBatchStore batches;
    private final DeliveryProperties properties;
    private final EpubGenerator generator;
    private final EpubArtifactStore artifacts;

    public DeliveryBatchBuildService(
        DeliveryBatchStore batches,
        DeliveryProperties properties,
        EpubGenerator generator,
        EpubArtifactStore artifacts) {
        this.batches = batches;
        this.properties = properties;
        this.generator = generator;
        this.artifacts = artifacts;
    }

    /**
     * 领取下一个可构建批次并写入租约，租约时长取 {@code delivery.build-lease-duration}。
     *
     * @param owner 租约持有者标识（非空且不超过 128 字符）
     * @param now   当前时间（UTC）
     */
    public Optional<DeliveryBatch> claimNext(String owner, Instant now) {
        validateOwner(owner);
        if (now == null) {
            throw new IllegalArgumentException("now must not be null");
        }
        return batches.claimNextBuildable(owner, now, properties.getBuildLeaseDuration());
    }

    /**
     * 领取并构建下一个可构建批次；成功返回最新 {@code READY} 批次，生成/存储失败返回最新
     * {@code FAILED} 批次，没有可领取批次或争用中失去租约时返回空。
     */
    public Optional<DeliveryBatch> buildNext(String owner, Instant now) {
        validateOwner(owner);
        if (now == null) {
            throw new IllegalArgumentException("now must not be null");
        }
        Optional<DeliveryBatch> claimed = claimNext(owner, now);
        return claimed.flatMap(batch -> buildClaimed(batch, owner, now));
    }

    /**
     * 领取并同步构建指定归属批次（仅 {@code PLANNED}），供显式重发新建批次使用。
     * 成功返回最新 {@code READY}/{@code FAILED} 批次；批次不可领取或争用丢失时返回空。
     */
    public Optional<DeliveryBatch> buildOwnedNow(
        UUID batchId, UUID userId, String owner, Instant now) {
        validateOwner(owner);
        if (batchId == null || userId == null || now == null) {
            throw new IllegalArgumentException("batchId, userId and now must not be null");
        }
        Optional<DeliveryBatch> claimed = batches.claimOwnedBuildable(
            batchId, userId, owner, now, properties.getBuildLeaseDuration());
        if (claimed.isEmpty()) {
            return Optional.empty();
        }
        return buildClaimed(claimed.get(), owner, now);
    }

    private Optional<DeliveryBatch> buildClaimed(DeliveryBatch batch, String owner, Instant now) {
        String storedLocation = null;
        try {
            List<DeliveryBatchItem> items = batches.listItems(batch.id());
            if (items.isEmpty()) {
                throw new EpubBuildException(
                    "EPUB_EMPTY_BATCH", "Delivery batch has no snapshot items");
            }
            EpubArtifact artifact = generator.generate(toBook(batch, items));
            if (!renew(batch.id(), owner, now)) {
                return Optional.empty();
            }
            try {
                storedLocation = artifacts.store(batch.id(), artifact.bytes());
            } catch (IOException | RuntimeException exception) {
                return failBuild(batch, owner, now, "EPUB_STORAGE_FAILED", exception);
            }
            boolean completed = complete(
                batch.id(),
                owner,
                now,
                artifact.fileName(),
                artifact.sha256(),
                artifact.sizeBytes(),
                artifact.generatorVersion(),
                artifact.templateVersion(),
                storedLocation);
            if (!completed) {
                artifacts.delete(storedLocation);
                return Optional.empty();
            }
            // 状态已成功转为 READY，artifact 由批次记录接管，后续读取异常不得清理已登记产物。
            storedLocation = null;
            return batches.findOwned(batch.id(), batch.userId());
        } catch (EpubBuildException exception) {
            if (storedLocation != null) {
                artifacts.delete(storedLocation);
            }
            return failBuild(batch, owner, now, exception.errorCode(), exception);
        } catch (RuntimeException exception) {
            if (storedLocation != null) {
                artifacts.delete(storedLocation);
            }
            return failBuild(batch, owner, now, "EPUB_GENERATION_FAILED", exception);
        }
    }

    /**
     * 续租当前持有者的构建租约。
     */
    public boolean renew(UUID batchId, String owner, Instant now) {
        validateOwner(owner);
        if (batchId == null || now == null) {
            throw new IllegalArgumentException("batchId and now must not be null");
        }
        return batches.renewLease(
            batchId, owner, now, now.plus(properties.getBuildLeaseDuration()));
    }

    /**
     * 记录 EPUB 产物元数据并将批次转为 {@code READY}。
     */
    public boolean complete(
        UUID batchId,
        String owner,
        Instant now,
        String epubFilename,
        byte[] epubSha256,
        long epubSizeBytes,
        String epubGeneratorVersion,
        String epubTemplateVersion,
        String artifactLocation) {
        validateOwner(owner);
        if (batchId == null || now == null) {
            throw new IllegalArgumentException("batchId and now must not be null");
        }
        if (epubFilename == null || epubFilename.isBlank()) {
            throw new IllegalArgumentException("epubFilename must not be blank");
        }
        if (epubSha256 == null || epubSha256.length != 32) {
            throw new IllegalArgumentException("epubSha256 must be 32 bytes");
        }
        if (epubSizeBytes <= 0) {
            throw new IllegalArgumentException("epubSizeBytes must be positive");
        }
        if (epubGeneratorVersion == null || epubGeneratorVersion.isBlank()
            || epubGeneratorVersion.length() > 64) {
            throw new IllegalArgumentException("epubGeneratorVersion must be non-blank and <= 64");
        }
        if (epubTemplateVersion == null || epubTemplateVersion.isBlank()
            || epubTemplateVersion.length() > 64) {
            throw new IllegalArgumentException("epubTemplateVersion must be non-blank and <= 64");
        }
        if (artifactLocation == null || artifactLocation.isBlank()) {
            throw new IllegalArgumentException("artifactLocation must not be blank");
        }
        return batches.markReady(
            batchId,
            owner,
            now,
            epubFilename,
            epubSha256,
            epubSizeBytes,
            epubGeneratorVersion,
            epubTemplateVersion,
            artifactLocation);
    }

    /**
     * 记录失败错误码并将批次转为 {@code FAILED}。
     */
    public boolean fail(UUID batchId, String owner, Instant now, String errorCode) {
        validateOwner(owner);
        if (batchId == null || now == null) {
            throw new IllegalArgumentException("batchId and now must not be null");
        }
        if (errorCode == null
            || errorCode.isBlank()
            || errorCode.length() > 64
            || errorCode.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("errorCode must be a short stable code");
        }
        return batches.markFailed(batchId, owner, now, errorCode);
    }

    private Optional<DeliveryBatch> failBuild(
        DeliveryBatch batch, String owner, Instant now, String errorCode, Throwable cause) {
        log.warn(
            "Delivery batch EPUB build failed batchId={} errorCode={} type={}",
            batch.id(),
            errorCode,
            cause == null ? "none" : cause.getClass().getName());
        if (!fail(batch.id(), owner, now, errorCode)) {
            return Optional.empty();
        }
        return batches.findOwned(batch.id(), batch.userId());
    }

    private static EpubBook toBook(DeliveryBatch batch, List<DeliveryBatchItem> items) {
        List<EpubArticle> articles = new ArrayList<>(items.size());
        for (DeliveryBatchItem item : items) {
            EpubContentSource contentSource = switch (item.contentSource()) {
                case FULL_TEXT -> EpubContentSource.FULL_TEXT;
                case SUMMARY -> EpubContentSource.SUMMARY;
            };
            List<EpubImage> images = item.images().stream()
                .map(image -> new EpubImage(
                    image.sourceUrl(),
                    image.contentHash(),
                    image.mediaType(),
                    image.width(),
                    image.height(),
                    image.bytes()))
                .toList();
            articles.add(new EpubArticle(
                item.ordinal(),
                item.titleSnapshot(),
                item.authorSnapshot(),
                item.sourceTitleSnapshot(),
                item.urlSnapshot(),
                item.publishedAtSnapshot(),
                item.sanitizedContentSnapshot(),
                contentSource,
                images));
        }
        return new EpubBook(
            batch.id(),
            batch.createdAt(),
            batch.windowStart(),
            batch.windowEnd(),
            batch.timezone(),
            articles);
    }

    private static void validateOwner(String owner) {
        if (owner == null || owner.isBlank() || owner.length() > 128) {
            throw new IllegalArgumentException("lease owner must be non-blank and at most 128 chars");
        }
    }
}
