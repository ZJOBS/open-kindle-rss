package com.openkindlerss.identity.adapter.persistence;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserSessionRepository extends JpaRepository<UserSession, UUID> {

    Optional<UserSession> findBySessionHash(byte[] sessionHash);

    /**
     * 更新未撤销会话的最近活跃时间，返回受影响行数。
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update UserSession session
            set session.lastSeenAt = :now
            where session.id = :sessionId
              and session.revokedAt is null
            """)
    int touch(@Param("sessionId") UUID sessionId, @Param("now") Instant now);

    /**
     * 原子撤销会话：只有未撤销且未过期时才会写入 revoked_at，返回受影响行数。
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update UserSession session
            set session.revokedAt = :now
            where session.id = :sessionId
              and session.revokedAt is null
              and session.expiresAt > :now
            """)
    int revoke(@Param("sessionId") UUID sessionId, @Param("now") Instant now);
}
