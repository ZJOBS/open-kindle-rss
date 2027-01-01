package com.openkindlerss.epub.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openkindlerss.config.DeliveryProperties;
import com.openkindlerss.config.EpubProperties;
import com.openkindlerss.epub.application.EpubArticle;
import com.openkindlerss.epub.application.EpubArtifact;
import com.openkindlerss.epub.application.EpubBook;
import com.openkindlerss.epub.application.EpubBuildException;
import com.openkindlerss.epub.application.EpubContentSource;
import com.openkindlerss.epub.application.EpubImage;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

/**
 * EPUB 3 生成器单元测试：结构、元数据、安全净化、摘要回退、空标题、分章、限制与字节重现。
 */
class DefaultEpubGeneratorTest {

    private static final UUID BATCH_ID = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final Instant CREATED_AT = Instant.parse("2026-06-21T08:30:15.987Z");
    private static final Instant WINDOW_START = Instant.parse("2026-06-14T12:00:00Z");
    private static final Instant WINDOW_END = Instant.parse("2026-06-15T12:00:00Z");
    private static final LocalDateTime FIXED_ZIP_TIME = LocalDateTime.of(2000, 1, 1, 0, 0, 0);

    @Test
    void generatesDeterministicEpubWithSafeMetadataAndSanitizedChapters() throws IOException {
        DeliveryProperties delivery = new DeliveryProperties();
        EpubProperties epub = new EpubProperties();
        DefaultEpubGenerator generator = new DefaultEpubGenerator(delivery, epub);

        List<EpubArticle> articles = List.of(
            new EpubArticle(
                0,
                "中文标题 <测试>",
                "作者甲",
                "来源 A",
                "https://example.test/article?a=1&b=2",
                Instant.parse("2026-06-15T10:00:00Z"),
                "<h2 onclick=\"alert(1)\">小标题</h2>"
                    + "<script>evil()</script>"
                    + "<p style=\"color:red\">正文 "
                    + "<a href=\"https://example.test/a?x=1&amp;y=2\" onmouseover=\"evil()\">链接</a> "
                    + "<a href=\"javascript:alert(1)\">坏链接</a>"
                    + "<img src=\"https://remote.test/x.png\" alt=\"远程图\" />"
                    + "<iframe src=\"https://evil.test/\">嵌入</iframe>"
                    + "<strong>加粗</strong>"
                    + "</p><p>非法\u0001字符 &amp; 实体&nbsp;结束</p>",
                EpubContentSource.FULL_TEXT),
            new EpubArticle(
                1,
                " ",
                null,
                "来源 B",
                null,
                null,
                "<p>摘要中的 <b>强调</b> 文本 &amp; 符号</p>",
                EpubContentSource.SUMMARY));
        EpubBook book = book(BATCH_ID, CREATED_AT, articles);

        EpubArtifact first = generator.generate(book);
        EpubArtifact second = generator.generate(book);

        assertThat(first.fileName()).isEqualTo("open-kindle-rss-2026-06-14-11111111.epub");
        assertThat(first.generatorVersion()).isEqualTo("epub3-java-1");
        assertThat(first.templateVersion()).isEqualTo("v7");
        assertThat(first.sizeBytes()).isEqualTo(first.bytes().length);
        assertThat(first.sha256()).isEqualTo(second.sha256());
        assertThat(first.bytes()).isEqualTo(second.bytes());

        Map<String, byte[]> entries = readZip(first.bytes());
        Map<String, ZipEntry> metadata = readZipEntries(first.bytes());
        assertThat(entries.keySet()).containsExactly(
            "mimetype",
            "META-INF/container.xml",
            "EPUB/package.opf",
            "EPUB/nav.xhtml",
            "EPUB/styles/book.css",
            "EPUB/images/cover.png",
            "EPUB/text/cover.xhtml",
            "EPUB/text/chapter-0001.xhtml",
            "EPUB/text/chapter-0002.xhtml");
        ZipEntry mimetype = metadata.get("mimetype");
        assertThat(mimetype.getMethod()).isEqualTo(ZipEntry.STORED);
        assertThat(mimetype.getExtra()).isNullOrEmpty();
        assertThat(new String(entries.get("mimetype"), StandardCharsets.US_ASCII))
            .isEqualTo("application/epub+zip");
        assertThat(mimetype.getTimeLocal()).isEqualTo(FIXED_ZIP_TIME);
        for (Map.Entry<String, ZipEntry> entry : metadata.entrySet()) {
            assertThat(entry.getValue().getTimeLocal())
                .as("ZIP entry timestamp %s", entry.getKey())
                .isEqualTo(FIXED_ZIP_TIME);
        }

        String container = utf8(entries.get("META-INF/container.xml"));
        assertThat(container).contains("full-path=\"EPUB/package.opf\"");
        String opf = utf8(entries.get("EPUB/package.opf"));
        assertThat(opf)
            .contains("version=\"3.0\"")
            .contains("<dc:identifier id=\"pub-id\">urn:uuid:" + BATCH_ID + "</dc:identifier>")
            .contains("<dc:title>Open Kindle RSS - 2026-06-14</dc:title>")
            .contains("<dc:language>zh-CN</dc:language>")
            .contains("<dc:publisher>Open Kindle RSS personal edition</dc:publisher>")
            .contains("<meta name=\"cover\" content=\"cover-image\"/>")
            .contains("<meta property=\"dcterms:modified\">2026-06-21T08:30:15Z</meta>")
            .contains("<item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/>")
            .contains("<item id=\"cover-image\" href=\"images/cover.png\" media-type=\"image/png\" properties=\"cover-image\"/>")
            .contains("<itemref idref=\"cover\"/>")
            .contains("<itemref idref=\"chapter-0001\"/>")
            .contains("<itemref idref=\"chapter-0002\"/>")
            .doesNotContain("image/svg+xml")
            .doesNotContain("cover.svg");
        String css = utf8(entries.get("EPUB/styles/book.css"));
        assertThat(css)
            .contains("body { margin: 0 5%; font-size: 1.25em; line-height: 1.6; }")
            .contains(".article-meta, .article-link, .content-notice, .article-continuation {")
            .contains("font-size: 0.9em;");
        String nav = utf8(entries.get("EPUB/nav.xhtml"));
        assertThat(nav)
            .contains("xml:lang=\"zh-CN\" lang=\"zh-CN\"")
            .contains("epub:type=\"toc\"")
            .contains(">封面</a>")
            .contains("中文标题 &lt;测试&gt;")
            .contains(">无标题</a>")
            .contains("href=\"text/chapter-0001.xhtml\"")
            .contains("epub:type=\"landmarks\"")
            .contains("epub:type=\"cover\"")
            .contains("epub:type=\"toc\"");

        String chapter1 = utf8(entries.get("EPUB/text/chapter-0001.xhtml"));
        assertThat(chapter1)
            .contains("xml:lang=\"zh-CN\" lang=\"zh-CN\"")
            .contains("<h1 class=\"article-title\">中文标题 &lt;测试&gt;</h1>")
            .contains("来源：来源 A")
            .contains("作者：作者甲")
            .contains("发布时间：2026-06-15 10:00 UTC")
            .contains("<a href=\"https://example.test/article?a=1&amp;b=2\" rel=\"nofollow noopener noreferrer\">原文链接</a>")
            .contains("<h2>小标题</h2>")
            .contains("<a href=\"https://example.test/a?x=1&amp;y=2\" rel=\"nofollow noopener noreferrer\">链接</a>")
            .contains("<span class=\"image-placeholder\">[图片：远程图]</span>")
            .contains("<strong>加粗</strong>")
            .contains("返回目录")
            .doesNotContain("script")
            .doesNotContain("evil()")
            .doesNotContain("onclick")
            .doesNotContain("style=")
            .doesNotContain("iframe")
            .doesNotContain("javascript:")
            .doesNotContain("remote.test/x.png")
            .doesNotContain("\u0001");
        assertThat(chapter1).contains("坏链接");

        String chapter2 = utf8(entries.get("EPUB/text/chapter-0002.xhtml"));
        assertThat(chapter2)
            .contains("<h1 class=\"article-title\">无标题</h1>")
            .contains("来源：来源 B")
            .contains("摘要（正文未取得）")
            .contains("<p>摘要中的 强调 文本 &amp; 符号</p>")
            .doesNotContain("原文链接")
            .doesNotContain("作者：")
            .doesNotContain("发布时间：");

        String cover = utf8(entries.get("EPUB/text/cover.xhtml"));
        assertThat(cover)
            .contains("xml:lang=\"zh-CN\" lang=\"zh-CN\"")
            .contains("src=\"../images/cover.png\"")
            .contains("alt=\"Open Kindle RSS - 2026-06-14 封面\"");
        byte[] png = entries.get("EPUB/images/cover.png");
        assertThat(png).startsWith(
            (byte) 0x89, (byte) 0x50, (byte) 0x4E, (byte) 0x47,
            (byte) 0x0D, (byte) 0x0A, (byte) 0x1A, (byte) 0x0A);
        BufferedImage coverImage = ImageIO.read(new ByteArrayInputStream(png));
        assertThat(coverImage).isNotNull();
        assertThat(coverImage.getWidth()).isEqualTo(1200);
        assertThat(coverImage.getHeight()).isEqualTo(1600);
    }

