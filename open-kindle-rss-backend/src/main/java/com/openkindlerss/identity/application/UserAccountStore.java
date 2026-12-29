package com.openkindlerss.identity.application;

import com.openkindlerss.identity.domain.UserAccount;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * @author zhangjie
 */
public interface UserAccountStore {

    Optional<UserAccount> findByNormalizedEmail(String emailNormalized);

    Optional<UserAccount> findById(UUID id);

    UserAccount createActive(String emailNormalized, Instant now);

    /**
     * 在当前事务内按主键行锁用户，并仅在用户仍为 {@code ACTIVE} 时返回 {@code true}；
     * 用于隐私删除开始前串行化同一用户的并发删除并阻止已匿名停用账号被重复删除。
     */
    boolean lockActiveById(UUID id);

    /**
     * 将用户账号不可逆匿名化并停用：替换为非个人标识的墓碑邮箱、清空展示名称并置为
     * {@code DISABLED}，保留用户 UUID 行以支持实例级审计外键；已不存在时返回 {@code false}。
     */
    boolean anonymizeAndDisable(UUID id, String tombstoneEmail, Instant now);
}
