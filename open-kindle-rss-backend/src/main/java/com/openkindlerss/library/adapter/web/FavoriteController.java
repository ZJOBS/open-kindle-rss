package com.openkindlerss.library.adapter.web;

import com.openkindlerss.identity.application.AuthenticatedSession;
import com.openkindlerss.library.application.EntryListService;
import com.openkindlerss.library.application.EntryPage;
import com.openkindlerss.library.application.EntrySummary;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 当前用户收藏列表 API。
 *
 * <p>只返回会话用户自己的收藏关系，按收藏时间倒序分页；不暴露其他用户的收藏状态。
 *
 * @author zhangjie
 */
@RestController
@RequestMapping("/api/v1/favorites")
@Tag(name = "收藏", description = "当前用户收藏条目列表")
public class FavoriteController {

    private final EntryListService entryListService;

    public FavoriteController(EntryListService entryListService) {
        this.entryListService = entryListService;
    }

    @GetMapping
    @Operation(
        operationId = "listFavorites",
        summary = "列出当前用户收藏条目",
        description = "按收藏时间倒序游标分页返回当前用户自己的收藏，不暴露其他用户收藏状态。")
    FavoritePageResponse list(
        AuthenticatedSession session,
        @Parameter(description = "每页数量上限；缺省使用服务端默认值")
        @RequestParam(required = false) Integer limit,
        @Parameter(description = "上一页返回的 opaque 游标；首页不传")
        @RequestParam(required = false) String cursor) {
        EntryPage page = entryListService.listFavorites(session.userId(), limit, cursor);
        return new FavoritePageResponse(page.items(), page.nextCursor());
    }

    @Schema(description = "收藏条目分页响应")
    public record FavoritePageResponse(
        @Schema(description = "当前页收藏条目摘要") List<EntrySummary> items,
        @Schema(description = "下一页 opaque 游标；没有更多数据时为 null") String nextCursor) {
    }
}
