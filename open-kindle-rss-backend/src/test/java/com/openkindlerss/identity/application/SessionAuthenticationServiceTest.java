package com.openkindlerss.identity.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.openkindlerss.identity.domain.UserAccount;
import com.openkindlerss.identity.domain.UserStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class SessionAuthenticationServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-17T06:00:00Z");
    private static final UUID USER_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID SESSION_ID = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final String RAW_TOKEN = "raw-session-token";

    private final FakeSessions sessions = new FakeSessions();
    private final FakeUserAccounts users = new FakeUserAccounts();

    @Test
    void validSessionReturnsUserAndTouchesLastSeen() {
        sessions.put(RAW_TOKEN, new SessionSnapshot(
            SESSION_ID, USER_ID, NOW.plus(Duration.ofDays(30)), NOW.minus(Duration.ofHours(1)), null));
        users.put(new UserAccount(USER_ID, "owner@example.invalid", UserStatus.ACTIVE));

        AuthenticatedSession result = service().authenticate(RAW_TOKEN).orElseThrow();

        assertThat(result.sessionId()).isEqualTo(SESSION_ID);
        assertThat(result.user().id()).isEqualTo(USER_ID);
        assertThat(result.user().emailNormalized()).isEqualTo("owner@example.invalid");
        assertThat(result.expiresAt()).isEqualTo(NOW.plus(Duration.ofDays(30)));
        assertThat(sessions.touched).containsExactly(SESSION_ID);
    }

    @Test
    void missingBlankUnknownRevokedExpiredAndDisabledSessionsAreRejected() {
        sessions.put("revoked", new SessionSnapshot(
            SESSION_ID, USER_ID, NOW.plus(Duration.ofDays(1)), NOW, NOW.minusSeconds(1)));
        sessions.put("expired", new SessionSnapshot(
            UUID.randomUUID(), USER_ID, NOW, NOW, null));
        sessions.put("disabled", new SessionSnapshot(
            UUID.randomUUID(), USER_ID, NOW.plus(Duration.ofDays(1)), NOW, null));
        users.put(new UserAccount(USER_ID, "owner@example.invalid", UserStatus.DISABLED));

        SessionAuthenticationService service = service();

        assertThat(service.authenticate(null)).isEmpty();
        assertThat(service.authenticate(" ")).isEmpty();
        assertThat(service.authenticate("unknown")).isEmpty();
        assertThat(service.authenticate("revoked")).isEmpty();
        assertThat(service.authenticate("expired")).isEmpty();
        assertThat(service.authenticate("disabled")).isEmpty();
        assertThat(sessions.touched).isEmpty();
    }

    @Test
    void activeUserSessionIsAcceptedWhenUserIsInvited() {
        sessions.put(RAW_TOKEN, new SessionSnapshot(
            SESSION_ID, USER_ID, NOW.plus(Duration.ofDays(1)), NOW, null));
        users.put(new UserAccount(USER_ID, "invited@example.invalid", UserStatus.INVITED));

        assertThat(service().authenticate(RAW_TOKEN)).isPresent();
    }

    @Test
    void logoutRevokesActiveSessionOnce() {
        sessions.put(RAW_TOKEN, new SessionSnapshot(
            SESSION_ID, USER_ID, NOW.plus(Duration.ofDays(1)), NOW, null));
        SessionAuthenticationService service = service();

        assertThat(service.logout(RAW_TOKEN)).isTrue();
        assertThat(sessions.revoked).containsExactly(SESSION_ID);
        assertThat(service.logout(RAW_TOKEN)).isFalse();
        assertThat(sessions.revoked).containsExactly(SESSION_ID);
    }

    @Test
    void logoutIgnoresBlankUnknownRevokedAndExpiredTokens() {
        sessions.put("revoked", new SessionSnapshot(
            SESSION_ID, USER_ID, NOW.plus(Duration.ofDays(1)), NOW, NOW.minusSeconds(1)));
        sessions.put("expired", new SessionSnapshot(
            UUID.randomUUID(), USER_ID, NOW, NOW, null));
        SessionAuthenticationService service = service();

        assertThat(service.logout(null)).isFalse();
        assertThat(service.logout(" ")).isFalse();
        assertThat(service.logout("unknown")).isFalse();
        assertThat(service.logout("revoked")).isFalse();
        assertThat(service.logout("expired")).isFalse();
        assertThat(sessions.revoked).isEmpty();
    }

    private SessionAuthenticationService service() {
        return new SessionAuthenticationService(sessions, users, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static final class FakeSessions implements SessionStore {

        private final Map<String, SessionSnapshot> byHash = new HashMap<>();
        private final Map<UUID, SessionSnapshot> byId = new HashMap<>();
        private final List<UUID> touched = new ArrayList<>();
        private final List<UUID> revoked = new ArrayList<>();

        void put(String rawToken, SessionSnapshot snapshot) {
            byHash.put(key(OpaqueTokens.sha256(rawToken)), snapshot);
            byId.put(snapshot.id(), snapshot);
        }

        @Override
        public UUID create(SessionDraft draft) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<SessionSnapshot> findBySessionHash(byte[] sessionHash) {
            return Optional.ofNullable(byHash.get(key(sessionHash)));
        }

        @Override
        public void touch(UUID sessionId, Instant now) {
            touched.add(sessionId);
        }

        @Override
        public boolean revoke(UUID sessionId, Instant now) {
            SessionSnapshot snapshot = byId.get(sessionId);
            if (snapshot == null
                || snapshot.revokedAt() != null
                || !snapshot.expiresAt().isAfter(now)
                || revoked.contains(sessionId)) {
                return false;
            }
            revoked.add(sessionId);
            return true;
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
}
