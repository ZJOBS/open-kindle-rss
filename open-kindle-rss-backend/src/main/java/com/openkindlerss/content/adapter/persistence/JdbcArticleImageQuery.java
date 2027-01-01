package com.openkindlerss.content.adapter.persistence;

import com.openkindlerss.content.application.ArticleImage;
import com.openkindlerss.content.application.ArticleImageQuery;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 正文图片只读 JDBC 查询适配器。
 *
 * <p>仅读取 {@code app.article_image} 中已经过抓取阶段校验并重新编码的图片；结果按
 * {@code image_ordinal} 稳定排序，不访问网络。
 *
 * @author zhangjie
 */
@Component
public class JdbcArticleImageQuery implements ArticleImageQuery {

    private final JdbcTemplate jdbcTemplate;

    public JdbcArticleImageQuery(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Map<UUID, List<ArticleImage>> findByEntryIds(Collection<UUID> entryIds) {
        if (entryIds == null || entryIds.isEmpty()) {
            return Map.of();
        }
        List<UUID> ids = List.copyOf(entryIds);
        String placeholders = String.join(",", ids.stream().map(id -> "?").toList());
        Map<UUID, List<ArticleImage>> grouped = new LinkedHashMap<>();
        jdbcTemplate.query(
            "SELECT feed_entry_id, source_url, content_hash, media_type, width, height, payload "
                + "FROM app.article_image WHERE feed_entry_id IN (" + placeholders + ") "
                + "ORDER BY feed_entry_id, image_ordinal",
            rs -> {
                UUID entryId = rs.getObject("feed_entry_id", UUID.class);
                ArticleImage image = new ArticleImage(
                    rs.getString("source_url"),
                    rs.getString("content_hash"),
                    rs.getString("media_type"),
                    rs.getInt("width"),
                    rs.getInt("height"),
                    rs.getBytes("payload"));
                grouped.computeIfAbsent(entryId, key -> new ArrayList<>()).add(image);
            },
            ids.toArray());
        Map<UUID, List<ArticleImage>> immutable = new LinkedHashMap<>();
        for (Map.Entry<UUID, List<ArticleImage>> entry : grouped.entrySet()) {
            immutable.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return Map.copyOf(immutable);
    }
}
