package com.openkindlerss.identity.application;

import com.openkindlerss.config.AppProperties;
import com.openkindlerss.identity.domain.UserAccount;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 校验一次性 magic link，并在同一事务中消费令牌、创建浏览器会话。
 */
@Service
public class LoginTokenVerificationService {

    private final LoginTokenStore loginTokens;
    private final UserAccountStore userAccounts;
    private final SessionStore sessions;
    private final Clock clock;
    private final Duration sessionTtl;

    public LoginTokenVerificationService(
            LoginTokenStore loginTokens,
            UserAccountStore userAccounts,
            SessionStore sessions,
            AppProperties properties,
            Clock clock) {
        this.loginTokens = loginTokens;
        this.userAccounts = userAccounts;
        this.sessions = sessions;
        this.clock = clock;
        this.sessionTtl = parseSessionTtl(properties.getSessionTtl());
    }

    @Transactional
    public Optional<VerifiedSession> verify(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }

        Instant now = clock.instant();
        Optional<LoginTokenSnapshot> maybeToken =
                loginTokens.findByTokenHash(OpaqueTokens.sha256(rawToken));
        if (maybeToken.isEmpty()) {
            return Optional.empty();
        }

        LoginTokenSnapshot token = maybeToken.get();
        if (token.consumedAt() != null || !token.expiresAt().isAfter(now)) {
            return Optional.empty();
        }

        Optional<UserAccount> maybeUser = userAccounts.findById(token.userId());
        if (maybeUser.isEmpty() || !maybeUser.get().canRequestLogin()) {
            return Optional.empty();
        }

        if (!loginTokens.consume(token.id(), now)) {
            return Optional.empty();
        }

        UserAccount user = maybeUser.get();
        String rawSessionToken = OpaqueTokens.generate();
        Instant expiresAt = now.plus(sessionTtl);
        sessions.create(new SessionDraft(
                user.id(),
                OpaqueTokens.sha256(rawSessionToken),
                now,
                expiresAt,
                now));
        return Optional.of(new VerifiedSession(rawSessionToken, user, expiresAt));
    }

    /**
     * 已创建的会话；原始会话令牌只返回给 Web 适配器写入 HttpOnly Cookie。
     */
    public record VerifiedSession(String rawSessionToken, UserAccount user, Instant expiresAt) {

        @Override
        public String toString() {
            return "VerifiedSession[user=" + user + ", expiresAt=" + expiresAt + "]";
        }
    }

    private static Duration parseSessionTtl(Duration configuredTtl) {
        if (configuredTtl == null || configuredTtl.isNegative() || configuredTtl.isZero()) {
            throw new IllegalStateException("APP_SESSION_TTL must be a positive duration");
        }
        return configuredTtl;
    }
}
