package com.openkindlerss.operations.application;

/**
 * 应用运行信息读取端口。
 *
 * <p>实现不得返回 JVM 参数、环境变量、连接配置或任何凭据；读取异常应返回安全降级摘要。
 *
 * @author zhangjie
 */
@FunctionalInterface
public interface ApplicationInfoProvider {

    /**
     * 读取应用名称、构建版本与 Java 运行时版本摘要。
     */
    ApplicationInfo readInfo();
}
