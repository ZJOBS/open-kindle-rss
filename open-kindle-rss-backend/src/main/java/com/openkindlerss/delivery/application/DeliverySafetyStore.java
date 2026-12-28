package com.openkindlerss.delivery.application;

import com.openkindlerss.delivery.domain.DeliverySafetyEvent;
import com.openkindlerss.delivery.domain.DeliverySafetyPauseReason;
import com.openkindlerss.delivery.domain.DeliverySafetyState;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * 自动投递安全门控、恢复审计与实例运行标记持久化端口。
 *
 * <p>安全状态单例行由迁移插入；状态转换必须在事务内先 {@link #lockState()} 行锁再条件更新，
 * 并追加审计事件。实例令牌用于启动时与本地卷标记文件比对以发现疑似备份恢复。
 *
 * @author zhangjie
 */
public interface DeliverySafetyStore {

    /**
     * 读取当前安全门控状态。
     */
    DeliverySafetyState findState();

    /**
     * 锁定并读取安全门控单例行，供状态转换与审计在同一事务内串行执行。
     */
    DeliverySafetyState lockState();

    /**
     * 更新为暂停状态并记录当前暂停原因与时间。
     */
    void updatePaused(DeliverySafetyPauseReason reason, Instant pausedAt, Instant updatedAt);

    /**
     * 更新为恢复状态并记录恢复时间与操作者，清空当前暂停原因与暂停时间。
     */
    void updateResumed(Instant resumedAt, UUID actorUserId, Instant updatedAt);

    /**
     * 追加一条安全门控审计事件。
     */
    void insertEvent(DeliverySafetyEvent event);

    /**
     * 读取数据库侧实例令牌；尚未初始化时返回空。
     */
    Optional<UUID> findInstanceToken();

    /**
     * 写入或替换数据库侧实例令牌。
     */
    void saveInstanceToken(UUID token, Instant updatedAt);
}
