package com.openkindlerss.identity.application;

import com.openkindlerss.identity.domain.LoginTokenDeliveryStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * @author zhangjie
 */
public record LoginTokenDraft(
    UUID userId,
    byte[] tokenHash,
    Instant expiresAt,
    Instant createdAt,
    byte[] requestIpHash,
    LoginTokenDeliveryStatus deliveryStatus) {
}
