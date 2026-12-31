package com.openkindlerss.operations.application;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 数据库迁移状态摘要。
 *
 * <p>仅包含迁移信息是否可读、当前已应用版本、已应用数量、待应用数量与是否已是最新；不包含
 * 迁移脚本路径、SQL 内容、数据库连接信息或异常详情。迁移信息不可读时降级为不可用且不认为最新。
 *
 * @param available      是否成功读取迁移信息
 * @param currentVersion 当前已应用的最新迁移版本；无已应用迁移或不可用时为空
 * @param appliedCount   已应用迁移数量；不可用时为 0
 * @param pendingCount   待应用迁移数量；不可用时为 0
 * @param upToDate       迁移信息可读且待应用数量为 0
 * @author zhangjie
 */
@Schema(description = "数据库迁移状态摘要；不暴露脚本路径或连接信息")
public record MigrationStatusSummary(
    @Schema(description = "是否成功读取迁移信息") boolean available,
    @Schema(description = "当前已应用的最新迁移版本；无已应用迁移或不可用时为 null")
    String currentVersion,
    @Schema(description = "已应用迁移数量；不可用时为 0") int appliedCount,
    @Schema(description = "待应用迁移数量；不可用时为 0") int pendingCount,
    @Schema(description = "迁移信息可读且待应用迁移数量为 0 时为 true") boolean upToDate) {
}
