package com.openkindlerss.identity.adapter.persistence;

import com.openkindlerss.identity.application.SessionDraft;
import com.openkindlerss.identity.application.SessionSnapshot;
import com.openkindlerss.identity.application.SessionStore;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * @author zhangjie
 */
@Component
public class JpaSessionStore implements SessionStore {

    private final UserSessionRepository repository;
    private final JdbcTemplate jdbcTemplate;

    public JpaSessionStore(UserSessionRepository repository, JdbcTemplate jdbcTemplate) {
        this.repository = repository;
        this.jdbcTemplate = jdbcTemplate;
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

    @Override
    public int countExpiredOrRevokedBefore(Instant cutoff) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.user_session "
                + "WHERE expires_at < ? OR (revoked_at IS NOT NULL AND revoked_at < ?)",
            Integer.class,
            Timestamp.from(cutoff),
            Timestamp.from(cutoff));
        return count == null ? 0 : count;
    }

    @Override
    public List<UUID> findExpiredOrRevokedIdsBefore(Instant cutoff, int limit) {
        return jdbcTemplate.query(
            "SELECT id FROM app.user_session "
                + "WHERE expires_at < ? OR (revoked_at IS NOT NULL AND revoked_at < ?) "
                + "ORDER BY COALESCE(revoked_at, expires_at) ASC, id ASC LIMIT ?",
            (rs, rowNum) -> rs.getObject("id", UUID.class),
            Timestamp.from(cutoff),
            Timestamp.from(cutoff),
            limit);
    }

    @Override
    public int countByUserId(UUID userId) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.user_session WHERE user_id = ?",
            Integer.class,
            userId);
        return count == null ? 0 : count;
    }

    @Override
    @Transactional
    public int deleteByUserId(UUID userId) {
        return jdbcTemplate.update("DELETE FROM app.user_session WHERE user_id = ?", userId);
    }

    @Override
    @Transactional
    public int deleteExpiredOrRevokedByIds(List<UUID> sessionIds, Instant cutoff) {
        if (sessionIds == null || sessionIds.isEmpty()) {
            return 0;
        }
        int deleted = 0;
        for (UUID sessionId : sessionIds) {
            deleted += jdbcTemplate.update(
                "DELETE FROM app.user_session "
                    + "WHERE id = ? AND (expires_at < ? "
                    + "OR (revoked_at IS NOT NULL AND revoked_at < ?))",
                sessionId,
                Timestamp.from(cutoff),
                Timestamp.from(cutoff));
        }
        return deleted;
    }
}
