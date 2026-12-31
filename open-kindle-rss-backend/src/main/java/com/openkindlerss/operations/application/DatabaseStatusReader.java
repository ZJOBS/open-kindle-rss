package com.openkindlerss.operations.application;

/**
 * 数据库可达性与产品版本读取端口。
 *
 * <p>实现不得返回 JDBC URL、用户名、密码、主机名或异常消息；读取失败应返回不可用摘要。
 *
 * @author zhangjie
 */
@FunctionalInterface
public interface DatabaseStatusReader {

    /**
     * 读取数据库可达性与产品版本摘要。
     */
    DatabaseStatusSummary readStatus();
}
