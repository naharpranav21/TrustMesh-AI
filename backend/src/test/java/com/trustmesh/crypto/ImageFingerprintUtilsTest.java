package com.trustmesh.crypto;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
    void nonImageBytesUseDeterministic16CharFallbackHash() {
        byte[] raw = "not-an-image-payload".getBytes(StandardCharsets.UTF_8);
        String hash1 = ImageFingerprintUtils.computePerceptualHash(raw);
        String hash2 = ImageFingerprintUtils.computePerceptualHash(raw);

        assertEquals(16, hash1.length());
        assertEquals(hash1, hash2);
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
