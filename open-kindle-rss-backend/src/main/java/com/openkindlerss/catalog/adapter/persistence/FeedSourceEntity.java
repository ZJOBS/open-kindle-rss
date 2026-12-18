package com.openkindlerss.catalog.adapter.persistence;

import com.openkindlerss.catalog.domain.FeedSourceStatus;
import com.openkindlerss.catalog.domain.PollStatus;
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
 * 共享 Feed 源实体，映射 {@code app.feed_source} 表。
 *
 * <p>表结构、唯一约束和状态约束由 Flyway 迁移维护；实体只做映射与 JPA 校验。
 * 轮询租约字段由后续 ingestion 模块通过 {@code JdbcTemplate} 条件更新，不在实体上做业务判断。
 *
 * @author zhangjie
 */
@Getter
@Setter
@Entity
@Table(name = "feed_source", schema = "app")
public class FeedSourceEntity {

    /**
     * 源主键（UUID）。
     */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /**
     * 规范化后的 Feed 地址，全局唯一。
     */
    @Column(name = "feed_url", nullable = false)
    private String feedUrl;

    /**
     * 源站点主页，可空。
     */
    @Column(name = "site_url")
    private String siteUrl;

    /**
     * 源标题，可空。
     */
    @Column(name = "title")
    private String title;

    /**
     * 源描述，可空。
     */
    @Column(name = "description")
    private String description;

    /**
     * 源声明语言，可空，最长 32 字符。
     */
    @Column(name = "language", length = 32)
    private String language;

    /**
     * 源状态：ACTIVE、DISABLED 或 INVALID。
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private FeedSourceStatus status;

    /**
     * 轮询状态：IDLE、POLLING 或 RETRY_WAIT。
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "poll_status", nullable = false, length = 32)
    private PollStatus pollStatus;

    /**
     * 上次响应 ETag，可空。
     */
    @Column(name = "etag")
    private String etag;

    /**
     * 上次响应 Last-Modified，可空。
     */
    @Column(name = "last_modified")
    private String lastModified;

    /**
     * 最近轮询时间（UTC），可空。
     */
    @Column(name = "last_polled_at")
    private Instant lastPolledAt;

    /**
     * 下次计划轮询时间（UTC），可空。
     */
    @Column(name = "next_poll_at")
    private Instant nextPollAt;

    /**
     * 连续轮询失败次数，非负。
     */
    @Column(name = "failure_count", nullable = false)
    private int failureCount;

    /**
     * 当前轮询租约持有者，可空。
     */
    @Column(name = "lease_owner", length = 128)
    private String leaseOwner;

    /**
     * 轮询租约到期时间（UTC），可空。
     */
    @Column(name = "lease_until")
    private Instant leaseUntil;

    /**
     * 最近失败错误码，可空，不含敏感信息。
     */
    @Column(name = "last_error_code", length = 64)
    private String lastErrorCode;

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
