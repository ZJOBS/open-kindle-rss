package com.openkindlerss.library.application;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.LibraryProperties;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 条目列表、搜索与收藏应用服务。
 *
 * <p>条目列表仅展示当前用户订阅关系覆盖的条目；收藏列表仅展示当前用户自己的收藏。
 * 收藏和取消收藏前统一校验条目对当前用户可见（当前订阅关系或已有收藏），不存在或不可见时
 * 返回 404，不泄露其他用户的条目关系。
 *
 * @author zhangjie
 */
@Service
public class EntryListService {

    private final EntryQueryStore entries;
    private final FavoriteStore favorites;
    private final LibraryProperties properties;
    private final Clock clock;

    public EntryListService(
        EntryQueryStore entries,
        FavoriteStore favorites,
        LibraryProperties properties,
        Clock clock) {
        this.entries = entries;
        this.favorites = favorites;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 分页列出当前用户订阅可见条目，支持来源、时间范围、收藏状态与关键词过滤。
     */
    public EntryPage list(
        UUID userId,
        String query,
        UUID feedSourceId,
        String from,
        String to,
        Boolean favorite,
        Integer limit,
        String cursor) {
        int pageSize = pageSize(limit);
        String normalizedQuery = normalizeQuery(query);
        Instant fromInstant = parseTime(from);
        Instant toInstant = parseTime(to);
        if (fromInstant != null && toInstant != null && !fromInstant.isBefore(toInstant)) {
            throw invalidTimeRange();
        }
        LibraryCursor decoded = cursor == null || cursor.isBlank()
            ? null
            : LibraryCursor.decode(cursor);
        EntryListFilter filter = new EntryListFilter(
            feedSourceId, fromInstant, toInstant, favorite, normalizedQuery);
        return entries.listVisible(userId, filter, pageSize, decoded);
    }

    /**
     * 按收藏时间倒序分页列出当前用户收藏的条目。
     */
    public EntryPage listFavorites(UUID userId, Integer limit, String cursor) {
        int pageSize = pageSize(limit);
        LibraryCursor decoded = cursor == null || cursor.isBlank()
            ? null
            : LibraryCursor.decode(cursor);
        return favorites.listFavorites(userId, pageSize, decoded);
    }

    /**
     * 幂等收藏当前用户可见的条目。
     */
    public void addFavorite(UUID userId, UUID entryId) {
        requireVisible(userId, entryId);
        favorites.add(userId, entryId, clock.instant());
    }

    /**
     * 幂等取消当前用户可见条目的收藏；条目不可见或不存在时返回 404。
     */
    public void removeFavorite(UUID userId, UUID entryId) {
        requireVisible(userId, entryId);
        favorites.remove(userId, entryId);
    }

    private void requireVisible(UUID userId, UUID entryId) {
        if (entries.findVisible(userId, entryId).isEmpty()) {
            throw entryNotFound();
        }
    }

    private int pageSize(Integer limit) {
        int pageSize = limit == null ? properties.getPageSizeDefault() : limit;
        if (pageSize < 1 || pageSize > properties.getPageSizeMax()) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "INVALID_PAGE_SIZE",
                "Page size must be between 1 and " + properties.getPageSizeMax() + ".",
                false);
        }
        return pageSize;
    }

    private String normalizeQuery(String query) {
        if (query == null) {
            return null;
        }
        String normalized = query.strip();
        if (normalized.isEmpty()) {
            return null;
        }
        if (normalized.length() > properties.getSearchQueryMax()) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "INVALID_QUERY",
                "Search query must be at most " + properties.getSearchQueryMax() + " characters.",
                false);
        }
        return normalized;
    }

    private static Instant parseTime(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(raw.strip()).toInstant();
        } catch (DateTimeParseException exception) {
            throw invalidTimeRange();
        }
    }

    private static ApiException invalidTimeRange() {
        return new ApiException(
            HttpStatus.BAD_REQUEST,
            "INVALID_TIME_RANGE",
            "Time range is invalid.",
            false);
    }

    private static ApiException entryNotFound() {
        return new ApiException(
            HttpStatus.NOT_FOUND, "ENTRY_NOT_FOUND", "Entry was not found.", false);
    }
}
