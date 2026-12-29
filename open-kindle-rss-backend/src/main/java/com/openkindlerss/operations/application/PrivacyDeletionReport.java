package com.openkindlerss.operations.application;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/**
 * 当前登录用户隐私删除执行结果。
 *
 * <p>返回删除时间、账号已匿名停用标志与各类别实际删除数量；不含邮箱、姓名、正文、令牌、
 * artifact 路径或其他用户数据。
 *
 * @param deletedAt               删除完成时间（UTC）
 * @param accountAnonymized       账号是否已匿名停用
 * @param loginTokens             删除的登录令牌数量
 * @param sessions                删除的浏览器会话数量
 * @param subscriptions           删除的个人订阅数量
 * @param feedGroups              删除的个人订阅分组数量
 * @param filterRules             删除的过滤规则数量
 * @param favorites               删除的收藏关系数量
 * @param deliveryPlans           删除的投递计划数量
 * @param deliveryBatches         删除的投递批次数量
 * @param deliveryBatchItems      删除的不可变批次条目快照数量
 * @param deliveryAttempts        删除的投递尝试记录数量
 * @param deliveryScheduleRuns          删除的自动调度窗口处理记录数量
 * @param deliveryBacklogReleases       删除的跨窗口积压人工释放审计数量
 * @param deliveryResendLinksUnlinked   解除的其他用户批次指向被删除用户批次的重发关联数量
 * @param artifactFiles                 删除的 EPUB artifact 文件数量
 * @author zhangjie
 */
@Schema(description = "当前登录用户隐私删除执行结果（仅计数，不含敏感值）")
public record PrivacyDeletionReport(
    @Schema(description = "删除完成时间（UTC）", format = "date-time")
    Instant deletedAt,
    @Schema(description = "账号是否已匿名停用；当前实现始终为 true")
    boolean accountAnonymized,
    @Schema(description = "删除的登录令牌数量")
    int loginTokens,
    @Schema(description = "删除的浏览器会话数量")
    int sessions,
    @Schema(description = "删除的个人订阅数量")
    int subscriptions,
    @Schema(description = "删除的个人订阅分组数量")
    int feedGroups,
    @Schema(description = "删除的过滤规则数量")
    int filterRules,
    @Schema(description = "删除的收藏关系数量")
    int favorites,
    @Schema(description = "删除的投递计划数量")
    int deliveryPlans,
    @Schema(description = "删除的投递批次数量")
    int deliveryBatches,
    @Schema(description = "删除的不可变批次条目快照数量")
    int deliveryBatchItems,
    @Schema(description = "删除的投递尝试记录数量")
    int deliveryAttempts,
    @Schema(description = "删除的自动调度窗口处理记录数量")
    int deliveryScheduleRuns,
    @Schema(description = "删除的跨窗口积压人工释放审计数量")
    int deliveryBacklogReleases,
    @Schema(description = "解除的其他用户批次指向被删除用户批次的重发关联数量")
    int deliveryResendLinksUnlinked,
    @Schema(description = "删除的 EPUB artifact 文件数量")
    int artifactFiles) {
}
