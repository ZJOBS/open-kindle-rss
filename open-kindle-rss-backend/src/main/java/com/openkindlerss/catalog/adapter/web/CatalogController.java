package com.openkindlerss.catalog.adapter.web;

import com.openkindlerss.catalog.application.CatalogItem;
import com.openkindlerss.catalog.application.CatalogPage;
import com.openkindlerss.catalog.application.CatalogService;
import com.openkindlerss.catalog.application.DiscoveredFeed;
import com.openkindlerss.catalog.application.FeedDiscoveryService;
import com.openkindlerss.catalog.application.FeedSourceInfo;
import com.openkindlerss.identity.application.AuthenticatedSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 来源目录 API：浏览/搜索共享源，以及通过手动 URL 发现 Feed。
 *
 * <p>所有端点均由全局认证拦截器保护；{@code POST /discover} 受 CSRF 校验。
 * 发现端点只写入 FeedSource 目录，不创建当前用户的订阅。
 */
@RestController
@RequestMapping("/api/v1/catalog")
public class CatalogController {

    private final CatalogService catalogService;
    private final FeedDiscoveryService discoveryService;

    public CatalogController(CatalogService catalogService, FeedDiscoveryService discoveryService) {
        this.catalogService = catalogService;
        this.discoveryService = discoveryService;
    }

    @GetMapping("/feeds")
    CatalogPageResponse list(
            AuthenticatedSession session,
            @RequestParam(required = false) String query,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String cursor) {
        CatalogPage page = catalogService.list(session.userId(), query, limit, cursor);
        return new CatalogPageResponse(
                page.items().stream().map(CatalogFeedView::from).toList(), page.nextCursor());
    }

    @PostMapping("/discover")
    DiscoverResponse discover(@Valid @RequestBody DiscoverRequest request) {
        DiscoveredFeed discovered = discoveryService.discover(request.url());
        return new DiscoverResponse(FeedSourceView.from(discovered.source()), discovered.created());
    }

    public record DiscoverRequest(@NotBlank @Size(max = 2048) String url) {
    }

    public record DiscoverResponse(FeedSourceView source, boolean created) {
    }

    public record CatalogPageResponse(List<CatalogFeedView> items, String nextCursor) {
    }

    public record CatalogFeedView(
            UUID id,
            String feedUrl,
            String siteUrl,
            String title,
            String description,
            String language,
            String status,
            boolean subscribed,
            UUID subscriptionId,
            Instant lastPolledAt,
            Instant nextPollAt,
            int failureCount,
            String lastErrorCode,
            Instant createdAt,
            Instant updatedAt) {

        static CatalogFeedView from(CatalogItem item) {
            FeedSourceInfo source = item.source();
            return new CatalogFeedView(
                    source.id(),
                    source.feedUrl(),
                    source.siteUrl(),
                    source.title(),
                    source.description(),
                    source.language(),
                    source.status(),
                    item.subscribed(),
                    item.subscriptionId(),
                    source.lastPolledAt(),
                    source.nextPollAt(),
                    source.failureCount(),
                    source.lastErrorCode(),
                    source.createdAt(),
                    source.updatedAt());
        }
    }

    public record FeedSourceView(
            UUID id,
            String feedUrl,
            String siteUrl,
            String title,
            String description,
            String language,
            String status,
            Instant createdAt,
            Instant updatedAt) {

        static FeedSourceView from(FeedSourceInfo source) {
            return new FeedSourceView(
                    source.id(),
                    source.feedUrl(),
                    source.siteUrl(),
                    source.title(),
                    source.description(),
                    source.language(),
                    source.status(),
                    source.createdAt(),
                    source.updatedAt());
        }
    }
}
