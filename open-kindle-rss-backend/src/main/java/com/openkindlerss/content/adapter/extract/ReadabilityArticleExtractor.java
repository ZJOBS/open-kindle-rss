package com.openkindlerss.content.adapter.extract;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.ContentFetchProperties;
import com.openkindlerss.content.application.ArticleExtractor;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.util.Optional;

import net.dankito.readability4j.Article;
import net.dankito.readability4j.Readability4J;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.safety.Safelist;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * 基于 Readability4J 的正文提取与 Jsoup allowlist 净化器。
 *
 * <p>原始 HTML 作为不可信输入处理：先移除脚本、样式、表单、嵌入框、SVG/MathML 与 base 标签，
 * 再由 Readability4J 提取正文，最后使用仅允许语义元素与安全协议的 Safelist 净化；
 * 净化后的 HTML 中不保留事件属性、内联样式、脚本或危险 URL。
 *
 * @author zhangjie
 */
@Component
public class ReadabilityArticleExtractor implements ArticleExtractor {

    static final String EXTRACTOR_NAME = "readability4j+jsoup";
    private static final String[] REMOVED_ELEMENTS = {
        "script", "style", "noscript", "iframe", "frame", "frameset", "object", "embed",
        "form", "input", "button", "textarea", "select", "option", "link", "meta",
        "base", "svg", "math"
    };
    private static final Safelist SAFELIST = new Safelist()
        .addTags(
            "a", "b", "strong", "i", "em", "u", "s", "del", "ins", "sub", "sup", "mark",
            "small", "p", "br", "hr", "h1", "h2", "h3", "h4", "h5", "h6",
            "ul", "ol", "li", "blockquote", "pre", "code",
            "table", "thead", "tbody", "tfoot", "tr", "th", "td", "caption",
            "figure", "figcaption", "img", "div", "span")
        .addAttributes("a", "href", "title")
        .addAttributes("img", "src", "alt", "title", "width", "height")
        .addAttributes("th", "colspan", "rowspan")
        .addAttributes("td", "colspan", "rowspan")
        .addProtocols("a", "href", "http", "https")
        .addProtocols("img", "src", "http", "https");

    private final ContentFetchProperties properties;

    public ReadabilityArticleExtractor(ContentFetchProperties properties) {
        this.properties = properties;
    }

    @Override
    public Optional<ExtractedArticle> extract(URI baseUri, byte[] html) {
        if (html == null || html.length == 0) {
            return Optional.empty();
        }
        Document document;
        try {
            document = Jsoup.parse(
                new ByteArrayInputStream(html), null, baseUri == null ? "" : baseUri.toString());
        } catch (IOException exception) {
            return Optional.empty();
        }
        for (String selector : REMOVED_ELEMENTS) {
            document.select(selector).remove();
        }
        if (document.getAllElements().size() > properties.getMaxDomNodes()) {
            throw new ApiException(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "ARTICLE_TOO_LARGE",
                "Article document has too many elements.",
                false);
        }
        Article article = new Readability4J(
            baseUri == null ? "" : baseUri.toString(), document).parse();
        Element content = article.getArticleContent();
        if (content == null) {
            return Optional.empty();
        }
        String sanitized = Jsoup.clean(
            content.html(),
            baseUri == null ? "" : baseUri.toString(),
            SAFELIST,
            new Document.OutputSettings().prettyPrint(false));
        if (sanitized.length() > properties.getMaxSanitizedChars()) {
            throw new ApiException(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "ARTICLE_TOO_LARGE",
                "Extracted article is too large.",
                false);
        }
        Document sanitizedDocument = Jsoup.parse(sanitized);
        sanitizedDocument.select("a[href]").attr("rel", "nofollow noopener noreferrer");
        sanitized = sanitizedDocument.body().html();

        String plainText = Jsoup.parse(sanitized).text().strip();
        if (plainText.length() > properties.getMaxPlainTextChars()) {
            plainText = plainText.substring(0, properties.getMaxPlainTextChars());
        }
        if (plainText.length() < properties.getMinTextLength()) {
            return Optional.empty();
        }
        return Optional.of(new ExtractedArticle(sanitized, plainText, EXTRACTOR_NAME));
    }
}
