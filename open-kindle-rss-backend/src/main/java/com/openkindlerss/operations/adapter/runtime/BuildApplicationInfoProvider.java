package com.openkindlerss.operations.adapter.runtime;

import com.openkindlerss.OpenKindleRssApplication;
import com.openkindlerss.operations.application.ApplicationInfo;
import com.openkindlerss.operations.application.ApplicationInfoProvider;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 基于 Spring Boot 构建信息与运行时的应用信息读取适配器。
 *
 * <p>应用名称取自 {@code spring.application.name}，构建版本优先取
 * {@code META-INF/build-info.properties} 生成的 {@link BuildProperties}，缺失时回退到
 * JAR manifest 的 {@code Implementation-Version}，仍不可读时标记为 {@code unknown}；
 * 不读取环境变量列表、JVM 参数或任何凭据。
 *
 * @author zhangjie
 */
@Component
public class BuildApplicationInfoProvider implements ApplicationInfoProvider {

    private static final Logger log =
        LoggerFactory.getLogger(BuildApplicationInfoProvider.class);
    private static final String UNKNOWN = "unknown";

    private final ObjectProvider<BuildProperties> buildPropertiesProvider;
    private final Environment environment;

    public BuildApplicationInfoProvider(
        ObjectProvider<BuildProperties> buildPropertiesProvider, Environment environment) {
        this.buildPropertiesProvider = buildPropertiesProvider;
        this.environment = environment;
    }

    @Override
    public ApplicationInfo readInfo() {
        String name = safeText(environment.getProperty("spring.application.name"));
        if (name == null) {
            name = UNKNOWN;
        }
        String version = readVersion();
        return new ApplicationInfo(name, version, Runtime.version().toString());
    }

    private String readVersion() {
        try {
            BuildProperties buildProperties = buildPropertiesProvider.getIfAvailable();
            if (buildProperties != null) {
                String version = safeText(buildProperties.getVersion());
                if (version != null) {
                    return version;
                }
            }
        } catch (RuntimeException exception) {
            log.warn(
                "Application build info read failed errorType={}",
                exception.getClass().getName());
        }
        Package applicationPackage = OpenKindleRssApplication.class.getPackage();
        if (applicationPackage != null) {
            String version = safeText(applicationPackage.getImplementationVersion());
            if (version != null) {
                return version;
            }
        }
        return UNKNOWN;
    }

    private static String safeText(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String stripped = value.strip();
        return stripped.length() > 128 ? stripped.substring(0, 128) : stripped;
    }
}
