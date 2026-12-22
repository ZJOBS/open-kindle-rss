package com.openkindlerss.delivery.application;

/**
 * 受保护下载返回的 EPUB 文件名与字节内容；不包含内部 artifact 路径。
 *
 * @param fileName 安全化后的 EPUB 文件名
 * @param bytes    EPUB 字节内容防御性拷贝
 * @author zhangjie
 */
public record DeliveryEpubDownload(String fileName, byte[] bytes) {

    public DeliveryEpubDownload {
        if (fileName == null || fileName.isBlank() || !fileName.endsWith(".epub")) {
            throw new IllegalArgumentException("Download file name must end with .epub");
        }
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("Download bytes must not be empty");
        }
        bytes = bytes.clone();
    }

    @Override
    public byte[] bytes() {
        return bytes.clone();
    }

    @Override
    public String toString() {
        // 不输出 EPUB 内容或内部存储位置，只记录文件名与大小。
        return "DeliveryEpubDownload[fileName=" + fileName + ", sizeBytes=" + bytes.length + "]";
    }
}
