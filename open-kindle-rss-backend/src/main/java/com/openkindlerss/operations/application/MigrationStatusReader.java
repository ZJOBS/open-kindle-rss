package com.openkindlerss.operations.application;

/**
 * 数据库迁移状态读取端口。
 *
 * <p>实现不得返回迁移脚本路径、SQL 内容、数据库连接信息或异常消息；读取失败应返回不可用摘要。
 *
 * @author zhangjie
 */
@FunctionalInterface
public interface MigrationStatusReader {

    /**
     * 读取数据库迁移版本与待应用数量摘要。
     */
    MigrationStatusSummary readStatus();
}
