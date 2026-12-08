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

    private ImageFingerprintUtils() {
    }

    public static String computePerceptualHash(byte[] imageBytes) {
        if (imageBytes == null || imageBytes.length == 0) {
            return CryptoUtils.sha256(new byte[0]).substring(0, 16);
        }

        try {
            BufferedImage source = ImageIO.read(new ByteArrayInputStream(imageBytes));
            if (source == null) {
                return CryptoUtils.sha256(imageBytes).substring(0, 16);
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
        } catch (IOException | RuntimeException e) {
            return CryptoUtils.sha256(imageBytes).substring(0, 16);
        }
    }

    public static int hammingDistance(String hex1, String hex2) {
        if (hex1 == null || hex2 == null || hex1.length() != 16 || hex2.length() != 16) {
            throw new IllegalArgumentException("Perceptual hashes must be 16-character hex strings");
        }

        long v1 = Long.parseUnsignedLong(hex1, 16);
        long v2 = Long.parseUnsignedLong(hex2, 16);
        return Long.bitCount(v1 ^ v2);
    }
}
