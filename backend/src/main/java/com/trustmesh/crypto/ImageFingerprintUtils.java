package com.trustmesh.crypto;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;

public final class ImageFingerprintUtils {

    private static final int DHASH_WIDTH = 9;
    private static final int DHASH_HEIGHT = 8;

    public static final int MAX_IMAGE_BYTES = 50 * 1024 * 1024;
    public static final int MAX_DIMENSION = 8192;
    public static final long MAX_PIXELS = 32_000_000L;

    private ImageFingerprintUtils() {
    }

    public static String computePerceptualHash(byte[] imageBytes) {
        if (imageBytes == null || imageBytes.length == 0) {
            return CryptoUtils.sha256(new byte[0]).substring(0, 16);
        }
        if (imageBytes.length > MAX_IMAGE_BYTES) {
            throw new IllegalArgumentException(
                    "Image file exceeds maximum allowed size of " + (MAX_IMAGE_BYTES / (1024 * 1024)) + " MB"
            );
        }

        try {
            BufferedImage source = isPpm(imageBytes)
                    ? decodePpm(imageBytes)
                    : ImageIO.read(new ByteArrayInputStream(imageBytes));

            if (source == null) {
                return CryptoUtils.sha256(imageBytes).substring(0, 16);
            }

            if (source.getWidth() <= 0 || source.getHeight() <= 0
                    || source.getWidth() > MAX_DIMENSION || source.getHeight() > MAX_DIMENSION
                    || ((long) source.getWidth() * source.getHeight()) > MAX_PIXELS) {
                throw new IllegalArgumentException(
                        "Image dimensions exceed safe limits (" + source.getWidth() + "x" + source.getHeight() + ")"
                );
            }

            BufferedImage resized = new BufferedImage(
                    DHASH_WIDTH,
                    DHASH_HEIGHT,
                    BufferedImage.TYPE_BYTE_GRAY
            );
            Graphics2D graphics = resized.createGraphics();
            try {
                graphics.setRenderingHint(
                        RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_BILINEAR
                );
                graphics.drawImage(source, 0, 0, DHASH_WIDTH, DHASH_HEIGHT, null);
            } finally {
                graphics.dispose();
            }

            long hash = 0L;
            int bitIndex = 0;
            for (int y = 0; y < DHASH_HEIGHT; y++) {
                for (int x = 0; x < DHASH_WIDTH - 1; x++) {
                    int left = resized.getRaster().getSample(x, y, 0);
                    int right = resized.getRaster().getSample(x + 1, y, 0);
                    if (left > right) {
                        hash |= (1L << bitIndex);
                    }
                    bitIndex++;
                }
            }

            return String.format("%016x", hash);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            return CryptoUtils.sha256(imageBytes).substring(0, 16);
        }
    }

    public static boolean isPpm(byte[] bytes) {
        if (bytes == null || bytes.length < 3) {
            return false;
        }
        return bytes[0] == 'P'
                && (bytes[1] == '3' || bytes[1] == '6')
                && isWhitespace(bytes[2]);
    }

    /**
     * Decodes Portable Pixmap (PPM) images in both P3 (ASCII) and P6 (binary) formats.
     * Supports '#' comment lines in headers and maxVal in [1, 65535].
     */
    public static BufferedImage decodePpm(byte[] bytes) {
        if (!isPpm(bytes)) {
            throw new IllegalArgumentException("Invalid PPM magic header (expected P3 or P6)");
        }
        if (bytes.length > MAX_IMAGE_BYTES) {
            throw new IllegalArgumentException("PPM file exceeds maximum allowed size");
        }

        boolean binary = bytes[1] == '6';
        PpmCursor cursor = new PpmCursor(bytes, 2);

        int width = parsePositiveInt(cursor.nextToken(), "width");
        int height = parsePositiveInt(cursor.nextToken(), "height");
        int maxVal = parsePositiveInt(cursor.nextToken(), "maxVal");

        if (width > MAX_DIMENSION || height > MAX_DIMENSION || ((long) width * height) > MAX_PIXELS) {
            throw new IllegalArgumentException(
                    "PPM image dimensions exceed safe limits (" + width + "x" + height + ")"
            );
        }
        if (maxVal > 65535) {
            throw new IllegalArgumentException("Unsupported PPM maxVal: " + maxVal + " (must be 1..65535)");
        }

        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);

