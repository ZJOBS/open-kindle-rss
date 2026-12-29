package com.openkindlerss.delivery.application;

import java.util.UUID;

/**
 * 可清理旧临时文件的内部候选项。
 *
 * <p>仅用于受保护的清理流程：候选 ID 为不透明 UUID（由内部受控相对位置确定性派生，不回显路径）；
 * 真实相对位置只在服务端内部解析与删除，不写入 API 响应、审计或日志。
 *
 * @param candidateId      不透明候选 UUID
 * @param scope            临时文件所在受控位置：artifact 目录或实例标记文件目录
 * @param relativeLocation 受控位置内的相对路径（服务端内部使用）
 * @author zhangjie
 */
public record TempFileCleanupCandidate(UUID candidateId, Scope scope, String relativeLocation) {

    /**
     * 临时文件所属受控位置。
     */
    public enum Scope {
        /** EPUB artifact 目录下批次子目录内的写入临时文件。 */
        ARTIFACT,
        /** 自动投递安全实例标记文件同目录内的原子写入临时文件。 */
        INSTANCE_MARKER
    }

    public TempFileCleanupCandidate {
        if (candidateId == null) {
            throw new IllegalArgumentException("candidateId must not be null");
        }
        if (scope == null) {
            throw new IllegalArgumentException("scope must not be null");
        }
        if (relativeLocation == null || relativeLocation.isBlank()) {
            throw new IllegalArgumentException("relativeLocation must not be blank");
        }
    }

    @Override
    public String toString() {
        // 不输出内部相对路径。
        return "TempFileCleanupCandidate[candidateId=" + candidateId + ", scope=" + scope + "]";
    }
}
