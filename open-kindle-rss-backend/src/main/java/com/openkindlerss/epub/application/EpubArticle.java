package com.openkindlerss.epub.application;

import java.time.Instant;
import java.util.List;

/**
 * EPUB 中单篇文章的不可变输入快照。
 *
 * <p>由投递批次条目快照映射而来；{@code content} 在 {@code FULL_TEXT} 时为净化 HTML，
 * 在 {@code SUMMARY} 时为纯文本摘要。领域对象不依赖 delivery 模块，避免模块循环依赖。
 * {@code images} 仅对 {@code FULL_TEXT} 内容有效，按快照顺序提供可嵌入的本地图片。
 *
 * @param ordinal       批次内顺序号，从 0 开始且在同一本书中唯一
 * @param title         标题快照，可空或空白
 * @param author        作者快照，可空
 * @param sourceTitle   来源标题快照，可空
 * @param url           原文链接快照，可空
 * @param publishedAt   发布时间快照，可空
 * @param content       内容快照，非空
 * @param contentSource 内容来源
 * @param images        文章可嵌入图片快照，非空列表元素
 * @author zhangjie
 */
public record EpubArticle(
    int ordinal,
    String title,
    String author,
    String sourceTitle,
    String url,
    Instant publishedAt,
    String content,
    EpubContentSource contentSource,
    List<EpubImage> images) {

    public EpubArticle {
        if (ordinal < 0) {
            throw new IllegalArgumentException("Epub article ordinal must not be negative");
        }
        if (content == null || contentSource == null) {
            throw new IllegalArgumentException("Epub article content and source must not be null");
        }
        images = images == null ? List.of() : List.copyOf(images);
        if (contentSource == EpubContentSource.SUMMARY && !images.isEmpty()) {
            throw new IllegalArgumentException("Summary article must not contain images");
        }
    }

    /** 兼容无图片文章的构造器。 */
    public EpubArticle(
        int ordinal,
        String title,
        String author,
        String sourceTitle,
        String url,
        Instant publishedAt,
        String content,
        EpubContentSource contentSource) {
        this(ordinal, title, author, sourceTitle, url, publishedAt, content, contentSource,
            List.of());
    }

    @Override
    public String toString() {
        // 快照内容可能包含用户正文，日志字符串不输出完整内容。
        return "EpubArticle[ordinal=" + ordinal
            + ", title=" + title
            + ", contentSource=" + contentSource
            + ", contentChars=" + content.codePointCount(0, content.length())
            + ", images=" + images.size() + "]";
    }
}
