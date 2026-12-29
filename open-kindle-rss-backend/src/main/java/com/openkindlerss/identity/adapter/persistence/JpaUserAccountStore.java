package com.openkindlerss.identity.adapter.persistence;

import com.openkindlerss.identity.application.UserAccountStore;
import com.openkindlerss.identity.domain.UserAccount;
import com.openkindlerss.identity.domain.UserStatus;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

/**
 * @author zhangjie
 */
@Component
public class JpaUserAccountStore implements UserAccountStore {

    private final AppUserRepository repository;

    public JpaUserAccountStore(AppUserRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<UserAccount> findByNormalizedEmail(String emailNormalized) {
        return repository.findByEmailNormalized(emailNormalized).map(JpaUserAccountStore::toDomain);
    }

    @Override
    public Optional<UserAccount> findById(UUID id) {
        return repository.findById(id).map(JpaUserAccountStore::toDomain);
    }

    @Override
    public UserAccount createActive(String emailNormalized, Instant now) {
        AppUser user = new AppUser();
        user.setEmailNormalized(emailNormalized);
        user.setStatus(UserStatus.ACTIVE);
        user.setCreatedAt(now);
        user.setUpdatedAt(now);
        try {
            return toDomain(repository.saveAndFlush(user));
        } catch (DataIntegrityViolationException exception) {
            return repository.findByEmailNormalized(emailNormalized)
                .map(JpaUserAccountStore::toDomain)
                .orElseThrow(() -> exception);
        }
    }

    @Override
    public boolean lockActiveById(UUID id) {
        return repository.findByIdForUpdate(id)
            .filter(user -> user.getStatus() == UserStatus.ACTIVE)
            .isPresent();
    }

    @Override
    public boolean anonymizeAndDisable(UUID id, String tombstoneEmail, Instant now) {
        AppUser user = repository.findById(id).orElse(null);
        if (user == null) {
            return false;
        }
        user.setEmailNormalized(tombstoneEmail);
        user.setDisplayName(null);
        user.setStatus(UserStatus.DISABLED);
        user.setUpdatedAt(now);
        repository.saveAndFlush(user);
        return true;
    }

    private static UserAccount toDomain(AppUser user) {
        return new UserAccount(user.getId(), user.getEmailNormalized(), user.getStatus());
    }
}
