package io.github.rs0325.ashenfrontier.agriculture;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class AgricultureTextureStyleTest {
    private static final List<String> ITEMS = List.of(
            "crop_residue", "fuelwood", "compost",
            "grain_meal", "cooked_staple", "cooked_soy",
            "vegetable_soup", "dried_vegetables", "dried_mushrooms");

    @Test
    void allAgricultureItemTexturesFollow16x16StyleRules() throws Exception {
        Map<String, String> hashes = new HashMap<>();
        for (String id : ITEMS) {
            String path = "/assets/ashen_frontier/textures/item/" + id + ".png";
            byte[] bytes = readBytes(path);
            BufferedImage image = readImage(path);
            assertEquals(16, image.getWidth(), id + " width");
            assertEquals(16, image.getHeight(), id + " height");

            Set<Integer> colors = new HashSet<>();
            int minX = 16, minY = 16, maxX = -1, maxY = -1;
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    int argb = image.getRGB(x, y);
                    int alpha = argb >>> 24;
                    assertTrue(alpha == 0 || alpha == 255, id + " non-binary alpha");
                    if (alpha == 255) {
                        int rgb = argb & 0x00FFFFFF;
                        assertNotEquals(0x000000, rgb, id + " pure black forbidden");
                        colors.add(rgb);
                        minX = Math.min(minX, x);
                        minY = Math.min(minY, y);
                        maxX = Math.max(maxX, x);
                        maxY = Math.max(maxY, y);
                    }
                }
            }
            assertTrue(colors.size() >= 5 && colors.size() <= 16, id + " color count=" + colors.size());
            assertTrue(minX >= 1 && maxX <= 14 && minY >= 1 && maxY <= 14, id + " margin violation");

            String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            assertNull(hashes.putIfAbsent(sha, id), "texture hash duplicate: " + id);
        }
        assertEquals(ITEMS.size(), hashes.size());
    }

    private static byte[] readBytes(String path) throws Exception {
        try (InputStream in = AgricultureTextureStyleTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path);
            return in.readAllBytes();
        }
    }

    private static BufferedImage readImage(String path) throws Exception {
        try (InputStream in = AgricultureTextureStyleTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path);
            BufferedImage image = ImageIO.read(in);
            assertNotNull(image, path);
            return image;
        }
    }
}
