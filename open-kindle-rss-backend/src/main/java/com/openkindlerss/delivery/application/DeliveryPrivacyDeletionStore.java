package com.openkindlerss.delivery.application;

import java.util.UUID;

/**
 * 投递模块个人数据隐私删除持久化端口。
 *
 * <p>所有统计与删除严格按用户 ID 限定；共享来源/条目不在本端口处理范围内。
 *
 * @author zhangjie
 */
public interface DeliveryPrivacyDeletionStore {

    /**
     * 只读统计指定用户的投递相关个人数据，供隐私删除预检使用。
     */
    DeliveryPrivacyDeletionSummary summarize(UUID userId);

    /**
     * 在同一事务内锁定该用户的投递计划与全部批次后统计；用于执行隐私删除前检查是否存在
     * {@code BUILDING} 或 {@code SENDING} 批次并获取受控 artifact 相对位置。
     */
    DeliveryPrivacyDeletionSummary lockAndSummarize(UUID userId);

    /**
     * 按依赖顺序删除指定用户的投递计划、批次、条目快照、尝试记录、调度记录与积压释放审计，
     * 并在同一事务内解除其他用户批次指向该用户批次的重发审计关联（NO ACTION 外键）；返回
     * 实际解除的其他用户重发关联数量。不删除其他用户批次、共享 FeedSource/FeedEntry/正文或
     * 实例级安全门控审计。
     */
    int deleteAllForUser(UUID userId);
}
