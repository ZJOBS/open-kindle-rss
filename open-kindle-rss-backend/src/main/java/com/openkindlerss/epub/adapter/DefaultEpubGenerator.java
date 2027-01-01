package com.openkindlerss.epub.adapter;

import com.openkindlerss.config.DeliveryProperties;
import com.openkindlerss.config.EpubProperties;
import com.openkindlerss.epub.application.EpubArticle;
import com.openkindlerss.epub.application.EpubArtifact;
import com.openkindlerss.epub.application.EpubBook;
import com.openkindlerss.epub.application.EpubBuildException;
import com.openkindlerss.epub.application.EpubContentSource;
import com.openkindlerss.epub.application.EpubGenerator;
import com.openkindlerss.epub.application.EpubImage;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.xml.XMLConstants;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;

import org.jsoup.Jsoup;
import org.springframework.stereotype.Component;

/**
 * 基于 JDK {@code java.util.zip} 与确定性 XML 输出的 EPUB 3 生成器。
 *
 * <p>生成器只读取批次不可变书稿输入，不访问网络、不调用邮件发送。ZIP 第一项为 STORED 的
 * {@code mimetype}，其余资源使用 POSIX 相对路径；所有 ZIP 条目时间与 {@code dcterms:modified}
 * 均由批次稳定字段派生，保证同一书稿重跑得到相同字节与 SHA-256。生成后执行内存结构校验，
 * 包含 mimetype 位置/压缩方式、XML 良构、OPF manifest/spine、nav 本地链接与本地图片引用；
 * 正文图片仅来自批次不可变快照，按内容哈希命名并登记到 OPF manifest，不访问网络。
 * EPUBCheck 作为测试/验收工具独立运行。
 *
 * @author zhangjie
 */
@Component
public class DefaultEpubGenerator implements EpubGenerator {

    /** 生成器版本，写入 {@code delivery_batch.epub_generator_version}。 */
    public static final String GENERATOR_VERSION = "epub3-java-1";

    /** 模板版本，写入 {@code delivery_batch.epub_template_version}。 */
    public static final String TEMPLATE_VERSION = "v7";

