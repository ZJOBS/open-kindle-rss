package com.openkindlerss.catalog.adapter.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * 共享 Feed 源 JPA 仓库。
 *
 * @author zhangjie
 */
public interface FeedSourceRepository extends JpaRepository<FeedSourceEntity, UUID> {

    /**
     * 按全局唯一的规范化 Feed 地址查找。
     */
    Optional<FeedSourceEntity> findByFeedUrl(String feedUrl);
}
