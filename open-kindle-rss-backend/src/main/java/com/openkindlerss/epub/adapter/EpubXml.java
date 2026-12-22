package com.openkindlerss.epub.adapter;

/**
 * EPUB XML/XHTML 输出转义工具：移除 XML 1.0 非法控制字符与未配对代理项，并转义特殊字符。
 *
 * @author zhangjie
 */
final class EpubXml {

    private EpubXml() {
    }

    /**
     * 清理非法 XML 字符，不改变可显示的普通文本。
     */
    static String clean(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder(value.length());
        value.codePoints().forEach(codePoint -> {
            if (isValidXmlChar(codePoint)) {
                builder.appendCodePoint(codePoint);
            }
        });
        return builder.toString();
    }

    /**
     * 生成可直接写入 XML 文本节点或属性值的转义字符串。
     */
    static String escape(String value) {
        String cleaned = clean(value);
        StringBuilder builder = new StringBuilder(cleaned.length() + 16);
        for (int index = 0; index < cleaned.length(); index++) {
            char ch = cleaned.charAt(index);
            switch (ch) {
                case '&' -> builder.append("&amp;");
                case '<' -> builder.append("&lt;");
                case '>' -> builder.append("&gt;");
                case '"' -> builder.append("&quot;");
                case '\'' -> builder.append("&apos;");
                default -> builder.append(ch);
            }
        }
        return builder.toString();
    }

    private static boolean isValidXmlChar(int codePoint) {
        return codePoint == 0x9
            || codePoint == 0xA
            || codePoint == 0xD
            || (codePoint >= 0x20 && codePoint <= 0xD7FF)
            || (codePoint >= 0xE000 && codePoint <= 0xFFFD)
            || (codePoint >= 0x10000 && codePoint <= 0x10FFFF);
    }
}
