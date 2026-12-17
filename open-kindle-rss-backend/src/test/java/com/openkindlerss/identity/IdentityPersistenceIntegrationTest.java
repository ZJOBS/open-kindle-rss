package com.openkindlerss.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openkindlerss.identity.adapter.persistence.AppUser;
import com.openkindlerss.identity.adapter.persistence.AppUserRepository;
import com.openkindlerss.identity.adapter.persistence.LoginToken;
import com.openkindlerss.identity.adapter.persistence.LoginTokenRepository;
import com.openkindlerss.identity.adapter.persistence.UserSession;
import com.openkindlerss.identity.adapter.persistence.UserSessionRepository;
import com.openkindlerss.identity.domain.LoginTokenDeliveryStatus;
import com.openkindlerss.identity.domain.UserStatus;
import com.openkindlerss.support.PostgresIntegrationTest;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class IdentityPersistenceIntegrationTest extends PostgresIntegrationTest {

    private static final Instant CREATED_AT = Instant.parse("2026-12-17T00:00:00Z");
    private static final Instant EXPIRES_AT = Instant.parse("2026-12-18T00:00:00Z");

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private LoginTokenRepository loginTokenRepository;

    @Autowired
    private UserSessionRepository userSessionRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void savesAndFindsUserByNormalizedEmail() {
        AppUser user = new AppUser();
        user.setEmailNormalized("owner@example.invalid");
        user.setDisplayName("Owner");
        user.setStatus(UserStatus.ACTIVE);
        user.setCreatedAt(CREATED_AT);
        user.setUpdatedAt(CREATED_AT);

        UUID userId = appUserRepository.saveAndFlush(user).getId();
        entityManager.clear();

        AppUser loaded = appUserRepository.findByEmailNormalized("owner@example.invalid").orElseThrow();
        assertThat(loaded.getId()).isEqualTo(userId);
        assertThat(loaded.getDisplayName()).isEqualTo("Owner");
        assertThat(loaded.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(loaded.getCreatedAt()).isEqualTo(CREATED_AT);
    }

    @Test
    void rejectsDuplicateNormalizedEmail() {
        appUserRepository.saveAndFlush(newUser("duplicate@example.invalid", UserStatus.ACTIVE));

        AppUser duplicate = newUser("duplicate@example.invalid", UserStatus.INVITED);

        assertThatThrownBy(() -> appUserRepository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void savesAndFindsLoginTokenByHash() {
        AppUser user = appUserRepository.saveAndFlush(newUser("token@example.invalid", UserStatus.ACTIVE));
        byte[] tokenHash = new byte[] {1, 2, 3, 4};

        LoginToken token = new LoginToken();
        token.setUserId(user.getId());
        token.setTokenHash(tokenHash);
        token.setExpiresAt(EXPIRES_AT);
        token.setCreatedAt(CREATED_AT);
        token.setRequestIpHash(new byte[] {9, 8, 7});
        token.setDeliveryStatus(LoginTokenDeliveryStatus.ACCEPTED);

        UUID tokenId = loginTokenRepository.saveAndFlush(token).getId();
        entityManager.clear();

        LoginToken loaded = loginTokenRepository.findByTokenHash(tokenHash).orElseThrow();
        assertThat(loaded.getId()).isEqualTo(tokenId);
        assertThat(loaded.getUserId()).isEqualTo(user.getId());
        assertThat(loaded.getDeliveryStatus()).isEqualTo(LoginTokenDeliveryStatus.ACCEPTED);
        assertThat(loaded.getConsumedAt()).isNull();
    }

    @Test
    void rejectsDuplicateLoginTokenHash() {
        AppUser user = appUserRepository.saveAndFlush(newUser("hashes@example.invalid", UserStatus.ACTIVE));
        byte[] tokenHash = new byte[] {5, 6, 7, 8};
        loginTokenRepository.saveAndFlush(newLoginToken(user.getId(), tokenHash));

        LoginToken duplicate = newLoginToken(user.getId(), tokenHash);

        assertThatThrownBy(() -> loginTokenRepository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void savesAndFindsSessionByHash() {
        AppUser user = appUserRepository.saveAndFlush(newUser("session@example.invalid", UserStatus.ACTIVE));
        byte[] sessionHash = new byte[] {10, 11, 12, 13};

        UserSession session = new UserSession();
        session.setUserId(user.getId());
        session.setSessionHash(sessionHash);
        session.setCreatedAt(CREATED_AT);
        session.setExpiresAt(EXPIRES_AT);
        session.setLastSeenAt(CREATED_AT);

        UUID sessionId = userSessionRepository.saveAndFlush(session).getId();
        entityManager.clear();

        UserSession loaded = userSessionRepository.findBySessionHash(sessionHash).orElseThrow();
        assertThat(loaded.getId()).isEqualTo(sessionId);
        assertThat(loaded.getUserId()).isEqualTo(user.getId());
        assertThat(loaded.getRevokedAt()).isNull();
    }

    private static AppUser newUser(String email, UserStatus status) {
        AppUser user = new AppUser();
        user.setEmailNormalized(email);
        user.setStatus(status);
        user.setCreatedAt(CREATED_AT);
        user.setUpdatedAt(CREATED_AT);
        return user;
    }

    private static LoginToken newLoginToken(UUID userId, byte[] tokenHash) {
        LoginToken token = new LoginToken();
        token.setUserId(userId);
        token.setTokenHash(tokenHash);
        token.setExpiresAt(EXPIRES_AT);
        token.setCreatedAt(CREATED_AT);
        token.setDeliveryStatus(LoginTokenDeliveryStatus.PENDING);
        return token;
    }
}
