package com.openkindlerss.delivery.application;

import com.openkindlerss.config.DeliveryProperties;
import com.openkindlerss.delivery.domain.DeliveryBatch;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;

/**
 * 投递批次构建租约与状态转换应用服务。
 *
 * <p>阶段 5.2 提供 {@code PLANNED → BUILDING → READY/FAILED} 的条件更新原语：领取时通过
 * {@code FOR UPDATE SKIP LOCKED} 选择 {@code PLANNED} 或租约过期的 {@code BUILDING} 批次；
 * 续租、完成与失败都必须匹配当前 {@code lease_owner}。阶段 5.2 未实现 EPUB 生成器与自动调度，
 * 生产路径不会在未生成产物的情况下调用 {@link #complete}；阶段 5.3 将在生成并校验 EPUB 后调用。
 *
 * @author zhangjie
 */
@Service
public class DeliveryBatchBuildService {

    private final DeliveryBatchStore batches;
    private final DeliveryProperties properties;

    public DeliveryBatchBuildService(DeliveryBatchStore batches, DeliveryProperties properties) {
        this.batches = batches;
        this.properties = properties;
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
        if (artifactLocation == null || artifactLocation.isBlank()) {
            throw new IllegalArgumentException("artifactLocation must not be blank");
        }
        return batches.markReady(
            batchId, owner, now, epubFilename, epubSha256, artifactLocation);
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

    private static void validateOwner(String owner) {
        if (owner == null || owner.isBlank() || owner.length() > 128) {
            throw new IllegalArgumentException("lease owner must be non-blank and at most 128 chars");
        }
    }
}
