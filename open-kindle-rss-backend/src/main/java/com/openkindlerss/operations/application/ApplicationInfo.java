package com.openkindlerss.operations.application;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 应用运行信息摘要。
 *
 * <p>仅包含应用名称、构建版本与 Java 运行时版本，不包含 JVM 参数、环境变量、连接串或任何凭据。
 *
 * @param name        应用名称
 * @param version     应用构建版本；无法读取时为 {@code unknown}
 * @param javaVersion Java 运行时版本
 * @author zhangjie
 */
@Schema(description = "应用名称、构建版本与 Java 运行时版本摘要")
public record ApplicationInfo(
    @Schema(description = "应用名称") String name,
    @Schema(description = "应用构建版本；无法读取时为 unknown") String version,
    @Schema(description = "Java 运行时版本") String javaVersion) {
}
