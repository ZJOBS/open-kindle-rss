package com.openkindlerss.epub.application;

/**
 * EPUB 3 生成结果，可用于持久化 artifact、记录校验信息并返回下载。
 *
 * @param bytes            EPUB ZIP 字节内容（防御性拷贝）
 * @param fileName         安全化后的 ASCII 文件名（以 .epub 结尾）
 * @param sha256           内容 SHA-256（32 字节）
 * @param sizeBytes        内容字节数
 * @param generatorVersion 生成器版本
 * @param templateVersion  模板版本
 * @author zhangjie
 */
public record EpubArtifact(
    byte[] bytes,
    String fileName,
    byte[] sha256,
    long sizeBytes,
    String generatorVersion,
    String templateVersion) {

    public EpubArtifact {
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("Epub artifact bytes must not be empty");
        }
        if (fileName == null || fileName.isBlank() || !fileName.endsWith(".epub")) {
            throw new IllegalArgumentException("Epub artifact file name must end with .epub");
        }
        if (sha256 == null || sha256.length != 32) {
            throw new IllegalArgumentException("Epub artifact sha256 must be 32 bytes");
        }
        if (sizeBytes != bytes.length) {
            throw new IllegalArgumentException("Epub artifact size must match bytes length");
        }
        if (generatorVersion == null || generatorVersion.isBlank()
            || templateVersion == null || templateVersion.isBlank()) {
            throw new IllegalArgumentException("Epub artifact versions must not be blank");
        }
        bytes = bytes.clone();
        sha256 = sha256.clone();
    }

    @Override
    public byte[] bytes() {
        return bytes.clone();
    }

    @Override
    public byte[] sha256() {
        return sha256.clone();
    }

    @Override
    public String toString() {
        // 不输出完整 EPUB 字节或内容，只保留排错所需摘要信息。
        return "EpubArtifact[fileName=" + fileName
            + ", sizeBytes=" + sizeBytes
            + ", generatorVersion=" + generatorVersion
            + ", templateVersion=" + templateVersion + "]";
    }
}
