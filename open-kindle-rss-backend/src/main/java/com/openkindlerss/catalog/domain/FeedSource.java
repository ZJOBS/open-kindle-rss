package com.openkindlerss.catalog.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * 共享 Feed 源的领域快照。
 *
 * <p>FeedSource 是目录实体，不承载任何单用户设置；用户关系由订阅模块维护。
 *
 * @param id            源主键
 * @param feedUrl       规范化后的 Feed 地址
 * @param siteUrl       源站点主页，可空
 * @param title         源标题，可空
 * @param description   源描述，可空
 * @param language      源声明语言，可空
 * @param status        源状态
 * @param pollStatus    轮询状态
 * @param lastPolledAt  最近轮询时间，可空
 * @param nextPollAt    下次计划轮询时间，可空
 * @param failureCount  连续失败次数
 * @param lastErrorCode 最近失败错误码，可空
 * @param createdAt     创建时间（UTC）
 * @param updatedAt     最近更新时间（UTC）
 * @author zhangjie
 */
public record FeedSource(
    UUID id,
    String feedUrl,
    String siteUrl,
    String title,
    String description,
    String language,
    FeedSourceStatus status,
    PollStatus pollStatus,
    Instant lastPolledAt,
    Instant nextPollAt,
    int failureCount,
    String lastErrorCode,
    Instant createdAt,
    Instant updatedAt) {

    /**
     * 源是否可被新订阅。
     */
    public boolean isSubscribable() {
        return status == FeedSourceStatus.ACTIVE;
    }
}
