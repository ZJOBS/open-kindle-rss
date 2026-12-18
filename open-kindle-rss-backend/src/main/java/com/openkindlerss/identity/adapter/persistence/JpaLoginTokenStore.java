package com.openkindlerss.identity.adapter.persistence;

import com.openkindlerss.identity.application.LoginTokenDraft;
import com.openkindlerss.identity.application.LoginTokenSnapshot;
import com.openkindlerss.identity.application.LoginTokenStore;
import com.openkindlerss.identity.domain.LoginTokenDeliveryStatus;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;

/**
 * @author zhangjie
 */
@Component
public class JpaLoginTokenStore implements LoginTokenStore {

    private final LoginTokenRepository repository;

    public JpaLoginTokenStore(LoginTokenRepository repository) {
        this.repository = repository;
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
}
