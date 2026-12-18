package com.openkindlerss.identity.adapter.persistence;

import com.openkindlerss.identity.domain.UserStatus;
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
 * 应用用户实体，映射 {@code app.app_user} 表。
 *
 * <p>邮箱以应用规范化后的形式唯一存储（去除首尾空白、域名小写，保留本地部分的点和 {@code +} 标签）；
 * 表结构、唯一约束和状态约束由 Flyway 迁移维护，实体只做校验映射。
 *
 * @author zhangjie
 */
@Getter
@Setter
@Entity
@Table(name = "app_user", schema = "app")
public class AppUser {

    /**
     * 用户主键（UUID）。
     */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /**
     * 应用规范化后的邮箱，全局唯一，非空，最长 320 字符。
     */
    @Column(name = "email_normalized", nullable = false, length = 320)
    private String emailNormalized;

    /**
     * 用户展示名称，可空，最长 200 字符。
     */
    @Column(name = "display_name", length = 200)
    private String displayName;

    /**
     * 账户状态：ACTIVE 可登录、INVITED 已邀请未激活、DISABLED 已禁用。
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private UserStatus status;

    /**
     * 创建时间（UTC timestamptz）。
     */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /**
     * 最近更新时间（UTC timestamptz）。
     */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
