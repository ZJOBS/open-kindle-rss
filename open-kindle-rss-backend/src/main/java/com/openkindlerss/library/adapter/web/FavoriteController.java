package com.openkindlerss.library.adapter.web;

import com.openkindlerss.identity.application.AuthenticatedSession;
import com.openkindlerss.library.application.EntryListService;
import com.openkindlerss.library.application.EntryPage;
import com.openkindlerss.library.application.EntrySummary;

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
public class FavoriteController {

    private final EntryListService entryListService;

    public FavoriteController(EntryListService entryListService) {
        this.entryListService = entryListService;
    }

    @GetMapping
    FavoritePageResponse list(
        AuthenticatedSession session,
        @RequestParam(required = false) Integer limit,
        @RequestParam(required = false) String cursor) {
        EntryPage page = entryListService.listFavorites(session.userId(), limit, cursor);
        return new FavoritePageResponse(page.items(), page.nextCursor());
    }

    public record FavoritePageResponse(List<EntrySummary> items, String nextCursor) {
    }
}
