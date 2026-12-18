package com.openkindlerss.identity.adapter.persistence;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * @author zhangjie
 */
public interface LoginTokenRepository extends JpaRepository<LoginToken, UUID> {

    Optional<LoginToken> findByTokenHash(byte[] tokenHash);

    /**
     * 原子消费令牌：只有未消费且未过期时才会更新，返回受影响行数。
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
        update LoginToken token
        set token.consumedAt = :now
        where token.id = :tokenId
          and token.consumedAt is null
          and token.expiresAt > :now
        """)
    int consume(@Param("tokenId") UUID tokenId, @Param("now") Instant now);
}
