package com.openkindlerss.operations.application;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/**
 * 最近备份时间与过期可见性摘要。
 *
 * <p>仅包含是否读取到有效备份时间记录、最近备份时间、距今秒数、配置的最大备份间隔与是否过期；
 * 不包含备份状态文件路径、备份文件名、备份内容或校验和。状态文件缺失、不可读、非普通文件、
 * 符号链接、格式非法或时间晚于当前时刻时 {@code available=false} 且视为过期，不伪造备份时间。
 *
 * @param available     是否读取到有效的最近备份时间记录
 * @param lastBackupAt  最近一次成功备份的 UTC 时间；无有效记录时为空
 * @param ageSeconds    距最近成功备份的秒数；无有效记录时为空
 * @param maxAgeSeconds 配置的允许最大备份间隔秒数
 * @param overdue       是否缺少有效备份记录或距最近备份超过最大间隔
 * @author zhangjie
 */
@Schema(description = "最近备份时间与过期可见性摘要；仅时间、秒数与标志，不暴露路径")
public record BackupStatusSummary(
    @Schema(description = "是否读取到有效的最近备份时间记录") boolean available,
    @Schema(description = "最近一次成功备份的 UTC 时间；无有效记录时为 null") Instant lastBackupAt,
    @Schema(description = "距最近成功备份的秒数；无有效记录时为 null") Long ageSeconds,
    @Schema(description = "允许的最大备份间隔秒数") long maxAgeSeconds,
    @Schema(description = "是否缺少有效备份记录或最近备份已超过最大间隔") boolean overdue) {
}
