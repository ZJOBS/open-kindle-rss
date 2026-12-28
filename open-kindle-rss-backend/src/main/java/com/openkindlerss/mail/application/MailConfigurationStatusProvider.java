package com.openkindlerss.mail.application;

/**
 * SMTP 配置存在性读取端口。
 *
 * <p>供运维状态摘要展示配置是否就绪，实现不得返回主机、用户名、密码或发件地址等实际配置值，
 * 也不得发起网络连接或发送邮件。
 *
 * @author zhangjie
 */
public interface MailConfigurationStatusProvider {

    /**
     * 读取当前 SMTP 配置存在性摘要。
     */
    MailConfigurationStatus status();
}
