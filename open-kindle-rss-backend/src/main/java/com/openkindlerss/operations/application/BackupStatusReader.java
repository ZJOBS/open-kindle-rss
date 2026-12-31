package com.openkindlerss.operations.application;

/**
 * 最近备份时间与过期可见性只读端口。
 *
 * <p>仅读取外部备份流程写入的状态文件并返回脱敏摘要，不创建目录或文件、不修改任何状态，
 * 不将状态文件路径或文件内容暴露给调用方。
 *
 * @author zhangjie
 */
@FunctionalInterface
public interface BackupStatusReader {

    /**
     * 读取最近备份时间摘要；实现必须隔离文件系统与解析异常并返回不可用且过期的安全摘要。
     */
    BackupStatusSummary readStatus();
}
