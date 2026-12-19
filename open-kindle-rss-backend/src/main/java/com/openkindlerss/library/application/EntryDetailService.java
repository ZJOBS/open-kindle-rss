package com.openkindlerss.library.application;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.content.application.ArticleContentService;
import com.openkindlerss.content.application.ArticleContentView;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 条目详情与正文重试应用服务。
 *
 * <p>读取条目及重试正文前都先验证当前用户通过订阅或收藏可见该条目；他人条目统一返回 404，
 * 不泄露条目是否存在。正文 HTML 只返回净化后的版本，原始 HTML 不进入 API。
 *
 * @author zhangjie
 */
@Service
public class EntryDetailService {

    private final EntryQueryStore entries;
    private final ArticleContentService contentService;

    public EntryDetailService(EntryQueryStore entries, ArticleContentService contentService) {
        this.entries = entries;
        this.contentService = contentService;
    }

    /**
     * 返回当前用户可见条目的元数据与正文状态。
     */
    public EntryDetailView get(UUID userId, UUID entryId) {
        EntrySummary entry = entries.findVisible(userId, entryId)
            .orElseThrow(EntryDetailService::entryNotFound);
        ArticleContentView content = contentService.getForEntry(entryId);
        return toView(entry, content);
    }

    /**
     * 请求重试当前用户可见条目的正文抓取，返回重置后的正文状态。
     */
    public ArticleContentView retryContent(UUID userId, UUID entryId) {
        if (entries.findVisible(userId, entryId).isEmpty()) {
            throw entryNotFound();
        }
        return contentService.retryForEntry(entryId);
    }

    private static EntryDetailView toView(EntrySummary entry, ArticleContentView content) {
        return new EntryDetailView(
            entry.id(),
            entry.feedSourceId(),
            entry.sourceTitle(),
            entry.sourceSiteUrl(),
            entry.title(),
            entry.author(),
            entry.summary(),
            entry.canonicalUrl(),
            entry.publishedAt(),
            entry.firstSeenAt(),
            entry.lastSeenAt(),
            entry.favorite(),
            content);
    }

    private static ApiException entryNotFound() {
        return new ApiException(
            HttpStatus.NOT_FOUND, "ENTRY_NOT_FOUND", "Entry was not found.", false);
    }
}
