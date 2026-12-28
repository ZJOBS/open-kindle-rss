package com.openkindlerss.delivery.application;

import java.util.UUID;

/**
 * 可清理 EPUB artifact 的内部候选项。
 *
 * <p>仅用于受保护的清理流程：批次必须处于终态并超过保留期；存储位置只在服务端内部使用，
 * 不写入 API 响应或日志。
 *
 * @param batchId          投递批次主键
 * @param artifactLocation 受控存储中的相对路径
 * @author zhangjie
 */
public record ArtifactCleanupCandidate(UUID batchId, String artifactLocation) {

    public ArtifactCleanupCandidate {
        if (batchId == null) {
            throw new IllegalArgumentException("batchId must not be null");
        }
        if (artifactLocation == null || artifactLocation.isBlank()) {
            throw new IllegalArgumentException("artifactLocation must not be blank");
        }
    }

    @Override
    public String toString() {
        // 不输出内部存储路径。
        return "ArtifactCleanupCandidate[batchId=" + batchId + "]";
    }
}
