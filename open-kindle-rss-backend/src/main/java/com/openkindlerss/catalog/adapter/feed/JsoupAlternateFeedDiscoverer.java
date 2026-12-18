package com.openkindlerss.catalog.adapter.feed;

import com.openkindlerss.catalog.application.AlternateFeedDiscoverer;
import com.openkindlerss.config.FeedFetchProperties;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

/**
 * 使用 Jsoup 从 HTML {@code <link rel="alternate">} 中发现候选 Feed 地址。
 *
 * <p>只解析已由抓取器限制大小的响应体，不执行脚本、不加载外部资源；候选地址只做绝对化，
 * 是否公网可达仍由调用方通过 URL 策略和抓取器校验。
 */
@Component
public class JsoupAlternateFeedDiscoverer implements AlternateFeedDiscoverer {

    private static final Set<String> FEED_LINK_TYPES = Set.of(
            "application/rss+xml",
            "application/atom+xml",
            "application/rdf+xml",
            "application/xml",
            "text/xml");

    private final FeedFetchProperties properties;

    public JsoupAlternateFeedDiscoverer(FeedFetchProperties properties) {
        this.properties = properties;
    }

    @Override
    public List<URI> discover(URI pageUri, byte[] body) {
        if (body == null || body.length == 0 || properties.getMaxAlternateFeeds() == 0) {
            return List.of();
        }
        Document document;
        try {
            document = Jsoup.parse(new ByteArrayInputStream(body), null, pageUri.toString());
        } catch (java.io.IOException exception) {
            return List.of();
        }
        List<URI> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Element link : document.select("link[href]")) {
            if (result.size() >= properties.getMaxAlternateFeeds()) {
                break;
            }
            String rel = link.attr("rel").toLowerCase(Locale.ROOT);
            if (!rel.contains("alternate")) {
                continue;
            }
            String type = link.attr("type").toLowerCase(Locale.ROOT);
            if (!FEED_LINK_TYPES.contains(type)) {
                continue;
            }
            String href = link.attr("href").strip();
            if (href.isEmpty()) {
                continue;
            }
            try {
                URI resolved = pageUri.resolve(href);
                String scheme = resolved.getScheme() == null
                        ? ""
                        : resolved.getScheme().toLowerCase(Locale.ROOT);
                if (!("http".equals(scheme) || "https".equals(scheme))) {
                    continue;
                }
                if (seen.add(resolved.toString())) {
                    result.add(resolved);
                }
            } catch (IllegalArgumentException exception) {
                // 忽略畸形链接，继续检查其他候选。
            }
        }
        return result;
    }
}
