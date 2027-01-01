package com.openkindlerss.epub.application;

import java.util.Locale;

/**
 * EPUB 中可嵌入的正文图片不可变快照。
 *
 * <p>由投递批次图片快照映射而来；图片必须已通过正文抓取阶段的 URL/MIME/大小/像素校验并
 * 重新编码为 JPEG 或 PNG。{@code contentHash} 是字节的 SHA-256 小写十六进制哈希，用于
 * 生成稳定的本地资源名 {@code images/<hash>.<jpg|png>} 与去重，生成器不访问网络。
 *
 * @param sourceUrl   净化正文中引用的原始绝对 HTTP(S) 地址
 * @param contentHash 图片字节的 SHA-256 小写十六进制哈希
 * @param mediaType   图片 MIME，仅 image/jpeg 或 image/png
 * @param width       像素宽度
 * @param height      像素高度
 * @param bytes       图片字节
 * @author zhangjie
 */
public record EpubImage(
    String sourceUrl,
    String contentHash,
    String mediaType,
    int width,
    int height,
    byte[] bytes) {

    public EpubImage {
        if (sourceUrl == null || sourceUrl.isBlank() || sourceUrl.length() > 2048) {
            throw new IllegalArgumentException("EPUB image sourceUrl is invalid");
        }
        if (contentHash == null || !contentHash.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("EPUB image contentHash is invalid");
        }
        if (!"image/jpeg".equals(mediaType) && !"image/png".equals(mediaType)) {
            throw new IllegalArgumentException("EPUB image mediaType must be image/jpeg or image/png");
        }
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("EPUB image dimensions must be positive");
        }
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("EPUB image bytes must not be empty");
        }
    }

    public int sizeBytes() {
        return bytes.length;
    }

    /** 本地资源文件名，如 {@code <sha256>.jpg} 或 {@code <sha256>.png}。 */
    public String resourceName() {
        return contentHash + ("image/png".equals(mediaType) ? ".png" : ".jpg");
    }

    /** 返回图片字节副本，避免调用方修改快照。 */
    public byte[] bytesCopy() {
        return bytes.clone();
    }

    @Override
    public String toString() {
        return "EpubImage[sourceUrl=" + sourceUrl
            + ", contentHash=" + contentHash
            + ", mediaType=" + mediaType.toLowerCase(Locale.ROOT)
            + ", width=" + width
            + ", height=" + height
            + ", sizeBytes=" + bytes.length + "]";
    }
}
