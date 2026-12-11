package io.github.rs0325.ashenfrontier.armory;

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

class ArmoryTextureTest {
    private static final List<String> ITEM_IDS = List.of(
            "cloth_dust_mask", "cartridge_respirator", "fiber_hat", "padded_hood",
            "fiber_tunic", "fiber_rain_cape", "padded_work_coat",
            "fiber_trousers", "padded_trousers", "fiber_boots", "fiber_gloves"
    );

    private static final List<String> ARMOR_LAYERS = List.of(
            "work_relic", "cloth_mask", "cartridge_respirator", "fiber_hat",
            "fiber_clothing", "fiber_rain_cape", "padded_clothing"
    );

    @Test
    void allArmoryIconsFollowStyleRulesAndHaveUniqueHashes() throws Exception {
        Map<String, String> hashes = new HashMap<>();
        for (String id : ITEM_IDS) {
            String path = "/assets/ashen_frontier/textures/item/" + id + ".png";
            byte[] bytes = readBytes(path);
            BufferedImage image = readImage(path);
            assertStyleRules(id, image);

            String sha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            String previous = hashes.putIfAbsent(sha256, id);
            assertNull(previous, "テクスチャハッシュ重複: " + id + " と " + previous);
        }
        assertEquals(11, hashes.size());
    }

    @Test
    void fiberBootsAndGlovesFollowEquipmentSilhouetteRules() throws Exception {
        BufferedImage boots = readImage("/assets/ashen_frontier/textures/item/fiber_boots.png");
        boolean hasLeft = false, hasRight = false;
        for (int y = 0; y < 16; y++) {
            assertEquals(0, boots.getRGB(7, y) >>> 24, "fiber_boots 中央分離(x=7)が透過でない: y=" + y);
            assertEquals(0, boots.getRGB(8, y) >>> 24, "fiber_boots 中央分離(x=8)が透過でない: y=" + y);
            for (int x = 1; x <= 6; x++) if ((boots.getRGB(x, y) >>> 24) == 255) hasLeft = true;
            for (int x = 9; x <= 14; x++) if ((boots.getRGB(x, y) >>> 24) == 255) hasRight = true;
        }
        assertTrue(hasLeft && hasRight, "fiber_boots は左右1対の独立ブーツ構成である必要がある");

        BufferedImage gloves = readImage("/assets/ashen_frontier/textures/item/fiber_gloves.png");
        for (int y = 2; y <= 5; y++) {
            int startX = y == 2 ? 6 : 5;
            int endX = y == 2 ? 10 : (y == 3 ? 12 : 13);
            for (int x = startX; x <= endX; x++) {
                assertEquals(255, gloves.getRGB(x, y) >>> 24,
                        "fiber_gloves 指間の隙間が透過のまま: (" + x + "," + y + ")");
            }
        }
    }

    @Test
    void allArmorWearTexturesExistWithStandard64x32Dimensions() throws Exception {
        for (String name : ARMOR_LAYERS) {
            for (int layer : new int[]{1, 2}) {
                String path = "/assets/ashen_frontier/textures/models/armor/" + name + "_layer_" + layer + ".png";
                BufferedImage img = readImage(path);
                assertEquals(64, img.getWidth(), path + " width");
                assertEquals(32, img.getHeight(), path + " height");
            }
        }
    }

    private static void assertStyleRules(String id, BufferedImage image) {
        assertEquals(16, image.getWidth(), id + " width");
        assertEquals(16, image.getHeight(), id + " height");
        Set<Integer> colors = new HashSet<>();
        int minX = 16, minY = 16, maxX = -1, maxY = -1;
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int argb = image.getRGB(x, y);
                int alpha = argb >>> 24;
                assertTrue(alpha == 0 || alpha == 255, id + " non-binary alpha at (" + x + "," + y + ")");
                if (alpha == 255) {
                    int rgb = argb & 0x00FFFFFF;
                    assertNotEquals(0x000000, rgb, id + " pure black at (" + x + "," + y + ")");
                    colors.add(rgb);
                    minX = Math.min(minX, x);
                    minY = Math.min(minY, y);
                    maxX = Math.max(maxX, x);
                    maxY = Math.max(maxY, y);
                }
            }
        }
        assertTrue(colors.size() >= 5 && colors.size() <= 16, id + " color count: " + colors.size());
        assertTrue(minX >= 1 && maxX <= 14 && minY >= 1 && maxY <= 14, id + " outer margin violation");
    }

    private static byte[] readBytes(String path) throws Exception {
        try (InputStream in = ArmoryTextureTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path);
            return in.readAllBytes();
        }
    }

    private static BufferedImage readImage(String path) throws Exception {
        try (InputStream in = ArmoryTextureTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path);
            BufferedImage image = ImageIO.read(in);
            assertNotNull(image, path);
            return image;
        }
    }
}
