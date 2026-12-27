package com.openkindlerss.common.web;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 统一 API 错误响应包络。
 *
 * @author zhangjie
 */
@Schema(description = "统一 API 错误响应包络")
public record ApiErrorResponse(
    @Schema(description = "错误详情") ApiError error) {
}
