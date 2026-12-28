package com.openkindlerss.operations.application;

/**
 * 存储卷容量读取端口。
 *
 * @author zhangjie
 */
public interface StorageStatusReader {

    /**
     * 读取 artifact 目录与临时目录所在卷的容量摘要；不得暴露路径。
     */
    StorageStatusSummary readStatus();
}
