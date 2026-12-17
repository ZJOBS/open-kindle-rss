package com.openkindlerss.identity.repository;

import com.openkindlerss.identity.domain.LoginToken;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LoginTokenRepository extends JpaRepository<LoginToken, UUID> {

    Optional<LoginToken> findByTokenHash(byte[] tokenHash);
}
