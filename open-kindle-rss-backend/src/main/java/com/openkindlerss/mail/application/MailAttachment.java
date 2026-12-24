package com.openkindlerss.mail.application;

/**
 * 邮件附件值对象。
 *
 * <p>阶段 6 仅用于发送已校验的 EPUB 附件；文件名不得包含路径分隔符或控制字符，
 * 内容字节做防御性拷贝。{@code toString()} 不输出附件内容。
 *
 * @param fileName    安全文件名（不含路径）
 * @param contentType MIME 类型，例如 {@code application/epub+zip}
 * @param bytes       附件内容字节
 * @author zhangjie
 */
public record MailAttachment(String fileName, String contentType, byte[] bytes) {

    private static final int MAX_FILE_NAME_LENGTH = 200;

    public MailAttachment {
        if (fileName == null || fileName.isBlank() || fileName.length() > MAX_FILE_NAME_LENGTH) {
            throw new IllegalArgumentException("Mail attachment file name must be short and non-blank");
        }
        if (fileName.equals(".")
            || fileName.equals("..")
            || fileName.indexOf('/') >= 0
            || fileName.indexOf('\\') >= 0
            || fileName.chars().anyMatch(ch -> Character.isISOControl(ch))) {
            throw new IllegalArgumentException("Mail attachment file name must be a safe base name");
        }
        if (contentType == null
            || !contentType.matches("[A-Za-z0-9!#$&^_.+-]+/[A-Za-z0-9!#$&^_.+-]+")) {
            throw new IllegalArgumentException("Mail attachment content type is invalid");
        }
        if ("application/epub+zip".equals(contentType)
            && !fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".epub")) {
            throw new IllegalArgumentException("EPUB attachment file name must end with .epub");
        }
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("Mail attachment bytes must not be empty");
        }
        bytes = bytes.clone();
    }

    @Override
    public byte[] bytes() {
        return bytes.clone();
    }

    @Override
    public String toString() {
        return "MailAttachment[fileName=" + fileName
            + ", contentType=" + contentType
            + ", sizeBytes=" + bytes.length + "]";
    }
}
