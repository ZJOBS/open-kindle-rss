package com.openkindlerss.identity.adapter.persistence;

import com.openkindlerss.identity.domain.LoginTokenDeliveryStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

import lombok.Getter;
import lombok.Setter;

/**
 * 一次性 magic link 登录令牌实体，映射 {@code app.login_token} 表。
 *
 * <p>只保存原始 token 的 SHA-256 哈希，不保存原始 token；原始 token 仅出现在发送给用户的邮件链接中。
 * 过期、消费与投递状态由应用服务维护，并在数据库中保留审计记录。
 *
 * @author zhangjie
 */
@Getter
@Setter
@Entity
@Table(name = "login_token", schema = "app")
public class LoginToken {

    /**
     * 登录令牌主键（UUID）。
     */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /**
     * 所属用户 ID，外键引用 {@code app.app_user(id)}。
     */
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    /**
     * 原始登录 token 的 SHA-256 哈希，唯一；不保存明文 token。
     */
    @Column(name = "token_hash", nullable = false)
    private byte[] tokenHash;

    /**
     * 登录令牌过期时间（UTC timestamptz）。
     */
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    /**
     * 登录令牌消费时间（UTC timestamptz）；为空表示尚未使用，写入后不可再次使用。
     */
    @Column(name = "consumed_at")
    private Instant consumedAt;

    /**
     * 登录令牌创建时间（UTC timestamptz）。
     */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /**
     * 发起登录请求的客户端 IP 的 SHA-256 哈希，可空；不保存原始 IP。
     */
    @Column(name = "request_ip_hash")
    private byte[] requestIpHash;

    /**
     * 邮件投递状态：PENDING 待发送、SENDING 发送中、ACCEPTED 已接受、FAILED 失败、UNCERTAIN 结果不确定。
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "delivery_status", nullable = false, length = 32)
    private LoginTokenDeliveryStatus deliveryStatus;
}
