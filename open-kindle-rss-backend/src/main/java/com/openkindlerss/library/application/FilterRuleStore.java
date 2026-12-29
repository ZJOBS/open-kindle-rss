package com.openkindlerss.library.application;

import com.openkindlerss.library.domain.FilterField;
import com.openkindlerss.library.domain.FilterOperator;
import com.openkindlerss.library.domain.FilterRule;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 过滤规则与预览候选条目的持久化端口；所有读写都必须带当前用户 ID。
 *
 * @author zhangjie
 */
public interface FilterRuleStore {

    /**
     * 按 position、created_at、id 升序列出当前用户的全部规则（含禁用）。
     */
    List<FilterRule> listForUser(UUID userId);

    /**
     * 按规则 ID 和用户 ID 查找；不存在或不属于该用户时返回空。
     */
    Optional<FilterRule> findOwned(UUID id, UUID userId);

    /**
     * 创建规则并返回持久化后的快照；position 由存储层追加到当前用户末尾。
     */
    FilterRule create(FilterRuleDraft draft);

    /**
     * 更新属于指定用户的规则全部可变字段；不存在或不属于该用户时返回空。
     */
    Optional<FilterRule> update(
        UUID id,
        UUID userId,
        UUID subscriptionId,
        String name,
        FilterField field,
        FilterOperator operator,
        String value,
        boolean enabled,
        int position,
        java.time.Instant now);

    /**
     * 删除属于指定用户的规则；返回是否实际删除。
     */
    boolean delete(UUID id, UUID userId);

    /**
     * 删除属于指定用户且限定到指定订阅的规则，用于订阅删除前的业务层清理；返回删除数量。
     */
    int deleteScopedToSubscription(UUID userId, UUID subscriptionId);

    /**
     * 按生效时间倒序取当前用户订阅可见的近期条目（含 READY 正文明细），最多 limit 条。
     */
    List<FilterCandidate> listRecentVisible(UUID userId, int limit);

    /**
     * 统计指定用户的全部过滤规则数量，供隐私删除预检使用。
     */
    int countByUserId(UUID userId);

    /**
     * 删除指定用户的全部过滤规则（含订阅级与用户级规则），返回实际删除数量。
     */
    int deleteByUserId(UUID userId);
}
