package com.openkindlerss.identity.adapter.persistence;

import com.openkindlerss.identity.application.SessionDraft;
import com.openkindlerss.identity.application.SessionSnapshot;
import com.openkindlerss.identity.application.SessionStore;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class JpaSessionStore implements SessionStore {

    private final UserSessionRepository repository;

    public JpaSessionStore(UserSessionRepository repository) {
        this.repository = repository;
    }

    @Override
    public UUID create(SessionDraft draft) {
        UserSession session = new UserSession();
        session.setUserId(draft.userId());
        session.setSessionHash(draft.sessionHash());
        session.setCreatedAt(draft.createdAt());
        session.setExpiresAt(draft.expiresAt());
        session.setLastSeenAt(draft.lastSeenAt());
        return repository.saveAndFlush(session).getId();
    }

    @Override
    public Optional<SessionSnapshot> findBySessionHash(byte[] sessionHash) {
        return repository.findBySessionHash(sessionHash)
                .map(session -> new SessionSnapshot(
                        session.getId(),
                        session.getUserId(),
                        session.getExpiresAt(),
                        session.getLastSeenAt(),
                        session.getRevokedAt()));
    }

    @Override
    public void touch(UUID sessionId, Instant now) {
        repository.touch(sessionId, now);
    }

    @Override
    public boolean revoke(UUID sessionId, Instant now) {
        return repository.revoke(sessionId, now) == 1;
    }
}
