package com.openkindlerss.epub.application;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * 单个投递批次对应的 EPUB 书稿输入。
 *
 * <p>书稿只由批次不可变字段与条目快照组成；生成时间、标题和标识均由这些稳定字段派生，
 * 保证同一批次重复构建得到语义一致且哈希稳定的产物。
 *
 * @param batchId     批次 ID，用于稳定 identifier 与文件名后缀
 * @param createdAt   批次创建时间（UTC），用于稳定的 dcterms:modified
 * @param windowStart 投递窗口起点（UTC）
 * @param windowEnd   投递窗口终点（UTC，不含）
 * @param timezone    计算窗口使用的 IANA 时区，用于生成可读日期标题与文件名
 * @param articles    不可变文章快照列表，按 ordinal 升序
 * @author zhangjie
 */
public record EpubBook(
    UUID batchId,
    Instant createdAt,
    Instant windowStart,
    Instant windowEnd,
    String timezone,
    List<EpubArticle> articles) {

    public EpubBook {
        if (batchId == null || createdAt == null || windowStart == null || windowEnd == null) {
            throw new IllegalArgumentException("Epub book required timestamps must not be null");
        }
        if (!windowEnd.isAfter(windowStart)) {
            throw new IllegalArgumentException("Epub book window must end after it starts");
        }
        if (timezone == null || timezone.isBlank()) {
            throw new IllegalArgumentException("Epub book timezone must not be blank");
        }
        try {
            ZoneId.of(timezone);
        } catch (DateTimeParseException exception) {
            throw new IllegalArgumentException("Epub book timezone must be a valid IANA zone");
        }
        if (articles == null) {
            throw new IllegalArgumentException("Epub book articles must not be null");
        }
        List<EpubArticle> sorted = articles.stream()
            .sorted(Comparator.comparingInt(EpubArticle::ordinal))
            .toList();
        for (int index = 1; index < sorted.size(); index++) {
            if (sorted.get(index - 1).ordinal() == sorted.get(index).ordinal()) {
                throw new IllegalArgumentException("Epub article ordinals must be unique");
            }
        }
        articles = List.copyOf(sorted);
    }

    @Override
    public String toString() {
        // 不输出正文快照与文章内容，只保留批次标识与条目数量。
        return "EpubBook[batchId=" + batchId
            + ", createdAt=" + createdAt
            + ", windowStart=" + windowStart
            + ", windowEnd=" + windowEnd
            + ", timezone=" + timezone
            + ", articleCount=" + articles.size() + "]";
    }
}
