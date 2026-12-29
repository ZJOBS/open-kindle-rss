package com.openkindlerss.identity.adapter.persistence;

import com.openkindlerss.identity.application.LoginTokenDraft;
import com.openkindlerss.identity.application.LoginTokenSnapshot;
import com.openkindlerss.identity.application.LoginTokenStore;
import com.openkindlerss.identity.domain.LoginTokenDeliveryStatus;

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
public class JpaLoginTokenStore implements LoginTokenStore {

    private final LoginTokenRepository repository;
    private final JdbcTemplate jdbcTemplate;

    public JpaLoginTokenStore(LoginTokenRepository repository, JdbcTemplate jdbcTemplate) {
        this.repository = repository;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public UUID create(LoginTokenDraft draft) {
        LoginToken token = new LoginToken();
        token.setUserId(draft.userId());
        token.setTokenHash(draft.tokenHash());
        token.setExpiresAt(draft.expiresAt());
        token.setCreatedAt(draft.createdAt());
        token.setRequestIpHash(draft.requestIpHash());
        token.setDeliveryStatus(draft.deliveryStatus());
        return repository.saveAndFlush(token).getId();
    }

    @Override
    public void updateDeliveryStatus(UUID tokenId, LoginTokenDeliveryStatus status) {
        LoginToken token = repository.findById(tokenId)
            .orElseThrow(() -> new IllegalStateException("Login token not found: " + tokenId));
        token.setDeliveryStatus(status);
        repository.saveAndFlush(token);
    }

    @Override
    public Optional<LoginTokenSnapshot> findByTokenHash(byte[] tokenHash) {
        return repository.findByTokenHash(tokenHash)
            .map(token -> new LoginTokenSnapshot(
                token.getId(), token.getUserId(), token.getExpiresAt(), token.getConsumedAt()));
    }

    @Override
    public boolean consume(UUID tokenId, Instant now) {
        return repository.consume(tokenId, now) == 1;
    }

    @Override
    public int countExpiredBefore(Instant cutoff) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.login_token WHERE expires_at < ?",
            Integer.class,
            Timestamp.from(cutoff));
        return count == null ? 0 : count;
    }

    @Override
    public List<UUID> findExpiredIdsBefore(Instant cutoff, int limit) {
        return jdbcTemplate.query(
            "SELECT id FROM app.login_token WHERE expires_at < ? "
                + "ORDER BY expires_at ASC, id ASC LIMIT ?",
            (rs, rowNum) -> rs.getObject("id", UUID.class),
            Timestamp.from(cutoff),
            limit);
    }

    @Override
    public int countByUserId(UUID userId) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.login_token WHERE user_id = ?",
            Integer.class,
            userId);
        return count == null ? 0 : count;
    }

    @Override
    @Transactional
    public int deleteByUserId(UUID userId) {
        return jdbcTemplate.update("DELETE FROM app.login_token WHERE user_id = ?", userId);
    }

    @Override
    @Transactional
    public int deleteExpiredByIds(List<UUID> tokenIds, Instant cutoff) {
        if (tokenIds == null || tokenIds.isEmpty()) {
            return 0;
        }
        int deleted = 0;
        for (UUID tokenId : tokenIds) {
            deleted += jdbcTemplate.update(
                "DELETE FROM app.login_token WHERE id = ? AND expires_at < ?",
                tokenId,
                Timestamp.from(cutoff));
        }
        return deleted;
    }
}
