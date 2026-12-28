package com.openkindlerss.delivery.domain;

/**
 * 自动投递安全门控审计事件类型，对应 {@code app.delivery_safety_event.event_type}。
 *
 * @author zhangjie
 */
public enum DeliverySafetyEventType {

    /** 首次迁移写入的默认安全暂停。 */
    INITIAL_PAUSED,
    /** 检测到疑似备份恢复后自动暂停。 */
    BACKUP_RESTORE_DETECTED,
    /** 已认证用户显式暂停。 */
    MANUAL_PAUSE,
    /** 已认证用户确认核查积压后恢复自动投递。 */
    MANUAL_RESUME
}
