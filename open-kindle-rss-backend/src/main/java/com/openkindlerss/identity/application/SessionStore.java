package com.openkindlerss.identity.application;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * 浏览器会话持久化端口；只读写会话令牌哈希，不保存原始令牌。
 *
 * @author zhangjie
 */
public interface SessionStore {

    /**
     * 创建会话并返回会话主键。
     */
    UUID create(SessionDraft draft);

    /**
     * 按会话令牌哈希查找会话快照。
     */
    Optional<SessionSnapshot> findBySessionHash(byte[] sessionHash);

    /**
     * 更新未撤销会话的最近活跃时间。
     */
    void touch(UUID sessionId, Instant now);

    /**
     * 原子撤销未撤销且未过期的会话；返回 {@code false} 表示会话已撤销、已过期或不满足条件。
     */
    boolean revoke(UUID sessionId, Instant now);
}
