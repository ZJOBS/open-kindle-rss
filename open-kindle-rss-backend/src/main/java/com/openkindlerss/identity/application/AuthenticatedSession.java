package com.openkindlerss.identity.application;

import com.openkindlerss.identity.domain.UserAccount;

import java.time.Instant;
import java.util.UUID;

/**
 * 通过会话 Cookie 认证后的当前用户与会话信息。
 *
 * @param sessionId 当前会话主键
 * @param user      当前用户
 * @param expiresAt 当前会话过期时间（UTC）
 * @author zhangjie
 */
public record AuthenticatedSession(UUID sessionId, UserAccount user, Instant expiresAt) {

    /**
     * 当前用户 ID；其他模块通过该方法获取用户标识，避免直接依赖 identity.domain。
     */
    public UUID userId() {
        return user.id();
    }

    /**
     * 当前用户规范化邮箱；其他模块通过该方法读取展示身份。
     */
    public String email() {
        return user.emailNormalized();
    }

    @Override
    public String toString() {
        return "AuthenticatedSession[sessionId=" + sessionId + ", user=" + user + ", expiresAt=" + expiresAt + "]";
    }
}