    private static final String MIMETYPE = "application/epub+zip";
    private static final byte[] MIMETYPE_BYTES = MIMETYPE.getBytes(StandardCharsets.US_ASCII);
    private static final String CONTAINER_NS = "urn:oasis:names:tc:opendocument:xmlns:container";
    private static final String OPF_NS = "http://www.idpf.org/2007/opf";
    private static final String DC_NS = "http://purl.org/dc/elements/1.1/";
    private static final String XHTML_NS = "http://www.w3.org/1999/xhtml";
    private static final String EPUB_OPS_NS = "http://www.idpf.org/2007/ops";
    private static final String PUBLISHER = "Open Kindle RSS personal edition";
    private static final String BOOK_LANGUAGE = "zh-CN";
    private static final String DEFAULT_TITLE = "无标题";
    private static final LocalDateTime ZIP_TIME = LocalDateTime.of(2000, 1, 1, 0, 0, 0);
    private static final DateTimeFormatter MODIFIED_FORMAT =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter DISPLAY_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC);
    private static final String BOOK_CSS = """
        body { margin: 0 5%; font-size: 1.25em; line-height: 1.6; }
        h1 { font-size: 1.5em; line-height: 1.3; margin: 0 0 0.8em; }
        h2, h3, h4, h5, h6 { line-height: 1.35; }
        p { margin: 0 0 0.75em; }
        .article-meta, .article-link, .content-notice, .article-continuation {
          font-size: 0.9em; color: #444; margin: 0 0 0.6em;
        }
        .image-placeholder { font-style: italic; color: #555; }
        blockquote { margin: 0.8em 0 0.8em 1em; padding-left: 0.8em; border-left: 0.2em solid #ccc; }
        pre { white-space: pre-wrap; overflow-wrap: break-word; }
        code { font-family: monospace; }
        table { max-width: 100%; border-collapse: collapse; }
        th, td { padding: 0.25em 0.4em; border: 1px solid #bbb; vertical-align: top; }
        img { max-width: 100%; }
        .cover { margin: 8% 5%; text-align: center; }
        .cover img { width: 80%; max-width: 30em; }
        .nav-link { margin-top: 1.5em; }
        """;

    private final DeliveryProperties deliveryProperties;
    private final EpubProperties epubProperties;

    public DefaultEpubGenerator(
        DeliveryProperties deliveryProperties, EpubProperties epubProperties) {
        this.deliveryProperties = deliveryProperties;
        this.epubProperties = epubProperties;
    }

    @Override
    public EpubArtifact generate(EpubBook book) {
        if (book == null) {
            throw new IllegalArgumentException("book must not be null");
        }
        if (book.articles().isEmpty()) {
            throw new EpubBuildException("EPUB_EMPTY_BATCH", "Delivery batch has no articles");
        }
        if (book.articles().size() > deliveryProperties.getMaxItems()) {
            throw new EpubBuildException(
                "EPUB_LIMIT_EXCEEDED", "Delivery batch has too many articles");
        }

        String bookTitle = bookTitle(book);
        String fileName = fileName(book);
        Map<String, EpubImage> imageResources = collectImageResources(book);
        List<NavEntry> navigation = new ArrayList<>();
        List<ChapterFile> chapters = new ArrayList<>();
        int chapterNumber = 1;
        for (EpubArticle article : book.articles()) {
            String title = displayTitle(article.title());
            List<String> blocks = new ArrayList<>(articleHeader(article, title));
            if (article.contentSource() == EpubContentSource.FULL_TEXT) {
                Map<String, String> embeddedImages = embeddedImages(article);
                blocks.addAll(EpubHtmlRenderer.renderFullText(
                    article.content(), "正文内容为空或不可用。", embeddedImages));
            } else {
                blocks.addAll(EpubHtmlRenderer.renderSummary(
                    article.content(), "（无可用摘要，请查看原文链接）"));
            }
            List<String> chapterDocuments = splitArticle(
                title, blocks, epubProperties.getMaxChapterChars());
            String firstHref = null;
            for (int index = 0; index < chapterDocuments.size(); index++) {
                String name = String.format(Locale.ROOT, "chapter-%04d.xhtml", chapterNumber++);
                chapters.add(new ChapterFile(name, chapterDocuments.get(index)));
                if (index == 0) {
                    firstHref = "text/" + name;
                }
            }
            navigation.add(new NavEntry(title, firstHref));
        }

        int totalEntries = 7 + chapters.size() + imageResources.size();
        if (totalEntries > epubProperties.getMaxZipEntries()) {
            throw new EpubBuildException(
                "EPUB_LIMIT_EXCEEDED", "EPUB ZIP entry count exceeds configured limit");
        }

        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("META-INF/container.xml", utf8(buildContainerXml()));
        files.put("EPUB/package.opf",
            utf8(buildPackageOpf(book, bookTitle, chapters, imageResources)));
        files.put("EPUB/nav.xhtml", utf8(buildNavXhtml(navigation)));
        files.put("EPUB/styles/book.css", utf8(BOOK_CSS));
        files.put("EPUB/images/cover.png", EpubCoverImage.png(bookTitle));
        files.put("EPUB/text/cover.xhtml", utf8(buildCoverXhtml(bookTitle)));
        for (EpubImage image : imageResources.values()) {
            files.put("EPUB/images/" + image.resourceName(), image.bytesCopy());
        }
        for (ChapterFile chapter : chapters) {
            files.put("EPUB/text/" + chapter.name(), utf8(chapter.document()));
        }

        byte[] bytes = writeZip(files);
        if (bytes.length > deliveryProperties.getMaxEpubBytes()) {
            throw new EpubBuildException("EPUB_TOO_LARGE", "Generated EPUB exceeds size limit");
        }
        Set<String> expectedFiles = new HashSet<>(files.keySet());
        expectedFiles.add("mimetype");
        try {
            EpubValidator.validate(bytes, expectedFiles);
        } catch (RuntimeException exception) {
            throw new EpubBuildException(
                "EPUB_GENERATION_FAILED", "Generated EPUB failed structural validation", exception);
        }
        return new EpubArtifact(
            bytes,
            fileName,
            sha256(bytes),
            bytes.length,
            GENERATOR_VERSION,
            TEMPLATE_VERSION);
    }

    /**
     * 汇总全书已验证图片资源并按内容哈希去重；资源名与哈希不一致时拒绝生成。
     */
    private static Map<String, EpubImage> collectImageResources(EpubBook book) {
        Map<String, EpubImage> resources = new LinkedHashMap<>();
        for (EpubArticle article : book.articles()) {
            for (EpubImage image : article.images()) {
                String actualHash = sha256Hex(image.bytes());
                if (!actualHash.equals(image.contentHash())) {
                    throw new EpubBuildException(
                        "EPUB_GENERATION_FAILED", "EPUB image content hash mismatch");
                }
                EpubImage existing = resources.putIfAbsent(image.contentHash(), image);
                if (existing != null && !existing.mediaType().equals(image.mediaType())) {
                    throw new EpubBuildException(
                        "EPUB_GENERATION_FAILED", "EPUB image media type conflict");
                }
            }
        }
        return resources;
    }

    /**
     * 生成单篇文章内原始图片地址到本地章节相对路径的映射。
     */
    private static Map<String, String> embeddedImages(EpubArticle article) {
        Map<String, String> embedded = new LinkedHashMap<>();
        for (EpubImage image : article.images()) {
            String localSrc = "../images/" + image.resourceName();
            embedded.putIfAbsent(image.sourceUrl(), localSrc);
        }
        return embedded;
    }

    private static String bookTitle(EpubBook book) {
        LocalDate date = book.windowStart().atZone(ZoneId.of(book.timezone())).toLocalDate();
        return "Open Kindle RSS - " + date;
    }

    private static String fileName(EpubBook book) {
        LocalDate date = book.windowStart().atZone(ZoneId.of(book.timezone())).toLocalDate();
        String shortId = book.batchId().toString().substring(0, 8);
        return "open-kindle-rss-" + date + "-" + shortId + ".epub";
    }

    private static String displayTitle(String rawTitle) {
        String cleaned = EpubXml.clean(rawTitle).replaceAll("[\\r\\n\\t]+", " ").strip();
        return cleaned.isEmpty() ? DEFAULT_TITLE : cleaned;
    }

    private static List<String> articleHeader(EpubArticle article, String title) {
        List<String> blocks = new ArrayList<>();
        blocks.add("<h1 class=\"article-title\">" + EpubXml.escape(title) + "</h1>");
        String source = EpubHtmlRenderer.cleanOptional(article.sourceTitle());
        if (source != null) {
            blocks.add("<p class=\"article-meta\">来源：" + EpubXml.escape(source) + "</p>");
        }
        String author = EpubHtmlRenderer.cleanOptional(article.author());
        if (author != null) {
            blocks.add("<p class=\"article-meta\">作者：" + EpubXml.escape(author) + "</p>");
        }
        if (article.publishedAt() != null) {
            blocks.add("<p class=\"article-meta\">发布时间："
                + EpubXml.escape(DISPLAY_TIME.format(article.publishedAt())) + "</p>");
        }
        String url = EpubHtmlRenderer.safeHttpUrl(article.url());
        if (url != null) {
            blocks.add("<p class=\"article-link\"><a href=\"" + EpubXml.escape(url)
                + "\" rel=\"nofollow noopener noreferrer\">原文链接</a></p>");
        }
        if (article.contentSource() == EpubContentSource.SUMMARY) {
            blocks.add("<p class=\"content-notice\">摘要（正文未取得）</p>");
        }
        return blocks;
    }

    /**
     * 将一篇文章的块列表按 {@code maxChapterChars} 拆分为多个完整 XHTML 文档。
     */
    private static List<String> splitArticle(String title, List<String> blocks, int maxChapterChars) {
        int overheadFirst = buildChapterHtml(title, List.of(), false).length();
        int overheadNext = buildChapterHtml(title, List.of(), true).length();
        List<String> pending = new ArrayList<>(blocks);
        List<String> documents = new ArrayList<>();
        List<String> current = new ArrayList<>();
        boolean first = true;
        int currentLength = overheadFirst;
        int index = 0;
        while (index < pending.size()) {
            String block = pending.get(index);
            int overhead = first ? overheadFirst : overheadNext;
            if (current.isEmpty()) {
                currentLength = overhead;
            }
            if (currentLength + block.length() + 1 <= maxChapterChars) {
                current.add(block);
                currentLength += block.length() + 1;
                index++;
            } else if (!current.isEmpty()) {
                documents.add(buildChapterHtml(title, current, !first));
                current = new ArrayList<>();
                first = false;
                currentLength = overheadNext;
            } else {
                int fragmentBudget = maxChapterChars - overhead - 2;
                if (fragmentBudget < 32) {
                    throw new EpubBuildException(
                        "EPUB_LIMIT_EXCEEDED", "Chapter size limit is too small for content");
                }
                List<String> fragments = splitOversizedBlock(block, fragmentBudget);
                pending.remove(index);
                pending.addAll(index, fragments);
            }
        }
        if (!current.isEmpty() || documents.isEmpty()) {
            documents.add(buildChapterHtml(title, current, !first));
        }
        return documents;
    }

    /**
     * 单个顶级块超过章节预算时回退为纯文本段落切分，避免输出不完整标签。
     */
    private static List<String> splitOversizedBlock(String block, int maxEncodedParagraphLength) {
        String text = EpubXml.clean(Jsoup.parseBodyFragment(block).text());
        if (text.isBlank()) {
            text = "（内容过长，已省略）";
        }
        int available = maxEncodedParagraphLength - "<p></p>".length();
        List<String> fragments = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int offset = 0;
        while (offset < text.length()) {
            int codePoint = text.codePointAt(offset);
            offset += Character.charCount(codePoint);
            String escaped = EpubXml.escape(new String(Character.toChars(codePoint)));
            if (!current.isEmpty() && current.length() + escaped.length() > available) {
                fragments.add("<p>" + current + "</p>");
                current.setLength(0);
            }
            current.append(escaped);
        }
        if (!current.isEmpty()) {
            fragments.add("<p>" + current + "</p>");
        }
        if (fragments.isEmpty()) {
            fragments.add("<p>（无内容）</p>");
        }
        return fragments;
    }

    private static String buildChapterHtml(String title, List<String> blocks, boolean continuation) {
        String escapedTitle = EpubXml.escape(title);
        StringBuilder builder = new StringBuilder(512);
        builder.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        builder.append("<html xmlns=\"").append(XHTML_NS)
            .append("\" xml:lang=\"").append(BOOK_LANGUAGE)
            .append("\" lang=\"").append(BOOK_LANGUAGE).append("\">\n");
        builder.append("<head>\n");
        builder.append("<meta charset=\"utf-8\"/>\n");
        builder.append("<title>").append(escapedTitle).append("</title>\n");
        builder.append("<link rel=\"stylesheet\" type=\"text/css\" href=\"../styles/book.css\"/>\n");
        builder.append("</head>\n<body>\n");
        if (continuation) {
            builder.append("<p class=\"article-continuation\">")
                .append(escapedTitle).append("（续）</p>\n");
        }
        for (String block : blocks) {
            builder.append(block).append('\n');
        }
        builder.append("<p class=\"nav-link\"><a href=\"../nav.xhtml\">返回目录</a></p>\n");
        builder.append("</body>\n</html>\n");
        return builder.toString();
    }

    private static String buildContainerXml() {
        return writeXml(writer -> {
            writer.writeStartElement("container");
            writer.writeDefaultNamespace(CONTAINER_NS);
            writer.writeAttribute("version", "1.0");
            writer.writeStartElement("rootfiles");
            writer.writeStartElement("rootfile");
            writer.writeAttribute("full-path", "EPUB/package.opf");
            writer.writeAttribute("media-type", "application/oebps-package+xml");
            writer.writeEndElement();
            writer.writeEndElement();
            writer.writeEndElement();
        });
    }

    private static String buildPackageOpf(
        EpubBook book,
        String title,
        List<ChapterFile> chapters,
        Map<String, EpubImage> imageResources) {
        String modified = MODIFIED_FORMAT.format(
            book.createdAt().truncatedTo(ChronoUnit.SECONDS));
        return writeXml(writer -> {
            writer.writeStartElement("package");
            writer.writeDefaultNamespace(OPF_NS);
            writer.writeAttribute("version", "3.0");
            writer.writeAttribute("unique-identifier", "pub-id");

            writer.writeStartElement("metadata");
            writer.writeNamespace("dc", DC_NS);
            writer.writeStartElement("dc", "identifier", DC_NS);
            writer.writeAttribute("id", "pub-id");
            writer.writeCharacters("urn:uuid:" + book.batchId());
            writer.writeEndElement();
            writer.writeStartElement("dc", "title", DC_NS);
            writer.writeCharacters(title);
            writer.writeEndElement();
            writer.writeStartElement("dc", "language", DC_NS);
            writer.writeCharacters(BOOK_LANGUAGE);
            writer.writeEndElement();
            writer.writeStartElement("dc", "publisher", DC_NS);
            writer.writeCharacters(PUBLISHER);
            writer.writeEndElement();
            // EPUB 2 兼容封面声明；Kindle Send-to-Kindle 对仅 EPUB 3 cover-image 的识别不可靠。
            writer.writeEmptyElement("meta");
            writer.writeAttribute("name", "cover");
            writer.writeAttribute("content", "cover-image");
            writer.writeStartElement("meta");
            writer.writeAttribute("property", "dcterms:modified");
            writer.writeCharacters(modified);
            writer.writeEndElement();
            writer.writeEndElement();

            writer.writeStartElement("manifest");
            writeManifestItem(writer, "nav", "nav.xhtml",
                "application/xhtml+xml", "nav");
            writeManifestItem(writer, "css", "styles/book.css", "text/css", null);
            writeManifestItem(writer, "cover-image", "images/cover.png",
                "image/png", "cover-image");
            writeManifestItem(writer, "cover", "text/cover.xhtml",
                "application/xhtml+xml", null);
            for (EpubImage image : imageResources.values()) {
                writeManifestItem(
                    writer,
                    "img-" + image.contentHash(),
                    "images/" + image.resourceName(),
                    image.mediaType(),
                    null);
            }
            for (ChapterFile chapter : chapters) {
                String id = chapter.name().substring(0, chapter.name().length() - ".xhtml".length());
                writeManifestItem(writer, id, "text/" + chapter.name(),
                    "application/xhtml+xml", null);
            }
            writer.writeEndElement();

            writer.writeStartElement("spine");
            writer.writeEmptyElement("itemref");
            writer.writeAttribute("idref", "cover");
            // 目录页作为非线性的 spine 资源登记，保证章节内“返回目录”链接符合 EPUB 3 引用约束。
            writer.writeEmptyElement("itemref");
            writer.writeAttribute("idref", "nav");
            writer.writeAttribute("linear", "no");
            for (ChapterFile chapter : chapters) {
                String id = chapter.name().substring(0, chapter.name().length() - ".xhtml".length());
                writer.writeEmptyElement("itemref");
                writer.writeAttribute("idref", id);
            }
            writer.writeEndElement();

            writer.writeEndElement();
        });
    }

    private static void writeManifestItem(
        XMLStreamWriter writer, String id, String href, String mediaType, String properties)
        throws XMLStreamException {
        writer.writeEmptyElement("item");
        writer.writeAttribute("id", id);
        writer.writeAttribute("href", href);
        writer.writeAttribute("media-type", mediaType);
        if (properties != null) {
            writer.writeAttribute("properties", properties);
        }
    }

    private static String buildNavXhtml(List<NavEntry> navigation) {
        return writeXml(writer -> {
            writer.writeStartElement("html");
            writer.writeDefaultNamespace(XHTML_NS);
            writer.writeNamespace("epub", EPUB_OPS_NS);
            writer.writeAttribute("xml", XMLConstants.XML_NS_URI, "lang", BOOK_LANGUAGE);
            writer.writeAttribute("lang", BOOK_LANGUAGE);
            writer.writeStartElement("head");
            writer.writeEmptyElement("meta");
            writer.writeAttribute("charset", "utf-8");
            writer.writeStartElement("title");
            writer.writeCharacters("目录");
            writer.writeEndElement();
            writer.writeEmptyElement("link");
            writer.writeAttribute("rel", "stylesheet");
            writer.writeAttribute("type", "text/css");
            writer.writeAttribute("href", "styles/book.css");
            writer.writeEndElement();
            writer.writeStartElement("body");
            writer.writeStartElement("nav");
            writer.writeAttribute("epub", EPUB_OPS_NS, "type", "toc");
            writer.writeAttribute("id", "toc");
            writer.writeStartElement("h1");
            writer.writeCharacters("目录");
            writer.writeEndElement();
            writer.writeStartElement("ol");
            writeNavLink(writer, "text/cover.xhtml", "封面");
            for (NavEntry entry : navigation) {
                writeNavLink(writer, entry.href(), entry.title());
            }
            writer.writeEndElement();
            writer.writeEndElement();
            writer.writeStartElement("nav");
            writer.writeAttribute("epub", EPUB_OPS_NS, "type", "landmarks");
            writer.writeAttribute("hidden", "hidden");
            writer.writeStartElement("h2");
            writer.writeCharacters("导航");
            writer.writeEndElement();
            writer.writeStartElement("ol");
            writeLandmarkLink(writer, "cover", "text/cover.xhtml", "封面");
            writeLandmarkLink(writer, "toc", "nav.xhtml", "目录");
            writer.writeEndElement();
            writer.writeEndElement();
            writer.writeEndElement();
            writer.writeEndElement();
        });
    }

    private static void writeLandmarkLink(
        XMLStreamWriter writer, String type, String href, String title) throws XMLStreamException {
        writer.writeStartElement("li");
        writer.writeStartElement("a");
        writer.writeAttribute("epub", EPUB_OPS_NS, "type", type);
        writer.writeAttribute("href", href);
        writer.writeCharacters(title);
        writer.writeEndElement();
        writer.writeEndElement();
    }

    private static void writeNavLink(
        XMLStreamWriter writer, String href, String title) throws XMLStreamException {
        writer.writeStartElement("li");
        writer.writeStartElement("a");
        writer.writeAttribute("href", href);
        writer.writeCharacters(title);
        writer.writeEndElement();
        writer.writeEndElement();
    }

    private static String buildCoverXhtml(String title) {
        return writeXml(writer -> {
            writer.writeStartElement("html");
            writer.writeDefaultNamespace(XHTML_NS);
            writer.writeAttribute("xml", XMLConstants.XML_NS_URI, "lang", BOOK_LANGUAGE);
            writer.writeAttribute("lang", BOOK_LANGUAGE);
            writer.writeStartElement("head");
            writer.writeEmptyElement("meta");
            writer.writeAttribute("charset", "utf-8");
            writer.writeStartElement("title");
            writer.writeCharacters("封面");
            writer.writeEndElement();
            writer.writeEmptyElement("link");
            writer.writeAttribute("rel", "stylesheet");
            writer.writeAttribute("type", "text/css");
            writer.writeAttribute("href", "../styles/book.css");
            writer.writeEndElement();
            writer.writeStartElement("body");
            writer.writeAttribute("class", "cover");
            writer.writeStartElement("div");
            writer.writeAttribute("class", "cover");
            writer.writeEmptyElement("img");
            writer.writeAttribute("src", "../images/cover.png");
            writer.writeAttribute("alt", title + " 封面");
            writer.writeEndElement();
            writer.writeEndElement();
            writer.writeEndElement();
        });
    }

    private byte[] writeZip(Map<String, byte[]> files) {
        long maxBytes = deliveryProperties.getMaxEpubBytes();
        BoundedByteArrayOutputStream output = new BoundedByteArrayOutputStream(
            (int) Math.min(Integer.MAX_VALUE, maxBytes));
        try (ZipOutputStream zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
            zip.setLevel(Deflater.DEFAULT_COMPRESSION);
            ZipEntry mimetype = new ZipEntry("mimetype");
            mimetype.setTimeLocal(ZIP_TIME);
            mimetype.setMethod(ZipEntry.STORED);
            mimetype.setSize(MIMETYPE_BYTES.length);
            mimetype.setCompressedSize(MIMETYPE_BYTES.length);
            CRC32 crc = new CRC32();
            crc.update(MIMETYPE_BYTES);
            mimetype.setCrc(crc.getValue());
            zip.putNextEntry(mimetype);
            zip.write(MIMETYPE_BYTES);
            zip.closeEntry();

            for (Map.Entry<String, byte[]> file : files.entrySet()) {
                ZipEntry entry = new ZipEntry(file.getKey());
                entry.setTimeLocal(ZIP_TIME);
                entry.setMethod(ZipEntry.DEFLATED);
                zip.putNextEntry(entry);
                zip.write(file.getValue());
                zip.closeEntry();
            }
        } catch (EpubTooLargeIOException exception) {
            throw new EpubBuildException("EPUB_TOO_LARGE", "Generated EPUB exceeds size limit");
        } catch (IOException exception) {
            throw new EpubBuildException(
                "EPUB_GENERATION_FAILED", "Failed to write EPUB ZIP", exception);
        }
        return output.toByteArray();
    }

    private static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static String sha256Hex(byte[] bytes) {
        byte[] digest = sha256(bytes);
        StringBuilder builder = new StringBuilder(digest.length * 2);
        for (byte value : digest) {
            builder.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        }
        return builder.toString();
    }

    private static byte[] sha256(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    private static String writeXml(XmlContent content) {
        try {
            StringWriter output = new StringWriter();
            XMLStreamWriter writer = XMLOutputFactory.newFactory().createXMLStreamWriter(output);
            writer.writeStartDocument("UTF-8", "1.0");
            content.write(writer);
            writer.writeEndDocument();
            writer.close();
            return output.toString();
        } catch (XMLStreamException exception) {
            throw new EpubBuildException(
                "EPUB_GENERATION_FAILED", "Failed to serialize EPUB XML", exception);
        }
    }

    private record NavEntry(String title, String href) {
    }

    private record ChapterFile(String name, String document) {
    }

    @FunctionalInterface
    private interface XmlContent {
        void write(XMLStreamWriter writer) throws XMLStreamException;
    }

    private static final class BoundedByteArrayOutputStream extends OutputStream {

        private final ByteArrayOutputStream delegate = new ByteArrayOutputStream();
        private final int maxBytes;
        private int count;

        private BoundedByteArrayOutputStream(int maxBytes) {
            this.maxBytes = maxBytes;
        }

        @Override
        public void write(int value) throws IOException {
            ensureCapacity(1);
            delegate.write(value);
            count++;
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            ensureCapacity(length);
            delegate.write(bytes, offset, length);
            count += length;
        }

        private void ensureCapacity(int additional) throws IOException {
            if (additional < 0 || (long) count + additional > maxBytes) {
                throw new EpubTooLargeIOException();
            }
        }

        private byte[] toByteArray() {
            return delegate.toByteArray();
        }
    }

    private static final class EpubTooLargeIOException extends IOException {

        private EpubTooLargeIOException() {
            super("EPUB byte limit exceeded");
        }
    }
}
