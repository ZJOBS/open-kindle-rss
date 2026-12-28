package com.openkindlerss.operations.application;

/**
 * 清理运行审计持久化端口。
 *
 * @author zhangjie
 */
public interface CleanupAuditStore {

    /**
     * 持久化一次清理 dry-run 或执行运行的审计记录。
     */
    void save(CleanupAuditRecord record);
}
