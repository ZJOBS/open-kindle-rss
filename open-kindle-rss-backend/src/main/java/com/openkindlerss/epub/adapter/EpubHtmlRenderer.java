package com.openkindlerss.epub.adapter;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;

/**
 * 将批次快照正文或摘要转换为安全的 XHTML 片段。
 *
 * <p>快照 HTML 仍按不可信输入处理：只重新输出白名单语义元素和安全 http/https 链接，
 * 丢弃脚本、事件属性、内联样式、表单与嵌入内容；仅当图片原始地址与批次快照已验证图片
 * 精确匹配时改写为本地 EPUB 资源，否则统一输出可读占位文本，生成阶段不访问网络。
 * 每个输出片段自身是平衡的 XML 片段，并可被按块拆分到多个章节文件。
 *
 * @author zhangjie
 */
final class EpubHtmlRenderer {

    private static final Set<String> DROPPED_ELEMENTS = Set.of(
        "script", "style", "noscript", "iframe", "frame", "frameset", "object", "embed",
        "form", "input", "button", "textarea", "select", "option", "link", "meta",
        "base", "svg", "math", "template", "audio", "video", "source", "track",
        "canvas", "picture");

    private static final Set<String> ALLOWED_ELEMENTS = Set.of(
        "a", "b", "strong", "i", "em", "u", "s", "del", "ins", "sub", "sup", "mark",
        "small", "p", "br", "hr", "h1", "h2", "h3", "h4", "h5", "h6",
        "ul", "ol", "li", "blockquote", "pre", "code",
        "table", "thead", "tbody", "tfoot", "tr", "th", "td", "caption",
        "figure", "figcaption", "div", "span", "dl", "dt", "dd");

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private EpubHtmlRenderer() {
    }

    /**
     * 渲染 {@code FULL_TEXT} 快照 HTML 为安全 XHTML 片段列表；无本地图片映射时图片显示占位文本。
     */
    static List<String> renderFullText(String html, String emptyNotice) {
        return renderFullText(html, emptyNotice, Map.of());
    }

    /**
     * 渲染 {@code FULL_TEXT} 快照 HTML 为安全 XHTML 片段列表。
     *
     * @param embeddedImages 原始图片绝对地址到章节内本地相对路径（如 {@code ../images/<hash>.png}）的映射
     */
    static List<String> renderFullText(
        String html, String emptyNotice, Map<String, String> embeddedImages) {
        Map<String, String> images = embeddedImages == null ? Map.of() : embeddedImages;
        Document document = Jsoup.parseBodyFragment(html == null ? "" : html);
        document.outputSettings().prettyPrint(false);
        List<String> blocks = new ArrayList<>();
        for (Node node : document.body().childNodes()) {
            if (node instanceof TextNode textNode) {
                String text = EpubXml.clean(textNode.getWholeText()).strip();
                if (!text.isEmpty()) {
                    blocks.add("<p>" + EpubXml.escape(text) + "</p>");
                }
            } else if (node instanceof Element element) {
                String rendered = renderNode(element, images);
                if (!rendered.isBlank()) {
                    blocks.add(rendered);
                }
            }
        }
        if (blocks.isEmpty()) {
            blocks.add("<p class=\"content-notice\">" + EpubXml.escape(emptyNotice) + "</p>");
        }
        return blocks;
    }

    /**
     * 将 {@code SUMMARY} 纯文本摘要渲染为安全段落列表，移除可能混入的 HTML 标签。
     */
    static List<String> renderSummary(String summary, String emptyNotice) {
        Document document = Jsoup.parseBodyFragment(summary == null ? "" : summary);
        document.outputSettings().prettyPrint(false);
        for (String selector : DROPPED_ELEMENTS) {
            document.select(selector).remove();
        }
        String text = EpubXml.clean(document.body().wholeText());
        List<String> blocks = new ArrayList<>();
        for (String line : text.split("\\R", -1)) {
            String stripped = line.strip();
            if (!stripped.isEmpty()) {
                blocks.add("<p>" + EpubXml.escape(stripped) + "</p>");
            }
        }
        if (blocks.isEmpty()) {
            blocks.add("<p class=\"content-notice\">" + EpubXml.escape(emptyNotice) + "</p>");
        }
        return blocks;
    }

