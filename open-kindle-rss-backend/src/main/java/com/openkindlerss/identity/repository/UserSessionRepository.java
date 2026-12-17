package com.openkindlerss.identity.repository;

import com.openkindlerss.identity.domain.UserSession;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserSessionRepository extends JpaRepository<UserSession, UUID> {

    Optional<UserSession> findBySessionHash(byte[] sessionHash);
}
