package com.openkindlerss.catalog.adapter.web;

import com.openkindlerss.catalog.application.CatalogItem;
import com.openkindlerss.catalog.application.CatalogPage;
import com.openkindlerss.catalog.application.CatalogService;
import com.openkindlerss.catalog.application.DiscoveredFeed;
import com.openkindlerss.catalog.application.FeedDiscoveryService;
import com.openkindlerss.catalog.application.FeedSourceInfo;
import com.openkindlerss.identity.application.AuthenticatedSession;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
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
 *
 * @author zhangjie
 */
@RestController
@RequestMapping("/api/v1/catalog")
@Tag(name = "来源目录", description = "共享 Feed 来源目录浏览、搜索与手动 URL 发现")
public class CatalogController {

    private final CatalogService catalogService;
    private final FeedDiscoveryService discoveryService;

    public CatalogController(CatalogService catalogService, FeedDiscoveryService discoveryService) {
        this.catalogService = catalogService;
        this.discoveryService = discoveryService;
    }

    @GetMapping("/feeds")
    @Operation(
        operationId = "listCatalogFeeds",
        summary = "浏览与搜索 Feed 来源目录",
        description = "按可选关键词游标分页返回共享来源，并标记当前用户是否已订阅以及对应订阅 ID。")
    CatalogPageResponse list(
        AuthenticatedSession session,
        @Parameter(description = "匹配来源标题、描述、Feed 地址或站点地址的关键词")
        @RequestParam(required = false) String query,
        @Parameter(description = "每页数量上限；缺省使用服务端默认值")
        @RequestParam(required = false) Integer limit,
        @Parameter(description = "上一页返回的 opaque 游标；首页不传")
        @RequestParam(required = false) String cursor) {
        CatalogPage page = catalogService.list(session.userId(), query, limit, cursor);
        return new CatalogPageResponse(
            page.items().stream().map(CatalogFeedView::from).toList(), page.nextCursor());
    }

    @PostMapping("/discover")
    @Operation(
        operationId = "discoverFeed",
        summary = "通过手动 URL 发现 Feed",
        description = "对给定 URL 执行受限抓取与安全校验，探测 RSS/Atom/RDF 或 HTML 中的替代 Feed；"
            + "仅写入共享来源目录，不自动创建当前用户订阅。")
    DiscoverResponse discover(@Valid @RequestBody DiscoverRequest request) {
        DiscoveredFeed discovered = discoveryService.discover(request.url());
        return new DiscoverResponse(FeedSourceView.from(discovered.source()), discovered.created());
    }

    @Schema(description = "手动 URL 发现 Feed 请求")
    public record DiscoverRequest(
        @Schema(description = "待探测的 Feed 或包含替代 Feed 链接的网页 URL", example = "https://example.org/feed.xml")
        @NotBlank @Size(max = 2048) String url) {
    }

    @Schema(description = "手动 URL 发现结果")
    public record DiscoverResponse(
        @Schema(description = "已登记或已存在的共享来源") FeedSourceView source,
        @Schema(description = "本次请求是否新建了来源；false 表示复用已有来源") boolean created) {
    }

    @Schema(description = "来源目录分页响应")
    public record CatalogPageResponse(
        @Schema(description = "当前页来源条目") List<CatalogFeedView> items,
        @Schema(description = "下一页 opaque 游标；没有更多数据时为 null") String nextCursor) {
    }

    @Schema(description = "来源目录条目：共享来源信息与当前用户订阅标记")
    public record CatalogFeedView(
        @Schema(description = "共享来源主键", format = "uuid") UUID id,
        @Schema(description = "规范化后的 Feed 地址") String feedUrl,
        @Schema(description = "来源站点主页，可为空") String siteUrl,
        @Schema(description = "来源标题，可为空") String title,
        @Schema(description = "来源描述，可为空") String description,
        @Schema(description = "来源声明语言，可为空") String language,
        @Schema(description = "来源状态，例如 ACTIVE、DISABLED、INVALID") String status,
        @Schema(description = "当前用户是否已订阅该来源") boolean subscribed,
        @Schema(description = "当前用户的订阅 ID；未订阅时为 null", format = "uuid") UUID subscriptionId,
        @Schema(description = "最近一次轮询时间（UTC），可为空") Instant lastPolledAt,
        @Schema(description = "下次计划轮询时间（UTC），可为空") Instant nextPollAt,
        @Schema(description = "连续失败次数") int failureCount,
        @Schema(description = "最近一次失败错误码，可为空") String lastErrorCode,
        @Schema(description = "创建时间（UTC）") Instant createdAt,
        @Schema(description = "最近更新时间（UTC）") Instant updatedAt) {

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

    @Schema(description = "共享 Feed 来源的公开信息")
    public record FeedSourceView(
        @Schema(description = "共享来源主键", format = "uuid") UUID id,
        @Schema(description = "规范化后的 Feed 地址") String feedUrl,
        @Schema(description = "来源站点主页，可为空") String siteUrl,
        @Schema(description = "来源标题，可为空") String title,
        @Schema(description = "来源描述，可为空") String description,
        @Schema(description = "来源声明语言，可为空") String language,
        @Schema(description = "来源状态，例如 ACTIVE、DISABLED、INVALID") String status,
        @Schema(description = "创建时间（UTC）") Instant createdAt,
        @Schema(description = "最近更新时间（UTC）") Instant updatedAt) {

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
