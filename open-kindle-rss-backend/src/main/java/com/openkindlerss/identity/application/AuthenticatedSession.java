package com.openkindlerss.identity.application;

import com.openkindlerss.identity.domain.UserAccount;
import java.time.Instant;
import java.util.UUID;

/**
 * 通过会话 Cookie 认证后的当前用户与会话信息。
 *
 * @param sessionId 当前会话主键
 * @param user 当前用户
 * @param expiresAt 当前会话过期时间（UTC）
 */
public record AuthenticatedSession(UUID sessionId, UserAccount user, Instant expiresAt) {

    @Override
    public String toString() {
        return "AuthenticatedSession[sessionId=" + sessionId + ", user=" + user + ", expiresAt=" + expiresAt + "]";
    }
}
