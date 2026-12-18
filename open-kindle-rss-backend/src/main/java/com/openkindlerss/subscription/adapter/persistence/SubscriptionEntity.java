package com.openkindlerss.subscription.adapter.persistence;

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
 * 用户订阅实体，映射 {@code app.subscription} 表。
 *
 * <p>唯一约束 {@code (user_id, feed_source_id)} 由 Flyway 迁移维护。
 *
 * @author zhangjie
 */
@Getter
@Setter
@Entity
@Table(name = "subscription", schema = "app")
public class SubscriptionEntity {

    /**
     * 订阅主键（UUID）。
     */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /**
     * 所属用户 ID。
     */
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    /**
     * 订阅的共享源 ID。
     */
    @Column(name = "feed_source_id", nullable = false)
    private UUID feedSourceId;

    /**
     * 订阅是否启用。
     */
    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    /**
     * 用户自定义显示名称，可空。
     */
    @Column(name = "display_name")
    private String displayName;

    /**
     * 所属订阅分组 ID，可空。
     */
    @Column(name = "group_id")
    private UUID groupId;

    /**
     * 创建时间（UTC）。
     */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /**
     * 最近更新时间（UTC）。
     */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
