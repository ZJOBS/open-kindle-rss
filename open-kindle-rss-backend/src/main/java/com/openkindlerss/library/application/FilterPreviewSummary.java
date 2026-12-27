package com.openkindlerss.library.application;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 过滤规则预览统计。
 *
 * @param evaluated 评估的条目数
 * @param excluded  被排除的条目数
 * @param included  未被排除的条目数
 * @author zhangjie
 */
@Schema(description = "过滤规则预览统计")
public record FilterPreviewSummary(
    @Schema(description = "评估的条目数") int evaluated,
    @Schema(description = "被排除的条目数") int excluded,
    @Schema(description = "未被排除的条目数") int included) {
}
