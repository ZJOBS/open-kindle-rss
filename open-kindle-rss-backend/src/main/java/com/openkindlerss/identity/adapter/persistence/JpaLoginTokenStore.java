package com.openkindlerss.identity.adapter.persistence;

import com.openkindlerss.identity.application.LoginTokenDraft;
import com.openkindlerss.identity.application.LoginTokenStore;
import com.openkindlerss.identity.domain.LoginTokenDeliveryStatus;
import java.util.UUID;
import org.springframework.stereotype.Component;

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
}