    @Test
    void embedsValidatedImagesByContentHashDeduplicatesAndKeepsPlaceholderForMissing()
        throws IOException {
        DeliveryProperties delivery = new DeliveryProperties();
        EpubProperties epub = new EpubProperties();
        DefaultEpubGenerator generator = new DefaultEpubGenerator(delivery, epub);
        byte[] pngBytes = pngBytes(6, 4);
        String hash = sha256Hex(pngBytes);
        EpubImage first = new EpubImage(
            "https://remote.test/a.png", hash, "image/png", 6, 4, pngBytes);
        EpubImage duplicate = new EpubImage(
            "https://remote.test/b.png", hash, "image/png", 6, 4, pngBytes);
        EpubArticle article = new EpubArticle(
            0,
            "图文文章",
            "作者",
            "来源",
            "https://example.test/images",
            Instant.parse("2026-06-15T10:00:00Z"),
            "<p>正文</p><img src=\"https://remote.test/a.png\" alt=\"图 A\"/>"
                + "<img src=\"https://remote.test/b.png\"/>"
                + "<img src=\"https://remote.test/missing.png\" alt=\"缺图\"/>",
            EpubContentSource.FULL_TEXT,
            List.of(first, duplicate));
        EpubBook book = book(BATCH_ID, CREATED_AT, List.of(article));

        EpubArtifact result = generator.generate(book);

        assertThat(result.templateVersion()).isEqualTo("v7");
        assertThat(result.bytes()).isEqualTo(generator.generate(book).bytes());
        Map<String, byte[]> entries = readZip(result.bytes());
        assertThat(entries)
            .containsKey("EPUB/images/" + hash + ".png");
        assertThat(entries.get("EPUB/images/" + hash + ".png")).isEqualTo(pngBytes);
        assertThat(entries.keySet().stream()
            .filter(name -> name.startsWith("EPUB/images/") && !name.endsWith("cover.png"))
            .count()).isEqualTo(1);
        String opf = utf8(entries.get("EPUB/package.opf"));
        assertThat(opf)
            .contains("<item id=\"img-" + hash + "\" href=\"images/" + hash
                + ".png\" media-type=\"image/png\"/>");
        String chapter = utf8(entries.get("EPUB/text/chapter-0001.xhtml"));
        assertThat(chapter)
            .contains("<img src=\"../images/" + hash + ".png\" alt=\"图 A\"/>")
            .contains("<img src=\"../images/" + hash + ".png\" alt=\"正文图片\"/>")
            .contains("<span class=\"image-placeholder\">[图片：缺图]</span>")
            .doesNotContain("remote.test/a.png")
            .doesNotContain("remote.test/b.png")
            .doesNotContain("remote.test/missing.png");

        // 哈希与字节不一致时生成失败，不产出指向错误资源的 manifest。
        byte[] otherBytes = pngBytes(3, 3);
        EpubImage mismatched = new EpubImage(
            "https://remote.test/x.png", hash, "image/png", 6, 4, otherBytes);
        EpubBook badBook = book(BATCH_ID, CREATED_AT, List.of(new EpubArticle(
            0, "坏图", null, null, null, null,
            "<img src=\"https://remote.test/x.png\"/>",
            EpubContentSource.FULL_TEXT, List.of(mismatched))));
        assertBuildError(generator, badBook, "EPUB_GENERATION_FAILED");

        // 图片资源同样计入 ZIP 条目上限。
        EpubProperties limited = new EpubProperties();
        limited.setMaxZipEntries(20);
        DefaultEpubGenerator limitedGenerator = new DefaultEpubGenerator(delivery, limited);
        List<EpubImage> manyImages = new ArrayList<>();
        StringBuilder manyImageHtml = new StringBuilder("<p>正文</p>");
        for (int index = 1; index <= 13; index++) {
            byte[] bytes = pngBytes(index, 1);
            String imageUrl = "https://remote.test/" + index + ".png";
            manyImages.add(new EpubImage(
                imageUrl, sha256Hex(bytes), "image/png", index, 1, bytes));
            manyImageHtml.append("<img src=\"").append(imageUrl).append("\"/>");
        }
        EpubBook manyImagesBook = book(BATCH_ID, CREATED_AT, List.of(new EpubArticle(
            0, "多图", null, null, null, null, manyImageHtml.toString(),
            EpubContentSource.FULL_TEXT, manyImages)));
        assertBuildError(limitedGenerator, manyImagesBook, "EPUB_LIMIT_EXCEEDED");
    }

