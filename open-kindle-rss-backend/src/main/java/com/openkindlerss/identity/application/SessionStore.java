package com.openkindlerss.identity.application;

import java.time.Instant;
import java.util.List;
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

    /**
     * 统计在指定截止时间前已过期或已撤销的会话数量，供清理 dry-run 与执行使用。
     */
    int countExpiredOrRevokedBefore(Instant cutoff);

    /**
     * 按最早失效/撤销时间优先列出最多 {@code limit} 个过期或已撤销会话主键。
     */
    List<UUID> findExpiredOrRevokedIdsBefore(Instant cutoff, int limit);

    /**
     * 仅删除指定主键中仍在截止时间前已过期或已撤销的会话，返回实际删除数量。
     */
    int deleteExpiredOrRevokedByIds(List<UUID> sessionIds, Instant cutoff);

    /**
     * 统计指定用户的全部浏览器会话数量，供隐私删除预检使用。
     */
    int countByUserId(UUID userId);

    /**
     * 删除指定用户的全部浏览器会话，返回实际删除数量。
     */
    int deleteByUserId(UUID userId);
}
