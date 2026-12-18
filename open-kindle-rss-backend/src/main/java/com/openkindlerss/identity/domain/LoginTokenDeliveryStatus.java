package com.openkindlerss.identity.domain;

/**
 * @author zhangjie
 */

public enum LoginTokenDeliveryStatus {
    PENDING,
    SENDING,
    ACCEPTED,
    FAILED,
    UNCERTAIN
}