    @Test
    void splitsOversizedArticleIntoSeveralChapterFilesWithinLimit() throws IOException {
        DeliveryProperties delivery = new DeliveryProperties();
        EpubProperties epub = new EpubProperties();
        epub.setMaxChapterChars(4_096);
        DefaultEpubGenerator generator = new DefaultEpubGenerator(delivery, epub);
        String longText = "长文本内容与标点，".repeat(2_000);
        EpubBook book = book(BATCH_ID, CREATED_AT, List.of(new EpubArticle(
            0,
            "长文章",
            null,
            "来源",
            null,
            null,
            "<p>" + longText + "</p>",
            EpubContentSource.FULL_TEXT)));

        EpubArtifact artifact = generator.generate(book);
        Map<String, byte[]> entries = readZip(artifact.bytes());
        List<String> chapterNames = entries.keySet().stream()
            .filter(name -> name.matches("EPUB/text/chapter-\\d{4}\\.xhtml"))
            .toList();
        assertThat(chapterNames.size()).isGreaterThan(1);
        int totalChars = 0;
        for (String name : chapterNames) {
            String chapter = utf8(entries.get(name));
            assertThat(chapter.length())
                .as("chapter %s length", name)
                .isLessThanOrEqualTo(4_096);
            totalChars += chapter.length();
        }
        assertThat(totalChars).isGreaterThan(12_000);
        String lastChapter = utf8(entries.get(chapterNames.get(chapterNames.size() - 1)));
        assertThat(lastChapter).contains("返回目录");
    }

