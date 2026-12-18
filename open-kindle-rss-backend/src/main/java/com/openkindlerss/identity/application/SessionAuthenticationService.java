package com.openkindlerss.identity.application;

import com.openkindlerss.identity.domain.UserAccount;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 按会话 Cookie 中的原始令牌校验当前会话，并支持撤销当前会话。
 *
 * <p>只接受未撤销、未过期且所属用户未禁用的会话；校验成功时更新 {@code last_seen_at}。
 *
 * @author zhangjie
 */
@Service
public class SessionAuthenticationService {

    private final SessionStore sessions;
    private final UserAccountStore userAccounts;
    private final Clock clock;

    public SessionAuthenticationService(SessionStore sessions, UserAccountStore userAccounts, Clock clock) {
        this.sessions = sessions;
        this.userAccounts = userAccounts;
        this.clock = clock;
    }

    /**
     * 校验原始会话令牌；无效、过期、已撤销或用户禁用时返回空。
     */
    @Transactional
    public Optional<AuthenticatedSession> authenticate(String rawSessionToken) {
        if (rawSessionToken == null || rawSessionToken.isBlank()) {
            return Optional.empty();
        }

        Instant now = clock.instant();
        Optional<SessionSnapshot> maybeSession =
            sessions.findBySessionHash(OpaqueTokens.sha256(rawSessionToken));
        if (maybeSession.isEmpty()) {
            return Optional.empty();
        }

        SessionSnapshot session = maybeSession.get();
        if (session.revokedAt() != null || !session.expiresAt().isAfter(now)) {
            return Optional.empty();
        }

        Optional<UserAccount> maybeUser = userAccounts.findById(session.userId());
        if (maybeUser.isEmpty() || !maybeUser.get().canRequestLogin()) {
            return Optional.empty();
        }

        sessions.touch(session.id(), now);
        return Optional.of(new AuthenticatedSession(session.id(), maybeUser.get(), session.expiresAt()));
    }

    /**
     * 撤销原始会话令牌对应的有效会话；无效、过期或已撤销的令牌返回 {@code false}。
     */
    @Transactional
    public boolean logout(String rawSessionToken) {
        if (rawSessionToken == null || rawSessionToken.isBlank()) {
            return false;
        }

        Instant now = clock.instant();
        Optional<SessionSnapshot> maybeSession =
            sessions.findBySessionHash(OpaqueTokens.sha256(rawSessionToken));
        if (maybeSession.isEmpty()) {
            return false;
        }

        SessionSnapshot session = maybeSession.get();
        if (session.revokedAt() != null || !session.expiresAt().isAfter(now)) {
            return false;
        }
        return sessions.revoke(session.id(), now);
    }
}
