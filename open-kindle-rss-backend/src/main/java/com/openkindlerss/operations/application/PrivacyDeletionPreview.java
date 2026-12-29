package com.openkindlerss.operations.application;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/**
 * 当前登录用户隐私删除预检结果。
 *
 * <p>只读统计将删除的当前用户个人数据数量，不含邮箱、姓名、正文、令牌、路径或其他用户数据；
 * 共享 FeedSource、FeedEntry 与文章正文不在此列。
 *
 * @param observedAt               预检观测时间（UTC）
 * @param loginTokens              将删除的登录令牌数量
 * @param sessions                 将删除的浏览器会话数量（含当前会话）
 * @param subscriptions            将删除的个人订阅数量
 * @param feedGroups               将删除的个人订阅分组数量
 * @param filterRules              将删除的过滤规则数量
 * @param favorites                将删除的收藏关系数量
 * @param deliveryPlans            将删除的投递计划数量
 * @param deliveryBatches          将删除的投递批次数量
 * @param deliveryBatchItems       将删除的不可变批次条目快照数量
 * @param deliveryAttempts         将删除的投递尝试记录数量
 * @param deliveryScheduleRuns          将删除的自动调度窗口处理记录数量
 * @param deliveryBacklogReleases       将删除的跨窗口积压人工释放审计数量
 * @param deliveryResendLinksToUnlink   将解除的其他用户批次指向当前用户批次的重发关联数量
 * @param artifactFiles                 将删除的 EPUB artifact 文件数量
 * @author zhangjie
 */
@Schema(description = "当前登录用户隐私删除预检结果（仅计数，不含敏感值）")
public record PrivacyDeletionPreview(
    @Schema(description = "预检观测时间（UTC）", format = "date-time")
    Instant observedAt,
    @Schema(description = "将删除的登录令牌数量")
    int loginTokens,
    @Schema(description = "将删除的浏览器会话数量（含当前会话）")
    int sessions,
    @Schema(description = "将删除的个人订阅数量")
    int subscriptions,
    @Schema(description = "将删除的个人订阅分组数量")
    int feedGroups,
    @Schema(description = "将删除的过滤规则数量")
    int filterRules,
    @Schema(description = "将删除的收藏关系数量")
    int favorites,
    @Schema(description = "将删除的投递计划数量")
    int deliveryPlans,
    @Schema(description = "将删除的投递批次数量")
    int deliveryBatches,
    @Schema(description = "将删除的不可变批次条目快照数量")
    int deliveryBatchItems,
    @Schema(description = "将删除的投递尝试记录数量")
    int deliveryAttempts,
    @Schema(description = "将删除的自动调度窗口处理记录数量")
    int deliveryScheduleRuns,
    @Schema(description = "将删除的跨窗口积压人工释放审计数量")
    int deliveryBacklogReleases,
    @Schema(description = "将解除的其他用户批次指向当前用户批次的重发关联数量")
    int deliveryResendLinksToUnlink,
    @Schema(description = "将删除的 EPUB artifact 文件数量")
    int artifactFiles) {
}