    @Test
    void rejectsEmptyBatchExcessiveItemsZipEntriesAndOversizedArtifact() {
        DeliveryProperties delivery = new DeliveryProperties();
        EpubProperties epub = new EpubProperties();
        DefaultEpubGenerator generator = new DefaultEpubGenerator(delivery, epub);

        EpubBook emptyBook = book(BATCH_ID, CREATED_AT, List.of());
        assertBuildError(generator, emptyBook, "EPUB_EMPTY_BATCH");

        DeliveryProperties singleItem = new DeliveryProperties();
        singleItem.setMaxItems(1);
        DefaultEpubGenerator limitedGenerator = new DefaultEpubGenerator(singleItem, epub);
        EpubBook twoArticles = book(BATCH_ID, CREATED_AT, List.of(
            summaryArticle(0, "一"),
            summaryArticle(1, "二")));
        assertBuildError(limitedGenerator, twoArticles, "EPUB_LIMIT_EXCEEDED");

        DeliveryProperties defaultDelivery = new DeliveryProperties();
        EpubProperties limitedEntries = new EpubProperties();
        limitedEntries.setMaxChapterChars(4_096);
        limitedEntries.setMaxZipEntries(20);
        DefaultEpubGenerator entryLimitedGenerator =
            new DefaultEpubGenerator(defaultDelivery, limitedEntries);
        EpubBook hugeBook = book(BATCH_ID, CREATED_AT, List.of(new EpubArticle(
            0,
            "超长文章",
            null,
            "来源",
            null,
            null,
            "<p>" + "超长正文".repeat(25_000) + "</p>",
            EpubContentSource.FULL_TEXT)));
        assertBuildError(entryLimitedGenerator, hugeBook, "EPUB_LIMIT_EXCEEDED");

        DeliveryProperties tinySize = new DeliveryProperties();
        tinySize.setMaxEpubBytes(1_024L);
        EpubProperties defaultEpub = new EpubProperties();
        DefaultEpubGenerator sizeLimitedGenerator = new DefaultEpubGenerator(tinySize, defaultEpub);
        StringBuilder incompressible = new StringBuilder();
        for (int index = 0; index < 4_000; index++) {
            incompressible.append((char) (0x4E00 + ((index * 37) % 20_000)));
        }
        EpubBook bigBook = book(BATCH_ID, CREATED_AT, List.of(new EpubArticle(
            0,
            "大文件",
            null,
            "来源",
            null,
            null,
            "<p>" + incompressible + "</p>",
            EpubContentSource.FULL_TEXT)));
        assertBuildError(sizeLimitedGenerator, bigBook, "EPUB_TOO_LARGE");
    }

