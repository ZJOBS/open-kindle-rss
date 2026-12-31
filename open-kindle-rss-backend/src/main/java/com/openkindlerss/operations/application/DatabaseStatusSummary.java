package com.openkindlerss.operations.application;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 数据库可达性与产品版本摘要。
 *
 * <p>仅包含是否成功读取数据库连接元数据、数据库产品名称与版本；不包含 JDBC URL、主机、端口、
 * 数据库名、用户名、密码或驱动私有属性。连接或元数据读取失败时降级为不可用。
 *
 * @param available      是否成功读取数据库连接元数据
 * @param productName    数据库产品名称；不可用时为空
 * @param productVersion 数据库产品版本；不可用时为空
 * @author zhangjie
 */
@Schema(description = "数据库可达性与产品版本摘要；不暴露连接串、用户名或密码")
public record DatabaseStatusSummary(
    @Schema(description = "是否成功读取数据库连接元数据") boolean available,
    @Schema(description = "数据库产品名称；不可用时为 null") String productName,
    @Schema(description = "数据库产品版本；不可用时为 null") String productVersion) {
}
