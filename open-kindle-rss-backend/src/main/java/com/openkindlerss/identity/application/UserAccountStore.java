package com.openkindlerss.identity.application;

import com.openkindlerss.identity.domain.UserAccount;
import java.time.Instant;
import java.util.Optional;

public interface UserAccountStore {

    Optional<UserAccount> findByNormalizedEmail(String emailNormalized);

    UserAccount createActive(String emailNormalized, Instant now);
}
