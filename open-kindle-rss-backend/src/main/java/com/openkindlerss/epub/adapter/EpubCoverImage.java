package com.openkindlerss.epub.adapter;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * 生成确定性的 PNG 封面图。
 *
 * <p>封面不依赖系统字体或外部图片库：使用内置 5x7 点阵字形按固定比例绘制，再以 JDK {@link Deflater}
 * 编码为 1200x1600 的 24 位 RGB PNG。相同标题总是得到相同字节，不访问网络、不写入磁盘，也不包含脚本或外链。
 */
final class EpubCoverImage {

    static final int WIDTH = 1200;
    static final int HEIGHT = 1600;

    private static final byte[] PNG_SIGNATURE = {
        (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A
    };
    private static final int BACKGROUND_RED = 0xF7;
    private static final int BACKGROUND_GREEN = 0xF4;
    private static final int BACKGROUND_BLUE = 0xEC;
    private static final int INK_RED = 0x2B;
    private static final int INK_GREEN = 0x2B;
    private static final int INK_BLUE = 0x2B;
    private static final int ACCENT_RED = 0xC9;
    private static final int ACCENT_GREEN = 0xBF;
    private static final int ACCENT_BLUE = 0xA9;
    private static final Map<Character, String[]> GLYPHS = glyphs();

    private EpubCoverImage() {
    }

    static byte[] png(String title) {
        byte[] pixels = new byte[WIDTH * HEIGHT * 3];
        fillRect(pixels, 0, 0, WIDTH, HEIGHT,
            BACKGROUND_RED, BACKGROUND_GREEN, BACKGROUND_BLUE);
        drawCenteredText(pixels, "Open Kindle RSS", 12, 584,
            INK_RED, INK_GREEN, INK_BLUE);
        fillRect(pixels, 192, 784, WIDTH - 384, 8,
            ACCENT_RED, ACCENT_GREEN, ACCENT_BLUE);
        String date = title.contains(" - ")
            ? title.substring(title.lastIndexOf(" - ") + 3)
            : title;
        drawCenteredText(pixels, date, 10, 864,
            INK_RED, INK_GREEN, INK_BLUE);
        return encodePng(pixels);
    }

    private static void drawCenteredText(
        byte[] pixels, String text, int scale, int top,
        int red, int green, int blue) {
        String upper = text.toUpperCase(java.util.Locale.ROOT);
        int totalWidth = upper.length() * 6 * scale - scale;
        int left = Math.max(0, (WIDTH - totalWidth) / 2);
        int x = left;
        for (int index = 0; index < upper.length(); index++) {
            drawGlyph(pixels, upper.charAt(index), x, top, scale, red, green, blue);
            x += 6 * scale;
        }
    }

    private static void drawGlyph(
        byte[] pixels, char character, int left, int top, int scale,
        int red, int green, int blue) {
        String[] rows = GLYPHS.get(character);
        if (rows == null) {
            return;
        }
        for (int row = 0; row < rows.length; row++) {
            String pattern = rows[row];
            for (int column = 0; column < pattern.length(); column++) {
                if (pattern.charAt(column) == '1') {
                    fillRect(pixels, left + column * scale, top + row * scale,
                        scale, scale, red, green, blue);
                }
            }
        }
    }

    private static void fillRect(
        byte[] pixels, int left, int top, int width, int height,
        int red, int green, int blue) {
        int startX = Math.max(0, left);
        int startY = Math.max(0, top);
        int endX = Math.min(WIDTH, left + width);
        int endY = Math.min(HEIGHT, top + height);
        for (int y = startY; y < endY; y++) {
            for (int x = startX; x < endX; x++) {
                int offset = (y * WIDTH + x) * 3;
                pixels[offset] = (byte) red;
                pixels[offset + 1] = (byte) green;
                pixels[offset + 2] = (byte) blue;
            }
        }
    }

    private static byte[] encodePng(byte[] pixels) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        output.writeBytes(PNG_SIGNATURE);

        ByteArrayOutputStream header = new ByteArrayOutputStream();
        writeInt(header, WIDTH);
        writeInt(header, HEIGHT);
        header.write(8);
        header.write(2);
        header.write(0);
        header.write(0);
        header.write(0);
        writeChunk(output, "IHDR", header.toByteArray());

        int stride = 1 + WIDTH * 3;
        byte[] scanlines = new byte[HEIGHT * stride];
        for (int y = 0; y < HEIGHT; y++) {
            int target = y * stride;
            scanlines[target] = 0;
            System.arraycopy(pixels, y * WIDTH * 3, scanlines, target + 1, WIDTH * 3);
        }

        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
        byte[] compressed;
        try {
            deflater.setInput(scanlines);
            deflater.finish();
            ByteArrayOutputStream compressedOutput = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            while (!deflater.finished()) {
                int written = deflater.deflate(buffer);
                compressedOutput.write(buffer, 0, written);
            }
            compressed = compressedOutput.toByteArray();
        } finally {
            deflater.end();
        }
        writeChunk(output, "IDAT", compressed);
        writeChunk(output, "IEND", new byte[0]);
        return output.toByteArray();
    }

