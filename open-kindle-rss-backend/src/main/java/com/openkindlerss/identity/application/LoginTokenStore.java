package com.openkindlerss.identity.application;

import com.openkindlerss.identity.domain.LoginTokenDeliveryStatus;
import java.util.UUID;

public interface LoginTokenStore {

    UUID create(LoginTokenDraft draft);

    void updateDeliveryStatus(UUID tokenId, LoginTokenDeliveryStatus status);
}
