package com.openkindlerss.operations.application;

import java.time.Instant;
import java.util.UUID;

/**
 * 用户隐私删除审计记录。
 *
 * <p>仅保存被删除用户的内部 UUID、删除时间与各类别删除计数，不保存邮箱、姓名、正文、
 * 令牌、错误明细或 artifact 路径。
 *
 * @param id                      审计记录主键
 * @param userId                  被删除用户 UUID（匿名停用后的用户行）
 * @param deletedAt               删除完成时间（UTC）
 * @param loginTokens             删除的登录令牌数量
 * @param sessions                删除的会话数量
 * @param subscriptions           删除的订阅数量
 * @param feedGroups              删除的订阅分组数量
 * @param filterRules             删除的过滤规则数量
 * @param favorites               删除的收藏关系数量
 * @param deliveryPlans           删除的投递计划数量
 * @param deliveryBatches         删除的投递批次数量
 * @param deliveryBatchItems      删除的批次条目快照数量
 * @param deliveryAttempts        删除的投递尝试数量
 * @param deliveryScheduleRuns          删除的自动调度窗口处理记录数量
 * @param deliveryBacklogReleases       删除的积压人工释放审计数量
 * @param deliveryResendLinksUnlinked   解除的其他用户批次指向被删除用户批次的重发关联数量
 * @param artifactFiles                 删除的 EPUB artifact 文件数量
 * @author zhangjie
 */
public record PrivacyDeletionAuditRecord(
    UUID id,
    UUID userId,
    Instant deletedAt,
    int loginTokens,
    int sessions,
    int subscriptions,
    int feedGroups,
    int filterRules,
    int favorites,
    int deliveryPlans,
    int deliveryBatches,
    int deliveryBatchItems,
    int deliveryAttempts,
    int deliveryScheduleRuns,
    int deliveryBacklogReleases,
    int deliveryResendLinksUnlinked,
    int artifactFiles) {
}
