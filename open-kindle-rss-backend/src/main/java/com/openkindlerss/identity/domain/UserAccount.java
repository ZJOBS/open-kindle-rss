package com.openkindlerss.identity.domain;

import java.util.UUID;

/**
 * @author zhangjie
 */
public record UserAccount(UUID id, String emailNormalized, UserStatus status) {

    public boolean canRequestLogin() {
        return status != UserStatus.DISABLED;
    }

    @Override
    public String toString() {
        return "UserAccount[id=" + id + ", status=" + status + "]";
    }
}
