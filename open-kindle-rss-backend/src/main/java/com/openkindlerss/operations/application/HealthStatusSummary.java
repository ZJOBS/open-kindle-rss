package com.openkindlerss.operations.application;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 健康探针状态摘要。
 *
 * <p>仅包含 liveness 与 readiness 探针的状态码（如 {@code UP}/{@code DOWN}/
 * {@code OUT_OF_SERVICE}/{@code UNKNOWN}），不包含健康明细、组件细节、主机信息或异常消息。
 * 读取失败时两项均降级为 {@code UNKNOWN}。为避免诊断读取触发外部 SMTP 连接，不读取包含
 * 邮件健康检查的聚合健康。
 *
 * @param livenessStatus  liveness 探针状态码
 * @param readinessStatus readiness 探针状态码
 * @author zhangjie
 */
@Schema(description = "liveness 与 readiness 健康探针状态码摘要；不含健康明细")
public record HealthStatusSummary(
    @Schema(description = "liveness 探针状态码") String livenessStatus,
    @Schema(description = "readiness 探针状态码") String readinessStatus) {
}
