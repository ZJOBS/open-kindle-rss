package com.openkindlerss.library.adapter.web;

import com.openkindlerss.content.application.ArticleContentView;
import com.openkindlerss.identity.application.AuthenticatedSession;
import com.openkindlerss.library.application.EntryDetailService;
import com.openkindlerss.library.application.EntryDetailView;

import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 条目详情与正文重试 API。
 *
 * <p>所有端点由全局认证拦截器保护；写端点受 CSRF 校验。条目可见性与越权判断由
 * {@link EntryDetailService} 统一处理，不存在或不可见时返回 404。
 *
 * @author zhangjie
 */
@RestController
@RequestMapping("/api/v1/entries")
public class EntryController {

    private final EntryDetailService entryDetailService;

    public EntryController(EntryDetailService entryDetailService) {
        this.entryDetailService = entryDetailService;
    }

    @GetMapping("/{id}")
    EntryResponse detail(AuthenticatedSession session, @PathVariable UUID id) {
        return new EntryResponse(entryDetailService.get(session.userId(), id));
    }

    @PostMapping("/{id}/content/retry")
    RetryResponse retryContent(AuthenticatedSession session, @PathVariable UUID id) {
        return new RetryResponse(entryDetailService.retryContent(session.userId(), id));
    }

    public record EntryResponse(EntryDetailView entry) {
    }

    public record RetryResponse(ArticleContentView content) {
    }
}
