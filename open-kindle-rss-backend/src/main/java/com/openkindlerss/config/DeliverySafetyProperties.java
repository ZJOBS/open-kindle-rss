package com.openkindlerss.config;

import jakarta.annotation.PostConstruct;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 自动投递安全门控与备份恢复检测配置，对应 {@code delivery.safety.*}。
 *
 * <p>标记文件位于应用持久卷本地目录，与数据库中的实例令牌比对；二者不一致或文件缺失时
 * 保守视为疑似备份恢复并暂停自动投递。标记文件只保存随机 UUID，不保存任何 secret。
 *
 * @author zhangjie
 */
@ConfigurationProperties(prefix = "delivery.safety")
public class DeliverySafetyProperties {

    /** 本地卷实例令牌标记文件路径；相对路径基于进程工作目录。 */
    private String instanceMarkerFile = "data/runtime/instance-token";

    @PostConstruct
    void validate() {
        if (instanceMarkerFile == null
            || instanceMarkerFile.isBlank()
            || instanceMarkerFile.length() > 1024
            || instanceMarkerFile.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(
                "delivery.safety.instance-marker-file must be a non-blank path up to 1024 chars");
        }
    }

    public String getInstanceMarkerFile() {
        return instanceMarkerFile;
    }

    public void setInstanceMarkerFile(String instanceMarkerFile) {
        this.instanceMarkerFile = instanceMarkerFile;
    }
}
