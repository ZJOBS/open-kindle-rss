package com.openkindlerss.identity.application;

import com.openkindlerss.identity.domain.UserAccount;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * @author zhangjie
 */
public interface UserAccountStore {

    Optional<UserAccount> findByNormalizedEmail(String emailNormalized);

    Optional<UserAccount> findById(UUID id);

    UserAccount createActive(String emailNormalized, Instant now);
}
