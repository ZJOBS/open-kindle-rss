package com.openkindlerss.content.adapter.fetch;

import com.openkindlerss.catalog.application.FeedFetcher;
import com.openkindlerss.catalog.application.FetchedDocument;
import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.ContentFetchProperties;
import com.openkindlerss.content.application.ArticleImage;
import com.openkindlerss.content.application.ArticleImageFetcher;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Iterator;
import java.util.Locale;
import java.util.Optional;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;

import org.springframework.stereotype.Component;

/**
 * 受限正文图片抓取与安全重编码适配器。
 *
 * <p>网络请求委托给 {@link FeedFetcher}，复用公网地址策略、连接时 DNS 二次校验、逐跳重定向校验、
 * TLS 校验、超时和响应体上限；本适配器只接受 JPEG/PNG，下载后检查字节数、实际编码格式与像素数，
 * 在内存中重新编码为无原始元数据的 JPEG/PNG，并使用重新编码字节的 SHA-256 作为稳定资源名。
 * 不安全、超限或无法解码的图片返回空，不影响正文抓取成功。
 *
 * @author zhangjie
 */
@Component
public class SafeArticleImageFetcher implements ArticleImageFetcher {

    private final FeedFetcher delegate;
    private final ContentFetchProperties properties;

    public SafeArticleImageFetcher(FeedFetcher delegate, ContentFetchProperties properties) {
        this.delegate = delegate;
        this.properties = properties;
    }

    @Override
    public Optional<ArticleImage> fetch(String sourceUrl) {
        if (!properties.isImagesEnabled() || sourceUrl == null || sourceUrl.isBlank()) {
            return Optional.empty();
        }
        FetchedDocument document;
        try {
            document = delegate.fetch(java.net.URI.create(sourceUrl));
        } catch (ApiException | IllegalArgumentException exception) {
            // 抓取失败/SSRF 拦截/非法 URL 均按图片跳过处理，不记录远端地址。
            return Optional.empty();
        } catch (RuntimeException exception) {
            return Optional.empty();
        }
        String mediaType = normalizeMediaType(document.contentType());
        if (mediaType == null) {
            return Optional.empty();
        }
        byte[] body = document.body();
        if (body == null || body.length == 0 || body.length > properties.getMaxImageBytes()) {
            return Optional.empty();
        }
        return decodeAndReencode(sourceUrl, mediaType, body);
    }

    private Optional<ArticleImage> decodeAndReencode(
        String sourceUrl, String mediaType, byte[] body) {
        try (ImageInputStream input = new MemoryCacheImageInputStream(
            new ByteArrayInputStream(body))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                return Optional.empty();
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                String format = reader.getFormatName();
                if (!matchesFormat(mediaType, format)) {
                    return Optional.empty();
                }
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0
                    || (long) width * height > properties.getMaxImagePixels()) {
                    return Optional.empty();
                }
                BufferedImage decoded = reader.read(0);
                if (decoded == null) {
                    return Optional.empty();
                }
                byte[] encoded = encode(mediaType, decoded, width, height);
                if (encoded == null || encoded.length == 0
                    || encoded.length > properties.getMaxImageBytes()) {
                    return Optional.empty();
                }
                return Optional.of(new ArticleImage(
                    sourceUrl,
                    sha256Hex(encoded),
                    mediaType,
                    width,
                    height,
                    encoded));
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException exception) {
            return Optional.empty();
        }
    }

    private static byte[] encode(
        String mediaType, BufferedImage decoded, int width, int height) throws IOException {
        boolean png = "image/png".equals(mediaType);
        int imageType = png && decoded.getColorModel().hasAlpha()
            ? BufferedImage.TYPE_INT_ARGB
            : BufferedImage.TYPE_INT_RGB;
        BufferedImage normalized = new BufferedImage(width, height, imageType);
        Graphics2D graphics = normalized.createGraphics();
        try {
            if (!png || imageType == BufferedImage.TYPE_INT_RGB) {
                graphics.setColor(Color.WHITE);
                graphics.fillRect(0, 0, width, height);
            }
            graphics.drawImage(decoded, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        boolean written = ImageIO.write(normalized, png ? "png" : "jpg", output);
        return written ? output.toByteArray() : null;
    }

    private static boolean matchesFormat(String mediaType, String formatName) {
        if (formatName == null) {
            return false;
        }
        String normalized = formatName.toLowerCase(Locale.ROOT);
        return "image/png".equals(mediaType)
            ? "png".equals(normalized)
            : "jpeg".equals(normalized) || "jpg".equals(normalized);
    }

    private static String normalizeMediaType(String contentType) {
        if (contentType == null) {
            return null;
        }
        int semicolon = contentType.indexOf(';');
        String mime = (semicolon >= 0 ? contentType.substring(0, semicolon) : contentType)
            .strip().toLowerCase(Locale.ROOT);
        if ("image/jpeg".equals(mime) || "image/png".equals(mime)) {
            return mime;
        }
        return null;
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder builder = new StringBuilder(digest.length * 2);
            for (byte value : digest) {
                builder.append(String.format(Locale.ROOT, "%02x", value & 0xff));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}