    /**
     * 校验并返回仅允许 http/https 且包含主机名的链接；非法链接返回 null。
     */
    static String safeHttpUrl(String raw) {
        if (raw == null) {
            return null;
        }
        for (int index = 0; index < raw.length(); index++) {
            char ch = raw.charAt(index);
            if (Character.isISOControl(ch) || Character.isWhitespace(ch) || ch == '\\') {
                return null;
            }
        }
        String value = raw.strip();
        if (value.isEmpty() || value.length() > 2048) {
            return null;
        }
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme();
            if (scheme == null
                || (!"http".equals(scheme.toLowerCase(Locale.ROOT))
                    && !"https".equals(scheme.toLowerCase(Locale.ROOT)))) {
                return null;
            }
            if (uri.getHost() == null || uri.getHost().isBlank()) {
                return null;
            }
            return value;
        } catch (URISyntaxException exception) {
            return null;
        }
    }

    /**
     * 清理并规范化短文本；空白返回 null。
     */
    static String cleanOptional(String value) {
        if (value == null) {
            return null;
        }
        String cleaned = EpubXml.clean(value).replaceAll("[\\r\\n\\t]+", " ").strip();
        return cleaned.isEmpty() ? null : cleaned;
    }

    static String normalizeWhitespace(String value) {
        return WHITESPACE.matcher(value).replaceAll(" ");
    }

    private static String renderNode(Node node, Map<String, String> embeddedImages) {
        if (node instanceof TextNode textNode) {
            return EpubXml.escape(textNode.getWholeText());
        }
        if (!(node instanceof Element element)) {
            return "";
        }
        String tag = element.normalName().toLowerCase(Locale.ROOT);
        if (DROPPED_ELEMENTS.contains(tag)) {
            return "";
        }
        if ("img".equals(tag)) {
            return renderImage(element, embeddedImages);
        }
        if ("br".equals(tag)) {
            return "<br/>";
        }
        if ("hr".equals(tag)) {
            return "<hr/>";
        }
        if ("a".equals(tag)) {
            String inner = renderChildren(element, embeddedImages);
            String href = safeHttpUrl(element.attr("href"));
            if (href == null) {
                return inner;
            }
            return "<a href=\"" + EpubXml.escape(href)
                + "\" rel=\"nofollow noopener noreferrer\">" + inner + "</a>";
        }
        if (!ALLOWED_ELEMENTS.contains(tag)) {
            return renderChildren(element, embeddedImages);
        }
        if ("ul".equals(tag) || "ol".equals(tag)) {
            return renderList(element, tag, embeddedImages);
        }
        StringBuilder builder = new StringBuilder();
        builder.append('<').append(tag);
        if ("th".equals(tag) || "td".equals(tag)) {
            appendSpanAttribute(builder, element, "colspan");
            appendSpanAttribute(builder, element, "rowspan");
        }
        builder.append('>');
        builder.append(renderChildren(element, embeddedImages));
        builder.append("</").append(tag).append('>');
        return builder.toString();
    }

    /**
     * 列表只允许直接包含 {@code li} 子元素；将文本或非法子元素归并到 {@code li} 内，
     * 丢弃空白与空元素，避免生成 EPUBCheck 拒绝的 XHTML 结构。
     */
    private static String renderList(
        Element list, String tag, Map<String, String> embeddedImages) {
        StringBuilder builder = new StringBuilder();
        builder.append('<').append(tag).append('>');
        for (Node child : list.childNodes()) {
            if (child instanceof Element element
                && "li".equals(element.normalName().toLowerCase(Locale.ROOT))) {
                builder.append(renderNode(element, embeddedImages));
                continue;
            }
            String rendered = renderNode(child, embeddedImages);
            if (rendered.isBlank()) {
                continue;
            }
            builder.append("<li>").append(rendered).append("</li>");
        }
        builder.append("</").append(tag).append('>');
        return builder.toString();
    }

    private static String renderImage(Element image, Map<String, String> embeddedImages) {
        String alt = cleanOptional(image.attr("alt"));
        if (alt == null) {
            alt = cleanOptional(image.attr("title"));
        }
        String sourceUrl = image.attr("src");
        String localSrc = embeddedImages.get(sourceUrl);
        if (localSrc != null && safeHttpUrl(sourceUrl) != null) {
            String altText = alt == null ? "正文图片" : alt;
            return "<img src=\"" + EpubXml.escape(localSrc)
                + "\" alt=\"" + EpubXml.escape(altText) + "\"/>";
        }
        if (alt == null) {
            alt = "未嵌入图片";
        }
        return "<span class=\"image-placeholder\">[图片：" + EpubXml.escape(alt) + "]</span>";
    }

    private static void appendSpanAttribute(StringBuilder builder, Element element, String name) {
        String raw = element.attr(name);
        if (raw == null || raw.isBlank()) {
            return;
        }
        try {
            int value = Integer.parseInt(raw.strip());
            if (value >= 1 && value <= 100) {
                builder.append(' ').append(name).append("=\"").append(value).append('"');
            }
        } catch (NumberFormatException exception) {
            // 非法表格跨度直接忽略，保留单元格内容。
        }
    }

    private static String renderChildren(Element element, Map<String, String> embeddedImages) {
        StringBuilder builder = new StringBuilder();
        for (Node child : element.childNodes()) {
            builder.append(renderNode(child, embeddedImages));
        }
        return builder.toString();
    }
}
