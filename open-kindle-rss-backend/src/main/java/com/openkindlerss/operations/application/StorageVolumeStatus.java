package com.openkindlerss.operations.application;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 单个存储卷容量摘要。
 *
 * <p>不包含目录路径、卷名称或设备信息；容量查询失败时 {@code available=false} 且容量为 0。
 * 可用容量由操作系统可写权限与配额共同决定，是平台报告值而非额外统计。
 *
 * @param available    容量信息是否可读取
 * @param usableBytes  当前可用字节数
 * @param totalBytes   卷总字节数
 * @author zhangjie
 */
@Schema(description = "存储卷容量摘要；仅可用/总字节数，不暴露路径或设备名")
public record StorageVolumeStatus(
    @Schema(description = "容量信息是否可读取") boolean available,
    @Schema(description = "当前可用字节数") long usableBytes,
    @Schema(description = "卷总字节数") long totalBytes) {
}
