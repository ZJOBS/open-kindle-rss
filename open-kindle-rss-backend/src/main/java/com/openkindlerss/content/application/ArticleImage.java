package com.openkindlerss.content.application;

/**
 * 正文抓取阶段通过安全校验并重新编码后的图片。
 *
 * <p>仅允许 JPEG/PNG；{@code contentHash} 为重新编码后字节的 SHA-256 小写十六进制字符串，
 * 也是 EPUB 资源文件名的来源。图片字节作为不可信输入处理，不保留原始 EXIF/元数据。
 *
 * @param sourceUrl   净化正文中引用的原始绝对 HTTP(S) 地址
 * @param contentHash 重新编码后字节的 SHA-256 小写十六进制哈希
 * @param mediaType   图片 MIME，仅 image/jpeg 或 image/png
 * @param width       重新编码后的像素宽度
 * @param height      重新编码后的像素高度
 * @param bytes       重新编码后的图片字节
 * @author zhangjie
 */
public record ArticleImage(
    String sourceUrl,
    String contentHash,
    String mediaType,
    int width,
    int height,
    byte[] bytes) {

    public ArticleImage {
        if (sourceUrl == null || sourceUrl.isBlank() || sourceUrl.length() > 2048) {
            throw new IllegalArgumentException("Article image sourceUrl is invalid");
        }
        if (contentHash == null || !contentHash.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Article image contentHash is invalid");
        }
        if (!"image/jpeg".equals(mediaType) && !"image/png".equals(mediaType)) {
            throw new IllegalArgumentException("Article image mediaType must be image/jpeg or image/png");
        }
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Article image dimensions must be positive");
        }
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("Article image bytes must not be empty");
        }
    }

    /** 重新编码后的图片字节数。 */
    public int sizeBytes() {
        return bytes.length;
    }

    /** 返回图片字节副本，避免调用方修改快照。 */
    public byte[] bytesCopy() {
        return bytes.clone();
    }
}
