package com.trustmesh.crypto;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImageFingerprintUtilsTest {

    @Test
    void perceptualHashMatchesNearDuplicatesAndSeparatesDistinctImages() throws Exception {
        byte[] basePng = buildGradientPng(false, false);
        byte[] slightEditPng = buildGradientPng(true, false);
        byte[] invertedPng = buildGradientPng(false, true);

        String baseHash = ImageFingerprintUtils.computePerceptualHash(basePng);
        String slightHash = ImageFingerprintUtils.computePerceptualHash(slightEditPng);
        String invertedHash = ImageFingerprintUtils.computePerceptualHash(invertedPng);

        assertEquals(16, baseHash.length());
        assertEquals(16, slightHash.length());

        int nearDistance = ImageFingerprintUtils.hammingDistance(baseHash, slightHash);
        int farDistance = ImageFingerprintUtils.hammingDistance(baseHash, invertedHash);

        assertTrue(nearDistance <= 5, "Expected near-duplicate distance <= 5, got " + nearDistance);
        assertTrue(farDistance > 20, "Expected inverted image distance > 20, got " + farDistance);
    }

    @Test
    void decodesP3AndP6PpmWithIdenticalPerceptualHashAndDetectsModification() {
        byte[] p3 = buildPpmP3(32, 32, false, false);
        byte[] p6 = buildPpmP6(32, 32, false, false);
        byte[] p6Slight = buildPpmP6(32, 32, true, false);
        byte[] p6Inverted = buildPpmP6(32, 32, false, true);

        assertTrue(ImageFingerprintUtils.isPpm(p3));
        assertTrue(ImageFingerprintUtils.isPpm(p6));

        String hashP3 = ImageFingerprintUtils.computePerceptualHash(p3);
        String hashP6 = ImageFingerprintUtils.computePerceptualHash(p6);
        String hashSlight = ImageFingerprintUtils.computePerceptualHash(p6Slight);
        String hashInverted = ImageFingerprintUtils.computePerceptualHash(p6Inverted);

        assertEquals(hashP3, hashP6, "P3 and P6 encodings of identical pixels must produce identical dHash");
        assertTrue(ImageFingerprintUtils.hammingDistance(hashP6, hashSlight) <= 5);
        assertTrue(ImageFingerprintUtils.hammingDistance(hashP6, hashInverted) > 20);
    }

    @Test
    void rejectsMalformedOrOversizedPpmSafely() {
        byte[] truncatedP6 = "P6\n4 4\n255\n\u0001\u0002".getBytes(StandardCharsets.ISO_8859_1);
        assertThrows(IllegalArgumentException.class, () -> ImageFingerprintUtils.decodePpm(truncatedP6));

        byte[] oversizedP6 = "P6\n10000 10000\n255\n".getBytes(StandardCharsets.US_ASCII);
        assertThrows(IllegalArgumentException.class, () -> ImageFingerprintUtils.computePerceptualHash(oversizedP6));
    }

    @Test
    void nonImageBytesUseDeterministic16CharFallbackHash() {
        byte[] raw = "not-an-image-payload".getBytes(StandardCharsets.UTF_8);
        String hash1 = ImageFingerprintUtils.computePerceptualHash(raw);
        String hash2 = ImageFingerprintUtils.computePerceptualHash(raw);

        assertEquals(16, hash1.length());
        assertEquals(hash1, hash2);
    }

    private byte[] buildPpmP3(int width, int height, boolean slightNoise, boolean inverted) {
        StringBuilder sb = new StringBuilder();
        sb.append("P3\n# GTSRB-style ASCII PPM sample\n");
        sb.append(width).append(' ').append(height).append("\n255\n");
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int val = Math.min(255, (x * 255) / (width - 1));
                if (inverted) {
                    val = 255 - val;
                }
                if (slightNoise && x == 2 && y == 2) {
                    val = Math.max(0, val - 10);
                }
                sb.append(val).append(' ').append(val).append(' ').append(val).append('\n');
            }
        }
        return sb.toString().getBytes(StandardCharsets.US_ASCII);
    }

    private byte[] buildPpmP6(int width, int height, boolean slightNoise, boolean inverted) {
        String header = "P6\n# GTSRB-style binary PPM sample\n" + width + " " + height + "\n255\n";
        byte[] headerBytes = header.getBytes(StandardCharsets.US_ASCII);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(headerBytes);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int val = Math.min(255, (x * 255) / (width - 1));
                if (inverted) {
                    val = 255 - val;
                }
                if (slightNoise && x == 2 && y == 2) {
                    val = Math.max(0, val - 10);
                }
                out.write(val);
                out.write(val);
                out.write(val);
            }
        }
        return out.toByteArray();
    }

    private byte[] buildGradientPng(boolean slightNoise, boolean inverted) throws Exception {
        int size = 36;
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int val = Math.min(255, (x * 255) / (size - 1));
                if (inverted) {
                    val = 255 - val;
                }
                if (slightNoise && x == 2 && y == 2) {
                    val = Math.max(0, val - 10);
                }
                image.setRGB(x, y, new Color(val, val, val).getRGB());
            }
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
