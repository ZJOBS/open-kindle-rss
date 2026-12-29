package com.openkindlerss.operations.application;

/**
 * 用户隐私删除审计持久化端口。
 *
 * @author zhangjie
 */
public interface PrivacyDeletionAuditStore {

    /**
     * 追加一条不含敏感值的隐私删除审计记录；调用方须在同一事务内完成用户数据清理与账号匿名化。
     */
    void save(PrivacyDeletionAuditRecord record);
}
