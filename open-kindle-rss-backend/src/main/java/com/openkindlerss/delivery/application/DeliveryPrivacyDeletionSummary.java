package com.openkindlerss.delivery.application;

import java.util.List;

/**
 * 指定用户投递相关个人数据的隐私删除预检/执行摘要。
 *
 * <p>仅包含内部计数、受控 artifact 相对位置与是否存在进行中批次标志，不包含收件邮箱、
 * 文章内容或绝对存储路径；仅用于跨模块隐私删除编排，不直接作为 HTTP 响应返回。
 *
 * @param plans             投递计划数量（0 或 1）
 * @param batches           投递批次数量
 * @param batchItems        不可变批次条目快照数量
 * @param attempts          投递尝试记录数量
 * @param scheduleRuns         自动调度窗口处理记录数量
 * @param backlogReleases      跨窗口积压人工释放审计数量
 * @param resendLinksUnlinked  其他用户批次指向该用户批次、需要解除的重发关联数量
 * @param artifactLocations    待删除的受控 artifact 相对位置列表
 * @param inProgressBatch      是否存在构建中或发送中的批次
 * @author zhangjie
 */
public record DeliveryPrivacyDeletionSummary(
    int plans,
    int batches,
    int batchItems,
    int attempts,
    int scheduleRuns,
    int backlogReleases,
    int resendLinksUnlinked,
    List<String> artifactLocations,
    boolean inProgressBatch) {

    public DeliveryPrivacyDeletionSummary {
        artifactLocations = artifactLocations == null ? List.of() : List.copyOf(artifactLocations);
    }

    /**
     * 待删除 artifact 文件数量。
     */
    public int artifactCount() {
        return artifactLocations.size();
    }
}
