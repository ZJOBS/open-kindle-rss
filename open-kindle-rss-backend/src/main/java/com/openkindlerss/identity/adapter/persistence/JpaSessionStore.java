package com.openkindlerss.identity.adapter.persistence;

import com.openkindlerss.identity.application.SessionDraft;
import com.openkindlerss.identity.application.SessionStore;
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
}
