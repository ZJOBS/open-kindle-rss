package com.openkindlerss.epub.adapter;

import static org.assertj.core.api.Assertions.assertThat;

import com.adobe.epubcheck.api.EpubCheck;
import com.adobe.epubcheck.api.Report;
import com.adobe.epubcheck.util.WriterReportImpl;
import com.openkindlerss.config.DeliveryProperties;
import com.openkindlerss.config.EpubProperties;
import com.openkindlerss.epub.application.EpubArticle;
import com.openkindlerss.epub.application.EpubArtifact;
import com.openkindlerss.epub.application.EpubBook;
import com.openkindlerss.epub.application.EpubContentSource;
import com.openkindlerss.epub.application.EpubImage;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 使用固定版本 EPUBCheck 5.4.0 对生成器实际产物执行规范校验的测试。
 */
class EpubCheckValidationTest {

    @TempDir
    Path tempDir;

    @Test
    void generatedEpubPassesEpubCheck520WithoutErrorsOrWarnings() throws Exception {
        DeliveryProperties delivery = new DeliveryProperties();
        EpubProperties epub = new EpubProperties();
        DefaultEpubGenerator generator = new DefaultEpubGenerator(delivery, epub);
        byte[] pngBytes = pngBytes(8, 6);
        String pngHash = HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(pngBytes));
        EpubImage embeddedImage = new EpubImage(
            "https://remote.test/x.png", pngHash, "image/png", 8, 6, pngBytes);
        List<EpubArticle> articles = List.of(
            new EpubArticle(
                0,
                "中文标题与实体 & <测试>",
                "作者甲",
                "来源 A",
                "https://example.test/article?a=1&b=2",
                Instant.parse("2026-06-15T10:00:00Z"),
                "<h2>小标题</h2><p>正文 <a href=\"https://example.test/a?x=1&amp;y=2\">链接</a>"
                    + "<img src=\"https://remote.test/x.png\" alt=\"远程图\"/>"
                    + "<img src=\"https://remote.test/missing.gif\" alt=\"缺图\"/></p>"
                    + "<blockquote><p>引用</p></blockquote><table><thead><tr><th>列</th></tr></thead>"
                    + "<tbody><tr><td>值</td></tr></tbody></table>"
                    + "<ul><span></span><li>合法项</li><span>补充文本</span></ul>",
                EpubContentSource.FULL_TEXT,
                List.of(embeddedImage)),
            new EpubArticle(
                1,
                "",
                null,
                "来源 B",
                null,
                null,
                "安全摘要文本",
                EpubContentSource.SUMMARY),
            new EpubArticle(
                2,
                "摘要回退",
                "作者乙",
                "来源 C",
                "not-a-valid-url",
                Instant.parse("2026-06-15T09:00:00Z"),
                "",
                EpubContentSource.FULL_TEXT),
            new EpubArticle(
                3,
                "仅有摘要",
                null,
                "来源 D",
                "https://example.test/d",
                null,
                "摘要中的 <b>强调</b> 与 &amp; 符号\r\n第二段",
                EpubContentSource.SUMMARY));
        EpubBook book = new EpubBook(
            UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"),
            Instant.parse("2026-06-21T08:30:15Z"),
            Instant.parse("2026-06-14T12:00:00Z"),
            Instant.parse("2026-06-15T12:00:00Z"),
            "America/New_York",
            articles);

        EpubArtifact artifact = generator.generate(book);
        Path epubFile = tempDir.resolve(artifact.fileName());
        Files.write(epubFile, artifact.bytes());

        StringWriter output = new StringWriter();
        Report report = new WriterReportImpl(new PrintWriter(output));
        int result = new EpubCheck(epubFile.toFile(), report).doValidate();

        assertThat(report.getFatalErrorCount())
            .as("EPUBCheck fatal errors:%n%s", output)
            .isZero();
        assertThat(report.getErrorCount())
            .as("EPUBCheck errors:%n%s", output)
            .isZero();
        assertThat(report.getWarningCount())
            .as("EPUBCheck warnings:%n%s", output)
            .isZero();
        assertThat(result & 0b111)
            .as("EPUBCheck result bitmask %s output:%n%s", result, output)
            .isZero();
    }

    private static byte[] pngBytes(int width, int height) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertThat(ImageIO.write(image, "png", output)).isTrue();
        return output.toByteArray();
    }
}
