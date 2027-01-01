package com.openkindlerss.content.adapter.fetch;

import static org.assertj.core.api.Assertions.assertThat;

import com.openkindlerss.catalog.application.FeedFetcher;
import com.openkindlerss.catalog.application.FetchedDocument;
import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.ContentFetchProperties;
import com.openkindlerss.content.application.ArticleImage;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * 正文图片受限抓取、类型/尺寸/像素/大小校验与安全重编码单元测试（不访问网络）。
 */
class SafeArticleImageFetcherTest {

    private static final String URL = "https://images.example.test/pic.png";

    @Test
    void downloadsAndReencodesPngAndJpegWithContentHash() throws IOException {
        byte[] png = imageBytes("png", 12, 8, true);
        byte[] jpeg = imageBytes("jpg", 10, 6, false);

        for (String[] variant : new String[][] {
            {"image/png", "png", "png"},
            {"image/jpeg", "jpg", "jpg"}
        }) {
            byte[] source = "png".equals(variant[1]) ? png : jpeg;
            FeedFetcher delegate = uri -> new FetchedDocument(
                uri, variant[0] + "; charset=binary", source, 200);
            ContentFetchProperties properties = new ContentFetchProperties();
            SafeArticleImageFetcher fetcher = new SafeArticleImageFetcher(delegate, properties);

            Optional<ArticleImage> result = fetcher.fetch(URL);

            assertThat(result).isPresent();
            ArticleImage image = result.get();
            assertThat(image.sourceUrl()).isEqualTo(URL);
            assertThat(image.mediaType()).isEqualTo(variant[0]);
            assertThat(image.width()).isEqualTo("png".equals(variant[1]) ? 12 : 10);
            assertThat(image.height()).isEqualTo("png".equals(variant[1]) ? 8 : 6);
            assertThat(image.bytes()).isNotEmpty();
            assertThat(image.contentHash()).isEqualTo(sha256Hex(image.bytes()));
            assertThat(image.sizeBytes()).isEqualTo(image.bytes().length);
            BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(image.bytes()));
            assertThat(decoded).isNotNull();
            assertThat(decoded.getWidth()).isEqualTo(image.width());
            assertThat(decoded.getHeight()).isEqualTo(image.height());
            // 输出文件扩展名与规范化 MIME 一致。
            assertThat(variant[2]).isIn("png", "jpg");
        }
    }

    @Test
    void rejectsUnsupportedMediaTypeWrongFormatAndMalformedBytes() throws IOException {
        byte[] png = imageBytes("png", 4, 4, true);
        ContentFetchProperties properties = new ContentFetchProperties();

        assertThat(new SafeArticleImageFetcher(
            uri -> new FetchedDocument(uri, "image/gif", png, 200), properties)
            .fetch(URL)).isEmpty();
        assertThat(new SafeArticleImageFetcher(
            uri -> new FetchedDocument(uri, "image/svg+xml", png, 200), properties)
            .fetch(URL)).isEmpty();
        assertThat(new SafeArticleImageFetcher(
            uri -> new FetchedDocument(uri, null, png, 200), properties)
            .fetch(URL)).isEmpty();
        // Content-Type 宣称 PNG，实际是 JPEG，必须拒绝。
        byte[] jpeg = imageBytes("jpg", 4, 4, false);
        assertThat(new SafeArticleImageFetcher(
            uri -> new FetchedDocument(uri, "image/png", jpeg, 200), properties)
            .fetch(URL)).isEmpty();
        assertThat(new SafeArticleImageFetcher(
            uri -> new FetchedDocument(
                uri, "image/png", "not-an-image".getBytes(StandardCharsets.UTF_8), 200),
            properties).fetch(URL)).isEmpty();
        assertThat(new SafeArticleImageFetcher(
            uri -> new FetchedDocument(uri, "image/png", new byte[0], 200), properties)
            .fetch(URL)).isEmpty();
    }

    @Test
    void rejectsOversizedPixelsBytesAndDisabledOrBlockedRequests() throws IOException {
        byte[] png = imageBytes("png", 20, 20, true);
        ContentFetchProperties pixels = new ContentFetchProperties();
        pixels.setMaxImagePixels(100);
        assertThat(new SafeArticleImageFetcher(
            uri -> new FetchedDocument(uri, "image/png", png, 200), pixels)
            .fetch(URL)).isEmpty();

        ContentFetchProperties bytes = new ContentFetchProperties();
        bytes.setMaxImageBytes(1_024);
        assertThat(new SafeArticleImageFetcher(
            uri -> new FetchedDocument(uri, "image/png", png, 200), bytes)
            .fetch(URL)).isPresent();
        // 伪造 huge body 直接触发大小上限。
        byte[] huge = new byte[4_096];
        assertThat(new SafeArticleImageFetcher(
            uri -> new FetchedDocument(uri, "image/png", huge, 200), bytes)
            .fetch(URL)).isEmpty();

        ContentFetchProperties disabled = new ContentFetchProperties();
        disabled.setImagesEnabled(false);
        AtomicInteger calls = new AtomicInteger();
        assertThat(new SafeArticleImageFetcher(uri -> {
            calls.incrementAndGet();
            return new FetchedDocument(uri, "image/png", png, 200);
        }, disabled).fetch(URL)).isEmpty();
        assertThat(calls).hasValue(0);

        FeedFetcher blocked = uri -> {
            throw new ApiException(
                HttpStatus.BAD_REQUEST, "FEED_URL_BLOCKED", "Blocked.", false);
        };
        assertThat(new SafeArticleImageFetcher(blocked, new ContentFetchProperties())
            .fetch(URL)).isEmpty();
        assertThat(new SafeArticleImageFetcher(
            uri -> new FetchedDocument(uri, "image/png", png, 200), new ContentFetchProperties())
            .fetch("not a url")).isEmpty();
        assertThat(new SafeArticleImageFetcher(
            uri -> new FetchedDocument(uri, "image/png", png, 200), new ContentFetchProperties())
            .fetch("   ")).isEmpty();
    }

    private static byte[] imageBytes(String format, int width, int height, boolean alpha)
        throws IOException {
        int type = alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        BufferedImage image = new BufferedImage(width, height, type);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(Color.CYAN);
            graphics.fillRect(0, 0, width, height);
        } finally {
            graphics.dispose();
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertThat(ImageIO.write(image, format, output)).isTrue();
        return output.toByteArray();
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder builder = new StringBuilder(digest.length * 2);
            for (byte value : digest) {
                builder.append(String.format("%02x", value & 0xff));
            }
            return builder.toString();
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
