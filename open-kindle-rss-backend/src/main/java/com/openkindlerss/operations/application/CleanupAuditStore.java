package com.openkindlerss.operations.application;

import java.util.Optional;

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

    /**
     * 读取最近一次清理运行审计摘要；尚无记录时返回空。
     */
    Optional<CleanupRunSummary> findLatest();
}
