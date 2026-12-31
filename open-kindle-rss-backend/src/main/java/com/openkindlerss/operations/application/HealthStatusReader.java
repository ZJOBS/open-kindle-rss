package com.openkindlerss.operations.application;

/**
 * 健康状态码读取端口。
 *
 * <p>实现不得返回健康明细、组件细节或异常消息；读取失败应返回 {@code UNKNOWN} 安全降级摘要。
 *
 * @author zhangjie
 */
@FunctionalInterface
public interface HealthStatusReader {

    /**
     * 读取 liveness 与 readiness 探针状态码摘要。
     */
    HealthStatusSummary readStatus();
}
