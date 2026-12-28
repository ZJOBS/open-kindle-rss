package com.openkindlerss.operations.application;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * EPUB artifact 目录与临时目录所在卷容量摘要。
 *
 * <p>仅返回容量数值与可读标志，不返回目录路径。
 *
 * @param artifactVolume  受控 EPUB artifact 目录所在卷容量
 * @param temporaryVolume 系统临时目录所在卷容量
 * @author zhangjie
 */
@Schema(description = "EPUB artifact 目录与临时目录所在卷容量摘要；不暴露路径")
public record StorageStatusSummary(
    @Schema(description = "受控 EPUB artifact 目录所在卷容量") StorageVolumeStatus artifactVolume,
    @Schema(description = "系统临时目录所在卷容量") StorageVolumeStatus temporaryVolume) {
}