    @Test
    void normalizesMalformedListChildrenIntoValidListItems() {
        List<String> blocks = EpubHtmlRenderer.renderFullText(
            "<ul><span></span><li>合法项</li><span>补充文本</span></ul>"
                + "<ol><p>列表说明</p></ol>",
            "空内容");

        assertThat(blocks).containsExactly(
            "<ul><li><span></span></li><li>合法项</li><li><span>补充文本</span></li></ul>",
            "<ol><li><p>列表说明</p></li></ol>");
    }

    @Test
    void safeHttpUrlAcceptsOnlyHttpAndHttpsWithHost() {
        assertThat(EpubHtmlRenderer.safeHttpUrl("https://example.test/a?b=1")).isNotNull();
        assertThat(EpubHtmlRenderer.safeHttpUrl("http://example.test/")).isNotNull();
        assertThat(EpubHtmlRenderer.safeHttpUrl("HTTP://EXAMPLE.TEST/")).isNotNull();
        assertThat(EpubHtmlRenderer.safeHttpUrl("javascript:alert(1)")).isNull();
        assertThat(EpubHtmlRenderer.safeHttpUrl("ftp://example.test/file")).isNull();
        assertThat(EpubHtmlRenderer.safeHttpUrl("mailto:user@example.test")).isNull();
        assertThat(EpubHtmlRenderer.safeHttpUrl("//example.test/protocol-relative")).isNull();
        assertThat(EpubHtmlRenderer.safeHttpUrl("/relative/path")).isNull();
        assertThat(EpubHtmlRenderer.safeHttpUrl("https://example.test/has space")).isNull();
        assertThat(EpubHtmlRenderer.safeHttpUrl("https://example.test/back\\slash")).isNull();
        assertThat(EpubHtmlRenderer.safeHttpUrl("https:///missing-host")).isNull();
        assertThat(EpubHtmlRenderer.safeHttpUrl("https://example.test/\u0001")).isNull();
        assertThat(EpubHtmlRenderer.safeHttpUrl(null)).isNull();
        assertThat(EpubHtmlRenderer.safeHttpUrl(" ")).isNull();
    }

    private static void assertBuildError(
        DefaultEpubGenerator generator, EpubBook book, String expectedCode) {
        assertThatThrownBy(() -> generator.generate(book))
            .isInstanceOf(EpubBuildException.class)
            .satisfies(exception -> {
                EpubBuildException buildException = (EpubBuildException) exception;
                assertThat(buildException.errorCode()).isEqualTo(expectedCode);
            });
    }

    private static EpubBook book(
        UUID batchId, Instant createdAt, List<EpubArticle> articles) {
        return new EpubBook(
            batchId,
            createdAt,
            WINDOW_START,
            WINDOW_END,
            "America/New_York",
            articles);
    }

    private static EpubArticle summaryArticle(int ordinal, String title) {
        return new EpubArticle(
            ordinal, title, null, "来源", null, null, "摘要内容", EpubContentSource.SUMMARY);
    }

    private static byte[] pngBytes(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        assertThat(ImageIO.write(image, "png", output)).isTrue();
        return output.toByteArray();
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static Map<String, byte[]> readZip(byte[] bytes) throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(
            new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                files.put(entry.getName(), zip.readAllBytes());
                zip.closeEntry();
            }
        }
        return files;
    }

    private static Map<String, ZipEntry> readZipEntries(byte[] bytes) throws IOException {
        Map<String, ZipEntry> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(
            new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                ZipEntry copy = new ZipEntry(entry.getName());
                copy.setMethod(entry.getMethod());
                copy.setExtra(entry.getExtra());
                copy.setTimeLocal(entry.getTimeLocal());
                entries.put(entry.getName(), copy);
                zip.closeEntry();
            }
        }
        return entries;
    }

    private static String utf8(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
