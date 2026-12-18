package com.openkindlerss.catalog.application;

import java.time.Instant;
import java.util.UUID;

/**
 * 对外暴露的共享 Feed 源信息（应用层 DTO）。
 *
 * <p>其他模块只能通过该应用层记录访问源信息，不能直接依赖 catalog.domain 枚举或实体。
 * 状态字段以字符串形式暴露，避免跨模块依赖领域枚举。
 *
 * @param id            源主键
 * @param feedUrl       规范化 Feed 地址
 * @param siteUrl       源站点主页，可空
 * @param title         源标题，可空
 * @param description   源描述，可空
 * @param language      源声明语言，可空
 * @param status        源状态名称（ACTIVE/DISABLED/INVALID）
 * @param pollStatus    轮询状态名称（IDLE/POLLING/RETRY_WAIT）
 * @param lastPolledAt  最近轮询时间，可空
 * @param nextPollAt    下次计划轮询时间，可空
 * @param failureCount  连续失败次数
 * @param lastErrorCode 最近失败错误码，可空
 * @param createdAt     创建时间（UTC）
 * @param updatedAt     最近更新时间（UTC）
 * @author zhangjie
 */
public record FeedSourceInfo(
    UUID id,
    String feedUrl,
    String siteUrl,
    String title,
    String description,
    String language,
    String status,
    String pollStatus,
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
        return "ACTIVE".equals(status);
    }
}
