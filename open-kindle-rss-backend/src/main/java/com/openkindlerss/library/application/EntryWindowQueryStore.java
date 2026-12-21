package com.openkindlerss.library.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 按投递窗口读取当前用户可见条目的查询端口；实现位于 library 模块适配器。
 *
 * @author zhangjie
 */
public interface EntryWindowQueryStore {

    /**
     * 读取当前用户启用订阅覆盖、且生效时间落在 {@code [windowStart, windowEnd)} 的条目，
     * 按 {@code COALESCE(published_at, first_seen_at) DESC, id DESC} 稳定排序，最多 limit 条。
     *
     * @param userId      当前会话用户
     * @param windowStart 窗口起点（含，UTC）
     * @param windowEnd   窗口终点（不含，UTC）
     * @param limit       最大返回条数，必须为正数
     */
    List<WindowEntryCandidate> listWindowCandidates(
        UUID userId,
        Instant windowStart,
        Instant windowEnd,
        int limit);
}