    private static void writeChunk(ByteArrayOutputStream output, String type, byte[] data) {
        byte[] typeBytes = type.getBytes(StandardCharsets.US_ASCII);
        writeInt(output, data.length);
        output.writeBytes(typeBytes);
        output.writeBytes(data);
        CRC32 crc = new CRC32();
        crc.update(typeBytes);
        crc.update(data);
        writeInt(output, (int) crc.getValue());
    }

    private static void writeInt(ByteArrayOutputStream output, int value) {
        output.write((value >>> 24) & 0xFF);
        output.write((value >>> 16) & 0xFF);
        output.write((value >>> 8) & 0xFF);
        output.write(value & 0xFF);
    }

    private static Map<Character, String[]> glyphs() {
        Map<Character, String[]> glyphs = new HashMap<>();
        glyphs.put(' ', new String[] {
            "00000", "00000", "00000", "00000", "00000", "00000", "00000"
        });
        glyphs.put('-', new String[] {
            "00000", "00000", "00000", "11111", "00000", "00000", "00000"
        });
        glyphs.put('A', new String[] {
            "01110", "10001", "10001", "11111", "10001", "10001", "10001"
        });
        glyphs.put('B', new String[] {
            "11110", "10001", "10001", "11110", "10001", "10001", "11110"
        });
        glyphs.put('C', new String[] {
            "01110", "10001", "10000", "10000", "10000", "10001", "01110"
        });
        glyphs.put('D', new String[] {
            "11110", "10001", "10001", "10001", "10001", "10001", "11110"
        });
        glyphs.put('E', new String[] {
            "11111", "10000", "10000", "11110", "10000", "10000", "11111"
        });
        glyphs.put('F', new String[] {
            "11111", "10000", "10000", "11110", "10000", "10000", "10000"
        });
        glyphs.put('G', new String[] {
            "01110", "10001", "10000", "10111", "10001", "10001", "01111"
        });
        glyphs.put('H', new String[] {
            "10001", "10001", "10001", "11111", "10001", "10001", "10001"
        });
        glyphs.put('I', new String[] {
            "11111", "00100", "00100", "00100", "00100", "00100", "11111"
        });
        glyphs.put('J', new String[] {
            "00111", "00010", "00010", "00010", "00010", "10010", "01100"
        });
        glyphs.put('K', new String[] {
            "10001", "10010", "10100", "11000", "10100", "10010", "10001"
        });
        glyphs.put('L', new String[] {
            "10000", "10000", "10000", "10000", "10000", "10000", "11111"
        });
        glyphs.put('M', new String[] {
            "10001", "11011", "10101", "10101", "10001", "10001", "10001"
        });
        glyphs.put('N', new String[] {
            "10001", "11001", "10101", "10011", "10001", "10001", "10001"
        });
        glyphs.put('O', new String[] {
            "01110", "10001", "10001", "10001", "10001", "10001", "01110"
        });
        glyphs.put('P', new String[] {
            "11110", "10001", "10001", "11110", "10000", "10000", "10000"
        });
        glyphs.put('Q', new String[] {
            "01110", "10001", "10001", "10001", "10101", "10010", "01101"
        });
        glyphs.put('R', new String[] {
            "11110", "10001", "10001", "11110", "10100", "10010", "10001"
        });
        glyphs.put('S', new String[] {
            "01111", "10000", "10000", "01110", "00001", "00001", "11110"
        });
        glyphs.put('T', new String[] {
            "11111", "00100", "00100", "00100", "00100", "00100", "00100"
        });
        glyphs.put('U', new String[] {
            "10001", "10001", "10001", "10001", "10001", "10001", "01110"
        });
        glyphs.put('V', new String[] {
            "10001", "10001", "10001", "10001", "10001", "01010", "00100"
        });
        glyphs.put('W', new String[] {
            "10001", "10001", "10001", "10101", "10101", "11011", "10001"
        });
        glyphs.put('X', new String[] {
            "10001", "10001", "01010", "00100", "01010", "10001", "10001"
        });
        glyphs.put('Y', new String[] {
            "10001", "10001", "01010", "00100", "00100", "00100", "00100"
        });
        glyphs.put('Z', new String[] {
            "11111", "00001", "00010", "00100", "01000", "10000", "11111"
        });
        glyphs.put('0', new String[] {
            "01110", "10001", "10011", "10101", "11001", "10001", "01110"
        });
        glyphs.put('1', new String[] {
            "00100", "01100", "00100", "00100", "00100", "00100", "01110"
        });
        glyphs.put('2', new String[] {
            "01110", "10001", "00001", "00010", "00100", "01000", "11111"
        });
        glyphs.put('3', new String[] {
            "11111", "00010", "00100", "00010", "00001", "10001", "01110"
        });
        glyphs.put('4', new String[] {
            "00010", "00110", "01010", "10010", "11111", "00010", "00010"
        });
        glyphs.put('5', new String[] {
            "11111", "10000", "11110", "00001", "00001", "10001", "01110"
        });
        glyphs.put('6', new String[] {
            "00110", "01000", "10000", "11110", "10001", "10001", "01110"
        });
        glyphs.put('7', new String[] {
            "11111", "00001", "00010", "00100", "01000", "01000", "01000"
        });
        glyphs.put('8', new String[] {
            "01110", "10001", "10001", "01110", "10001", "10001", "01110"
        });
        glyphs.put('9', new String[] {
            "01110", "10001", "10001", "01111", "00001", "00010", "01100"
        });
        return glyphs;
    }
}
