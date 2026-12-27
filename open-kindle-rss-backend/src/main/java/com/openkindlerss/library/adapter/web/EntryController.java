package com.openkindlerss.library.adapter.web;

import com.openkindlerss.content.application.ArticleContentView;
import com.openkindlerss.identity.application.AuthenticatedSession;
import com.openkindlerss.library.application.EntryDetailService;
import com.openkindlerss.library.application.EntryDetailView;
import com.openkindlerss.library.application.EntryListService;
import com.openkindlerss.library.application.EntryPage;
import com.openkindlerss.library.application.EntrySummary;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;

import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 条目列表、详情、正文重试与收藏状态 API。
 *
 * <p>所有端点由全局认证拦截器保护；写端点受 CSRF 校验。条目可见性与越权判断由
 * {@link EntryDetailService}/{@link EntryListService} 统一处理，不存在或不可见时返回 404。
 *
 * @author zhangjie
 */
@RestController
@RequestMapping("/api/v1/entries")
@Tag(name = "条目", description = "条目列表与搜索、详情、正文重试与收藏状态")
public class EntryController {

    private final EntryDetailService entryDetailService;
    private final EntryListService entryListService;

    public EntryController(
        EntryDetailService entryDetailService, EntryListService entryListService) {
        this.entryDetailService = entryDetailService;
        this.entryListService = entryListService;
    }

    @GetMapping
    @Operation(
        operationId = "listEntries",
        summary = "列出与搜索可见条目",
        description = "仅返回当前用户订阅来源中的条目，支持关键词、来源、时间范围、收藏状态过滤与游标分页。")
    EntryPageResponse list(
        AuthenticatedSession session,
        @Parameter(description = "在标题、作者、摘要等字段中匹配的关键词")
        @RequestParam(required = false) String query,
        @Parameter(description = "限定来源主键")
        @RequestParam(required = false) UUID feedSourceId,
        @Parameter(description = "起始时间（含）的 ISO-8601 时间戳")
        @RequestParam(required = false) String from,
        @Parameter(description = "结束时间（不含）的 ISO-8601 时间戳")
        @RequestParam(required = false) String to,
        @Parameter(description = "按当前用户收藏状态过滤；缺省表示不过滤")
        @RequestParam(required = false) Boolean favorite,
        @Parameter(description = "每页数量上限；缺省使用服务端默认值")
        @RequestParam(required = false) Integer limit,
        @Parameter(description = "上一页返回的 opaque 游标；首页不传")
        @RequestParam(required = false) String cursor) {
        EntryPage page = entryListService.list(
            session.userId(), query, feedSourceId, from, to, favorite, limit, cursor);
        return new EntryPageResponse(page.items(), page.nextCursor());
    }

    @GetMapping("/{id}")
    @Operation(
        operationId = "getEntryDetail",
        summary = "读取条目详情",
        description = "返回条目元数据及正文抓取状态；仅正文 READY 时包含净化 HTML 与纯文本。")
    EntryResponse detail(
        AuthenticatedSession session,
        @Parameter(description = "条目主键") @PathVariable UUID id) {
        return new EntryResponse(entryDetailService.get(session.userId(), id));
    }

    @PostMapping("/{id}/content/retry")
    @Operation(
        operationId = "retryEntryContent",
        summary = "重试条目正文抓取",
        description = "为当前用户可见且可重试的条目重新排入正文抓取；不存在或归属其他用户时返回 404。")
    RetryResponse retryContent(
        AuthenticatedSession session,
        @Parameter(description = "条目主键") @PathVariable UUID id) {
        return new RetryResponse(entryDetailService.retryContent(session.userId(), id));
    }

    @PutMapping("/{id}/favorite")
    @Operation(
        operationId = "favoriteEntry",
        summary = "收藏条目",
        description = "幂等设置当前用户对条目的收藏状态。")
    FavoriteResponse favorite(
        AuthenticatedSession session,
        @Parameter(description = "条目主键") @PathVariable UUID id) {
        entryListService.addFavorite(session.userId(), id);
        return new FavoriteResponse(id, true);
    }

    @DeleteMapping("/{id}/favorite")
    @Operation(
        operationId = "unfavoriteEntry",
        summary = "取消收藏条目",
        description = "幂等移除当前用户对该条目的收藏状态。")
    ResponseEntity<Void> unfavorite(
        AuthenticatedSession session,
        @Parameter(description = "条目主键") @PathVariable UUID id) {
        entryListService.removeFavorite(session.userId(), id);
        return ResponseEntity.noContent().build();
    }

    @Schema(description = "条目分页响应")
    public record EntryPageResponse(
        @Schema(description = "当前页条目摘要") List<EntrySummary> items,
        @Schema(description = "下一页 opaque 游标；没有更多数据时为 null") String nextCursor) {
    }

    @Schema(description = "条目详情响应")
    public record EntryResponse(
        @Schema(description = "条目元数据与正文状态") EntryDetailView entry) {
    }

    @Schema(description = "正文抓取重试响应")
    public record RetryResponse(
        @Schema(description = "重试后条目正文状态与可用内容") ArticleContentView content) {
    }

    @Schema(description = "收藏状态响应")
    public record FavoriteResponse(
        @Schema(description = "条目主键", format = "uuid") UUID entryId,
        @Schema(description = "设置后的收藏状态") boolean favorite) {
    }
}