        if (binary) {
            // Per Netpbm spec, exactly one whitespace byte separates maxVal from binary pixel data
            if (cursor.index >= bytes.length || !isWhitespace(bytes[cursor.index])) {
                throw new IllegalArgumentException("Malformed P6 PPM header: missing whitespace before pixel data");
            }
            int pos = cursor.index + 1;
            int bytesPerChannel = maxVal < 256 ? 1 : 2;
            long requiredBytes = (long) width * height * 3L * bytesPerChannel;
            if (bytes.length - pos < requiredBytes) {
                throw new IllegalArgumentException("Truncated P6 PPM pixel data");
            }

            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int r = scaleChannel(readBinarySample(bytes, pos, bytesPerChannel), maxVal);
                    pos += bytesPerChannel;
                    int g = scaleChannel(readBinarySample(bytes, pos, bytesPerChannel), maxVal);
                    pos += bytesPerChannel;
                    int b = scaleChannel(readBinarySample(bytes, pos, bytesPerChannel), maxVal);
                    pos += bytesPerChannel;
                    image.setRGB(x, y, (r << 16) | (g << 8) | b);
                }
            }
        } else {
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int r = scaleChannel(parseSampleInt(cursor.nextToken(), maxVal), maxVal);
                    int g = scaleChannel(parseSampleInt(cursor.nextToken(), maxVal), maxVal);
                    int b = scaleChannel(parseSampleInt(cursor.nextToken(), maxVal), maxVal);
                    image.setRGB(x, y, (r << 16) | (g << 8) | b);
                }
            }
        }

        return image;
    }

    public static int hammingDistance(String hex1, String hex2) {
        if (hex1 == null || hex2 == null || hex1.length() != 16 || hex2.length() != 16) {
            throw new IllegalArgumentException("Perceptual hashes must be 16-character hex strings");
        }

        long v1 = Long.parseUnsignedLong(hex1, 16);
        long v2 = Long.parseUnsignedLong(hex2, 16);
        return Long.bitCount(v1 ^ v2);
    }

    private static int readBinarySample(byte[] bytes, int pos, int bytesPerChannel) {
        if (bytesPerChannel == 1) {
            return bytes[pos] & 0xFF;
        }
        return ((bytes[pos] & 0xFF) << 8) | (bytes[pos + 1] & 0xFF);
    }

    private static int scaleChannel(int value, int maxVal) {
        if (maxVal == 255) {
            return value;
        }
        return Math.min(255, Math.max(0, (value * 255) / maxVal));
    }

    private static int parsePositiveInt(String token, String field) {
        if (token == null || token.isEmpty()) {
            throw new IllegalArgumentException("Malformed PPM header: missing " + field);
        }
        int parsed;
        try {
            parsed = Integer.parseInt(token);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Malformed PPM header: invalid " + field + " '" + token + "'");
        }
        if (parsed <= 0) {
            throw new IllegalArgumentException("Malformed PPM header: " + field + " must be positive");
        }
        return parsed;
    }

    private static int parseSampleInt(String token, int maxVal) {
        if (token == null || token.isEmpty()) {
            throw new IllegalArgumentException("Truncated P3 PPM pixel data");
        }
        int parsed;
        try {
            parsed = Integer.parseInt(token);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid P3 PPM pixel value: '" + token + "'");
        }
        if (parsed < 0 || parsed > maxVal) {
            throw new IllegalArgumentException("P3 PPM pixel value out of range [0, " + maxVal + "]: " + parsed);
        }
        return parsed;
    }

    private static boolean isWhitespace(byte b) {
        return b == ' ' || b == '\t' || b == '\r' || b == '\n';
    }

    private static final class PpmCursor {
        private final byte[] bytes;
        private int index;

        private PpmCursor(byte[] bytes, int startIndex) {
            this.bytes = bytes;
            this.index = startIndex;
        }

        private String nextToken() {
            while (index < bytes.length) {
                byte b = bytes[index];
                if (isWhitespace(b)) {
                    index++;
                } else if (b == '#') {
                    while (index < bytes.length && bytes[index] != '\n' && bytes[index] != '\r') {
                        index++;
                    }
                } else {
                    break;
                }
            }
            if (index >= bytes.length) {
                return null;
            }
            int start = index;
            while (index < bytes.length && !isWhitespace(bytes[index]) && bytes[index] != '#') {
                index++;
            }
            return new String(bytes, start, index - start, java.nio.charset.StandardCharsets.US_ASCII);
        }
    }
}
