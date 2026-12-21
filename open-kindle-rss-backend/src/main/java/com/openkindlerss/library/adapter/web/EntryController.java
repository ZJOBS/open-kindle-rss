package com.openkindlerss.library.adapter.web;

import com.openkindlerss.content.application.ArticleContentView;
import com.openkindlerss.identity.application.AuthenticatedSession;
import com.openkindlerss.library.application.EntryDetailService;
import com.openkindlerss.library.application.EntryDetailView;
import com.openkindlerss.library.application.EntryListService;
import com.openkindlerss.library.application.EntryPage;
import com.openkindlerss.library.application.EntrySummary;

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
public class EntryController {

    private final EntryDetailService entryDetailService;
    private final EntryListService entryListService;

    public EntryController(
        EntryDetailService entryDetailService, EntryListService entryListService) {
        this.entryDetailService = entryDetailService;
        this.entryListService = entryListService;
    }

    @GetMapping
    EntryPageResponse list(
        AuthenticatedSession session,
        @RequestParam(required = false) String query,
        @RequestParam(required = false) UUID feedSourceId,
        @RequestParam(required = false) String from,
        @RequestParam(required = false) String to,
        @RequestParam(required = false) Boolean favorite,
        @RequestParam(required = false) Integer limit,
        @RequestParam(required = false) String cursor) {
        EntryPage page = entryListService.list(
            session.userId(), query, feedSourceId, from, to, favorite, limit, cursor);
        return new EntryPageResponse(page.items(), page.nextCursor());
    }

    @GetMapping("/{id}")
    EntryResponse detail(AuthenticatedSession session, @PathVariable UUID id) {
        return new EntryResponse(entryDetailService.get(session.userId(), id));
    }

    @PostMapping("/{id}/content/retry")
    RetryResponse retryContent(AuthenticatedSession session, @PathVariable UUID id) {
        return new RetryResponse(entryDetailService.retryContent(session.userId(), id));
    }

    @PutMapping("/{id}/favorite")
    FavoriteResponse favorite(AuthenticatedSession session, @PathVariable UUID id) {
        entryListService.addFavorite(session.userId(), id);
        return new FavoriteResponse(id, true);
    }

    @DeleteMapping("/{id}/favorite")
    ResponseEntity<Void> unfavorite(AuthenticatedSession session, @PathVariable UUID id) {
        entryListService.removeFavorite(session.userId(), id);
        return ResponseEntity.noContent().build();
    }

    public record EntryPageResponse(List<EntrySummary> items, String nextCursor) {
    }

    public record EntryResponse(EntryDetailView entry) {
    }

    public record RetryResponse(ArticleContentView content) {
    }

    public record FavoriteResponse(UUID entryId, boolean favorite) {
    }
}
