package com.openkindlerss.catalog.application;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.CatalogProperties;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 来源目录查询服务：校验分页参数并把 opaque 游标交给持久化适配器。
 *
 * @author zhangjie
 */
@Service
public class CatalogService {

    private final FeedSourceStore feedSources;
    private final CatalogProperties properties;

    public CatalogService(FeedSourceStore feedSources, CatalogProperties properties) {
        this.feedSources = feedSources;
        this.properties = properties;
    }

    /**
     * 分页检索当前用户可见的源目录。
     */
    public CatalogPage list(UUID userId, String query, Integer limit, String cursor) {
        int pageSize = limit == null ? properties.getPageSizeDefault() : limit;
        if (pageSize < 1 || pageSize > properties.getPageSizeMax()) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "INVALID_PAGE_SIZE",
                "Page size must be between 1 and " + properties.getPageSizeMax() + ".",
                false);
        }
        String normalizedQuery = query == null ? null : query.strip();
        if (normalizedQuery != null && normalizedQuery.isEmpty()) {
            normalizedQuery = null;
        }
        if (normalizedQuery != null && normalizedQuery.length() > 200) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "INVALID_QUERY",
                "Search query must be at most 200 characters.",
                false);
        }
        CatalogCursor decoded = cursor == null || cursor.isBlank() ? null : CatalogCursor.decode(cursor);
        return feedSources.search(userId, normalizedQuery, pageSize, decoded);
    }
}
