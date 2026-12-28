package com.openkindlerss.mail.application;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * SMTP 配置存在性摘要。
 *
 * <p>只返回布尔标志，不包含 SMTP 主机、端口、用户名、密码或发件地址，也不发起真实连接。
 * 默认占位发件地址 {@code no-reply@example.invalid} 不视为已配置。
 *
 * @param smtpHostConfigured   是否已配置非空 SMTP 主机
 * @param fromAddressConfigured 是否已配置非默认占位发件地址
 * @param configured           主机与非默认发件地址是否均已配置
 * @author zhangjie
 */
@Schema(description = "SMTP 配置存在性摘要；仅布尔标志，不暴露主机、凭据、邮箱或真实连接状态")
public record MailConfigurationStatus(
    @Schema(description = "是否已配置非空 SMTP 主机") boolean smtpHostConfigured,
    @Schema(description = "是否已配置非默认占位发件地址") boolean fromAddressConfigured,
    @Schema(description = "主机与非默认发件地址是否均已配置") boolean configured) {
}
