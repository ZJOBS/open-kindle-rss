package com.openkindlerss.operations.adapter.health;

import com.openkindlerss.operations.application.HealthStatusReader;
import com.openkindlerss.operations.application.HealthStatusSummary;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.actuate.health.HealthComponent;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.stereotype.Component;

/**
 * 基于 Actuator {@link HealthEndpoint} 的健康状态码读取适配器。
 *
 * <p>仅提取 liveness 与 readiness 探针的状态码，不读取包含邮件健康检查的聚合健康，避免仅
 * 查看诊断摘要就触发外部 SMTP 连接；不返回健康明细、组件名称或异常消息。健康读取异常被隔离
 * 并降级为 {@code UNKNOWN}，日志仅记录异常类名。
 *
 * @author zhangjie
 */
@Component
public class ActuatorHealthStatusReader implements HealthStatusReader {

    private static final Logger log =
        LoggerFactory.getLogger(ActuatorHealthStatusReader.class);
    private static final String UNKNOWN = "UNKNOWN";

    private final ObjectProvider<HealthEndpoint> healthEndpointProvider;

    public ActuatorHealthStatusReader(ObjectProvider<HealthEndpoint> healthEndpointProvider) {
        this.healthEndpointProvider = healthEndpointProvider;
    }

    @Override
    public HealthStatusSummary readStatus() {
        try {
            HealthEndpoint endpoint = healthEndpointProvider.getIfAvailable();
            if (endpoint == null) {
                return unavailable();
            }
            return new HealthStatusSummary(
                statusCode(endpoint.healthForPath("liveness")),
                statusCode(endpoint.healthForPath("readiness")));
        } catch (RuntimeException exception) {
            log.warn(
                "Health status read failed errorType={}",
                exception.getClass().getName());
            return unavailable();
        }
    }

    private static String statusCode(HealthComponent component) {
        if (component == null || component.getStatus() == null
            || component.getStatus().getCode() == null
            || component.getStatus().getCode().isBlank()) {
            return UNKNOWN;
        }
        String code = component.getStatus().getCode().strip();
        return code.length() > 64 ? code.substring(0, 64) : code;
    }

    private static HealthStatusSummary unavailable() {
        return new HealthStatusSummary(UNKNOWN, UNKNOWN);
    }
}
