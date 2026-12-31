package com.openkindlerss.operations.application;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/**
 * 脱敏运维诊断摘要响应。
 *
 * <p>只读聚合应用构建版本、数据库产品版本、Flyway 迁移状态、健康状态码、Quartz 调度器状态与
 * 既有运维状态摘要；不包含邮箱、正文、令牌、敏感密钥、连接串、完整 URL、存储路径或异常详情，
 * 不公开 Actuator 明细端点，也不修改任何业务状态。各观测点读取失败时独立降级，不阻断其余摘要。
 *
 * @param observedAt  诊断摘要生成时间（UTC）
 * @param application 应用名称、构建版本与 Java 运行时版本
 * @param database    数据库可达性与产品版本摘要
 * @param migrations  数据库迁移版本、已应用/待应用数量与是否最新
 * @param health      liveness 与 readiness 探针状态码
 * @param status      既有运维状态与指标摘要；读取失败时为空
 * @author zhangjie
 */
@Schema(description = "脱敏运维诊断摘要；仅含版本、状态码、计数与布尔标志，不含邮箱、正文、令牌、凭据或路径")
public record OperationsDiagnostics(
    @Schema(description = "诊断摘要生成时间（UTC）") Instant observedAt,
    @Schema(description = "应用名称、构建版本与 Java 运行时版本摘要") ApplicationInfo application,
    @Schema(description = "数据库可达性与产品版本摘要；不暴露连接信息") DatabaseStatusSummary database,
    @Schema(description = "数据库迁移版本与是否最新摘要；不暴露脚本路径") MigrationStatusSummary migrations,
    @Schema(description = "liveness 与 readiness 探针状态码摘要") HealthStatusSummary health,
    @Schema(description = "既有运维状态与指标摘要；读取失败时为 null") OperationsStatus status) {
}
