package com.openkindlerss.subscription.adapter.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

/**
 * 订阅 JPA 仓库；所有按 ID 的查询/修改都同时限定用户 ID。
 *
 * @author zhangjie
 */
public interface SubscriptionRepository extends JpaRepository<SubscriptionEntity, UUID> {

    List<SubscriptionEntity> findAllByUserIdOrderByCreatedAtDesc(UUID userId);

    Optional<SubscriptionEntity> findByIdAndUserId(UUID id, UUID userId);

    Optional<SubscriptionEntity> findByUserIdAndFeedSourceId(UUID userId, UUID feedSourceId);

    @Modifying
    @Transactional
    @Query("delete from SubscriptionEntity s where s.id = :id and s.userId = :userId")
    int deleteOwned(@Param("id") UUID id, @Param("userId") UUID userId);
}
