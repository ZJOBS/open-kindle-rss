package com.openkindlerss.identity.adapter.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

import lombok.Getter;
import lombok.Setter;

/**
 * 用户登录会话实体，映射 {@code app.user_session} 表。
 *
 * <p>只保存会话令牌的 SHA-256 哈希；原始会话令牌由客户端 Cookie 持有，服务端支持过期与撤销。
 *
 * @author zhangjie
 */
@Getter
@Setter
@Entity
@Table(name = "user_session", schema = "app")
public class UserSession {

    /**
     * 会话主键（UUID）。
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
     * 会话令牌的 SHA-256 哈希，唯一；不保存原始会话令牌。
     */
    @Column(name = "session_hash", nullable = false)
    private byte[] sessionHash;

    /**
     * 会话创建时间（UTC timestamptz）。
     */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /**
     * 会话过期时间（UTC timestamptz）。
     */
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    /**
     * 会话最近活跃时间（UTC timestamptz）。
     */
    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt;

    /**
     * 会话撤销时间（UTC timestamptz）；为空表示未撤销。
     */
    @Column(name = "revoked_at")
    private Instant revokedAt;
}
