package com.openkindlerss.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openkindlerss.config.AppProperties;
import com.openkindlerss.identity.domain.LoginTokenDeliveryStatus;
import com.openkindlerss.identity.domain.UserAccount;
import com.openkindlerss.identity.domain.UserStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class LoginTokenVerificationServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-17T06:00:00Z");
    private static final UUID USER_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID TOKEN_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final String RAW_TOKEN = "raw-login-token";

    private final FakeLoginTokens tokens = new FakeLoginTokens();
    private final FakeUserAccounts users = new FakeUserAccounts();
    private final FakeSessions sessions = new FakeSessions();

    @Test
    void validTokenIsConsumedAndCreatesSessionWithHashedToken() {
        tokens.put(RAW_TOKEN, new LoginTokenSnapshot(
            TOKEN_ID, USER_ID, NOW.plus(Duration.ofMinutes(15)), null));
        users.put(new UserAccount(USER_ID, "Alice@example.com", UserStatus.ACTIVE));

        LoginTokenVerificationService.VerifiedSession session =
            service().verify(RAW_TOKEN).orElseThrow();

        assertThat(tokens.consumedIds).containsExactly(TOKEN_ID);
        assertThat(sessions.drafts).hasSize(1);
        SessionDraft draft = sessions.drafts.getFirst();
        assertThat(draft.userId()).isEqualTo(USER_ID);
        assertThat(draft.createdAt()).isEqualTo(NOW);
        assertThat(draft.expiresAt()).isEqualTo(NOW.plus(Duration.ofDays(30)));
        assertThat(draft.lastSeenAt()).isEqualTo(NOW);
        assertThat(draft.sessionHash()).isEqualTo(OpaqueTokens.sha256(session.rawSessionToken()));
        assertThat(Base64.getUrlDecoder().decode(session.rawSessionToken())).hasSize(32);
        assertThat(session.user().emailNormalized()).isEqualTo("Alice@example.com");
        assertThat(session.expiresAt()).isEqualTo(NOW.plus(Duration.ofDays(30)));
        assertThat(session.toString()).doesNotContain(session.rawSessionToken());
    }

    @Test
    void replayedTokenDoesNotCreateAnotherSession() {
        tokens.put(RAW_TOKEN, new LoginTokenSnapshot(
            TOKEN_ID, USER_ID, NOW.plus(Duration.ofMinutes(15)), null));
        users.put(new UserAccount(USER_ID, "Alice@example.com", UserStatus.ACTIVE));
        LoginTokenVerificationService service = service();
        assertThat(service.verify(RAW_TOKEN)).isPresent();

        assertThat(service.verify(RAW_TOKEN)).isEmpty();
        assertThat(sessions.drafts).hasSize(1);
    }

    @Test
    void expiredConsumedUnknownAndBlankTokensAreRejected() {
        tokens.put("expired", new LoginTokenSnapshot(
            TOKEN_ID, USER_ID, NOW, null));
        tokens.put("consumed", new LoginTokenSnapshot(
            UUID.randomUUID(), USER_ID, NOW.plus(Duration.ofMinutes(15)), NOW));
        users.put(new UserAccount(USER_ID, "Alice@example.com", UserStatus.ACTIVE));
        LoginTokenVerificationService service = service();

        assertThat(service.verify("expired")).isEmpty();
        assertThat(service.verify("consumed")).isEmpty();
        assertThat(service.verify("unknown")).isEmpty();
        assertThat(service.verify(" ")).isEmpty();
        assertThat(service.verify(null)).isEmpty();

        assertThat(tokens.consumedIds).isEmpty();
        assertThat(sessions.drafts).isEmpty();
    }

    @Test
    void disabledUserDoesNotConsumeTokenOrCreateSession() {
        tokens.put(RAW_TOKEN, new LoginTokenSnapshot(
            TOKEN_ID, USER_ID, NOW.plus(Duration.ofMinutes(15)), null));
        users.put(new UserAccount(USER_ID, "Alice@example.com", UserStatus.DISABLED));

        assertThat(service().verify(RAW_TOKEN)).isEmpty();

        assertThat(tokens.consumedIds).isEmpty();
        assertThat(sessions.drafts).isEmpty();
    }

    @Test
    void invalidSessionTtlFailsWithoutLeakingConfiguration() {
        AppProperties properties = properties();
        properties.setSessionTtl(Duration.ZERO);

        assertThatThrownBy(() -> new LoginTokenVerificationService(
            tokens, users, sessions, properties, Clock.fixed(NOW, ZoneOffset.UTC)))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("APP_SESSION_TTL");
    }

    private LoginTokenVerificationService service() {
        return new LoginTokenVerificationService(
            tokens, users, sessions, properties(), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static AppProperties properties() {
        AppProperties properties = new AppProperties();
        properties.setPublicBaseUrl("https://reader.example.test");
        properties.setSessionTtl(Duration.ofDays(30));
        return properties;
    }

    private static final class FakeLoginTokens implements LoginTokenStore {

        private final Map<String, LoginTokenSnapshot> byHash = new HashMap<>();
        private final List<UUID> consumedIds = new ArrayList<>();
        private final Set<UUID> consumed = new HashSet<>();

        void put(String rawToken, LoginTokenSnapshot snapshot) {
            byHash.put(key(OpaqueTokens.sha256(rawToken)), snapshot);
        }

        @Override
        public UUID create(LoginTokenDraft draft) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void updateDeliveryStatus(UUID tokenId, LoginTokenDeliveryStatus status) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<LoginTokenSnapshot> findByTokenHash(byte[] tokenHash) {
            return Optional.ofNullable(byHash.get(key(tokenHash)));
        }

        @Override
        public boolean consume(UUID tokenId, Instant now) {
            if (!consumed.add(tokenId)) {
                return false;
            }
            consumedIds.add(tokenId);
            return true;
        }

        @Override
        public int countExpiredBefore(Instant cutoff) {
            return 0;
        }

        @Override
        public List<UUID> findExpiredIdsBefore(Instant cutoff, int limit) {
            return List.of();
        }

        @Override
        public int deleteExpiredByIds(List<UUID> tokenIds, Instant cutoff) {
            return 0;
        }

        @Override
        public int countByUserId(UUID userId) {
            return 0;
        }

        @Override
        public int deleteByUserId(UUID userId) {
            return 0;
        }

        private static String key(byte[] hash) {
            return Base64.getEncoder().encodeToString(hash);
        }
    }

    private static final class FakeUserAccounts implements UserAccountStore {

        private final Map<UUID, UserAccount> byId = new HashMap<>();

        void put(UserAccount account) {
            byId.put(account.id(), account);
        }

        @Override
        public Optional<UserAccount> findByNormalizedEmail(String emailNormalized) {
            return byId.values().stream()
                .filter(account -> account.emailNormalized().equals(emailNormalized))
                .findFirst();
        }

        @Override
        public Optional<UserAccount> findById(UUID id) {
            return Optional.ofNullable(byId.get(id));
        }

        @Override
        public UserAccount createActive(String emailNormalized, Instant now) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean lockActiveById(UUID id) {
            return false;
        }

        @Override
        public boolean anonymizeAndDisable(UUID id, String tombstoneEmail, Instant now) {
            return false;
        }
    }

    private static final class FakeSessions implements SessionStore {

        private final List<SessionDraft> drafts = new ArrayList<>();

        @Override
        public UUID create(SessionDraft draft) {
            drafts.add(draft);
            return UUID.randomUUID();
        }

        @Override
        public Optional<SessionSnapshot> findBySessionHash(byte[] sessionHash) {
            return Optional.empty();
        }

        @Override
        public void touch(UUID sessionId, Instant now) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean revoke(UUID sessionId, Instant now) {
            return false;
        }

        @Override
        public int countExpiredOrRevokedBefore(Instant cutoff) {
            return 0;
        }

        @Override
        public List<UUID> findExpiredOrRevokedIdsBefore(Instant cutoff, int limit) {
            return List.of();
        }

        @Override
        public int deleteExpiredOrRevokedByIds(List<UUID> sessionIds, Instant cutoff) {
            return 0;
        }

        @Override
        public int countByUserId(UUID userId) {
            return 0;
        }

        @Override
        public int deleteByUserId(UUID userId) {
            return 0;
        }
    }
}
