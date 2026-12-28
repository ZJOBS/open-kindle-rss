package com.openkindlerss.delivery.domain;

/**
 * 自动投递暂停原因，对应 {@code app.delivery_safety_state.pause_reason}。
 *
 * @author zhangjie
 */
public enum DeliverySafetyPauseReason {

    /** 首次安装/升级迁移后的默认安全暂停，需人工核查积压后恢复。 */
    INITIAL_SAFE_DEFAULT,
    /** 数据库与本地实例标记不一致或本地标记缺失，疑似备份恢复。 */
    BACKUP_RESTORE_SUSPECTED,
    /** 已认证用户显式暂停自动投递。 */
    MANUAL_PAUSE
}
