package com.openkindlerss.delivery.application;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.DeliveryProperties;
import com.openkindlerss.delivery.domain.DeliveryBatch;
import com.openkindlerss.delivery.domain.DeliveryBatchStatus;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 当前用户批次 EPUB 受保护下载服务。
 *
 * <p>下载前按当前会话用户 ID 校验批次归属；只有已写入完整 EPUB 元数据且状态不属于
 * {@code PLANNED}/{@code BUILDING} 的批次才允许下载。读取后重新校验大小与 SHA-256，缺失、
 * 不可读或内容被替换时返回 410 {@code DELIVERY_EPUB_UNAVAILABLE}，不泄露内部存储路径。
 * 本服务只读取 artifact，不调用邮件发送。
 *
 * @author zhangjie
 */
@Service
public class DeliveryBatchDownloadService {

    private final DeliveryBatchStore batches;
    private final EpubArtifactStore artifacts;
    private final DeliveryProperties properties;

    public DeliveryBatchDownloadService(
        DeliveryBatchStore batches,
        EpubArtifactStore artifacts,
        DeliveryProperties properties) {
        this.batches = batches;
        this.artifacts = artifacts;
        this.properties = properties;
    }

    /**
     * 读取当前用户可下载的 EPUB 字节；未知或他人批次统一 404。
     */
    public DeliveryEpubDownload download(UUID userId, UUID batchId) {
        DeliveryBatch batch = batches.findOwned(batchId, userId)
            .orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND,
                "DELIVERY_BATCH_NOT_FOUND",
                "Delivery batch not found.",
                false));
        if (!downloadable(batch)) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "DELIVERY_EPUB_NOT_READY",
                "EPUB is not ready for download.",
                true);
        }
        long maxBytes = properties.getMaxEpubBytes();
        Optional<byte[]> maybeBytes = artifacts.read(batch.artifactLocation(), maxBytes);
        if (maybeBytes.isEmpty()) {
            throw epubUnavailable();
        }
        byte[] bytes = maybeBytes.get();
        if (bytes.length != batch.epubSizeBytes()
            || batch.epubSha256() == null
            || !MessageDigest.isEqual(sha256(bytes), batch.epubSha256())) {
            throw epubUnavailable();
        }
        return new DeliveryEpubDownload(batch.epubFilename(), bytes);
    }

    private static boolean downloadable(DeliveryBatch batch) {
        if (batch.status() == DeliveryBatchStatus.PLANNED
            || batch.status() == DeliveryBatchStatus.BUILDING) {
            return false;
        }
        return batch.epubFilename() != null && !batch.epubFilename().isBlank()
            && batch.epubSha256() != null && batch.epubSha256().length == 32
            && batch.epubSizeBytes() != null && batch.epubSizeBytes() > 0
            && batch.epubGeneratorVersion() != null && !batch.epubGeneratorVersion().isBlank()
            && batch.epubTemplateVersion() != null && !batch.epubTemplateVersion().isBlank()
            && batch.artifactLocation() != null && !batch.artifactLocation().isBlank();
    }

    private static ApiException epubUnavailable() {
        return new ApiException(
            HttpStatus.GONE,
            "DELIVERY_EPUB_UNAVAILABLE",
            "EPUB artifact is unavailable.",
            false);
    }

    private static byte[] sha256(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}
