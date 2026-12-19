package com.openkindlerss.content.adapter.extract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.ContentFetchProperties;
import com.openkindlerss.content.application.ArticleExtractor;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import org.junit.jupiter.api.Test;

class ReadabilityArticleExtractorTest {

    private static final URI BASE_URI = URI.create("https://articles.example.test/posts/1");

    @Test
    void extractsReadableContentAndRemovesActiveContent() {
        ContentFetchProperties properties = properties(20, 100_000);
        ReadabilityArticleExtractor extractor = new ReadabilityArticleExtractor(properties);
        String html = """
            <!doctype html>
            <html>
            <head>
              <title>测试文章</title>
              <script>alert('xss')</script>
              <style>body { color: red; }</style>
            </head>
            <body>
              <nav>站点导航</nav>
              <div id="content">
                <h1>文章标题</h1>
                <p>这是第一段正文，包含足够多的文字用于通过可读性提取和最小长度检查。</p>
                <p>第二段正文继续介绍内容，包含
                  <a href="/related" onclick="alert(1)">相关链接</a>
                  和一张图片 <img src="/pic.png" alt="示意图" onerror="alert(2)">。
                </p>
                <table><tr><th>列</th><td>值</td></tr></table>
                <form><input value="secret"></form>
                <iframe src="https://evil.example.test/frame"></iframe>
                <p><a href="javascript:alert(1)">危险链接</a></p>
              </div>
            </body>
            </html>
            """;

        Optional<ArticleExtractor.ExtractedArticle> result =
            extractor.extract(BASE_URI, html.getBytes(StandardCharsets.UTF_8));

        assertThat(result).isPresent();
        ArticleExtractor.ExtractedArticle article = result.get();
        assertThat(article.extractorName()).isEqualTo("readability4j+jsoup");
        assertThat(article.sanitizedHtml())
            .contains("<p>")
            .contains("https://articles.example.test/related")
            .contains("https://articles.example.test/pic.png")
            .contains("rel=\"nofollow noopener noreferrer\"")
            .doesNotContain("script")
            .doesNotContain("alert('xss')")
            .doesNotContain("onclick")
            .doesNotContain("onerror")
            .doesNotContain("javascript:")
            .doesNotContain("<form")
            .doesNotContain("<input")
            .doesNotContain("<iframe")
            .doesNotContain("style=");
        assertThat(article.plainText())
            .contains("这是第一段正文")
            .contains("第二段正文")
            .doesNotContain("alert")
            .doesNotContain("站点导航");
    }

    @Test
    void returnsEmptyWhenContentIsMissingOrTooShort() {
        ReadabilityArticleExtractor extractor =
            new ReadabilityArticleExtractor(properties(200, 100_000));

        assertThat(extractor.extract(BASE_URI, new byte[0])).isEmpty();
        assertThat(extractor.extract(
            BASE_URI,
            "<html><body><p>short</p></body></html>".getBytes(StandardCharsets.UTF_8)))
            .isEmpty();
    }

    @Test
    void rejectsOversizedSanitizedHtml() {
        ReadabilityArticleExtractor extractor = new ReadabilityArticleExtractor(
            properties(20, 1_000));
        String longText = "很长的正文内容用于触发大小限制。".repeat(200);
        String html = "<html><body><article><p>" + longText + "</p></article></body></html>";

        assertThatThrownBy(() -> extractor.extract(
            BASE_URI, html.getBytes(StandardCharsets.UTF_8)))
            .isInstanceOf(ApiException.class)
            .extracting(exception -> ((ApiException) exception).getCode())
            .isEqualTo("ARTICLE_TOO_LARGE");
    }

    @Test
    void rejectsTooManyDomNodesBeforeExtraction() {
        ContentFetchProperties properties = properties(20, 100_000);
        properties.setMaxDomNodes(100);
        ReadabilityArticleExtractor extractor = new ReadabilityArticleExtractor(properties);
        String html = "<html><body>"
            + "<p>这是用于触发 DOM 节点上限的正文段落。</p>".repeat(120)
            + "</body></html>";

        assertThatThrownBy(() -> extractor.extract(
            BASE_URI, html.getBytes(StandardCharsets.UTF_8)))
            .isInstanceOf(ApiException.class)
            .extracting(exception -> ((ApiException) exception).getCode())
            .isEqualTo("ARTICLE_TOO_LARGE");
    }

    private static ContentFetchProperties properties(int minTextLength, int maxSanitizedChars) {
        ContentFetchProperties properties = new ContentFetchProperties();
        properties.setMinTextLength(minTextLength);
        properties.setMaxSanitizedChars(maxSanitizedChars);
        properties.setMaxPlainTextChars(100_000);
        properties.setMaxDomNodes(50_000);
        return properties;
    }
}
