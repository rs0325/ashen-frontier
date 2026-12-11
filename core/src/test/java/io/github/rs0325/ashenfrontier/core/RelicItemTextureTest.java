package io.github.rs0325.ashenfrontier.core;

import com.google.gson.JsonParser;
import io.github.rs0325.ashenfrontier.core.catalog.RelicCatalog;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class RelicItemTextureTest {
    private static final List<String> METAL_SCRAPS = List.of(
            "steel_scrap",
            "iron_scrap",
            "copper_scrap",
            "alloy_scrap",
            "aluminium_scrap",
            "stainless_steel_scrap",
            "titanium_scrap"
    );

    private static final List<String> CIRCULAR_PARTS = List.of(
            "bearing",
            "seal_ring",
            "vacuum_seal",
            "optical_lens"
    );
    @Test
    void allRelicItemsAndContaminationMeterFollowStyleRulesAndHaveUniqueHashes() throws Exception {
        List<String> ids = new ArrayList<>();
        for (var entry : RelicCatalog.entries()) {
            if (entry.kind().equals("item")) {
                ids.add(entry.id());
            }
        }
        assertEquals(50, ids.size());
        ids.add("contamination_meter");

        Map<String, String> hashes = new HashMap<>();
        for (String id : ids) {
            String path = "/assets/ashen_frontier/textures/item/" + id + ".png";
            byte[] bytes = readBytes(path);
            BufferedImage image = readImage(path);
            assertStyleRules(id, image);

            String sha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            String previous = hashes.putIfAbsent(sha256, id);
            assertNull(previous, "テクスチャハッシュ重複: " + id + " と " + previous);
        }
        assertEquals(51, hashes.size());
    }

    @Test
    void symmetricSimpleToolsFollowAxisSymmetryRules() throws Exception {
        BufferedImage hammer = readImage("/assets/ashen_frontier/textures/item/stone_hammer.png");
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                assertEquals(hammer.getRGB(15 - y, 15 - x), hammer.getRGB(x, y),
                        "stone_hammer 持ち手軸(x+y=15)非対称: (" + x + "," + y + ")");
            }
        }

        BufferedImage wrench = readImage("/assets/ashen_frontier/textures/item/simple_wrench.png");
        boolean hasOrthogonalShapeDiff = false;
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int pixel = wrench.getRGB(x, y);
                assertEquals(wrench.getRGB(15 - y, 15 - x), pixel,
                        "simple_wrench 持ち手軸(x+y=15)非対称: (" + x + "," + y + ")");
                if ((pixel >>> 24) != (wrench.getRGB(y, x) >>> 24)) {
                    hasOrthogonalShapeDiff = true;
                }
            }
        }
        assertTrue(hasOrthogonalShapeDiff, "simple_wrench は片口スパナのため直交軸(x=y)に対して非対称である必要がある");
    }

    @Test
    void workBootsHaveLeftRightPairSeparation() throws Exception {
        BufferedImage boots = readImage("/assets/ashen_frontier/textures/item/work_boots.png");
        boolean hasLeft = false;
        boolean hasRight = false;
        for (int y = 0; y < 16; y++) {
            assertEquals(0, boots.getRGB(7, y) >>> 24, "work_boots 中央分離(x=7)が透過でない: y=" + y);
            assertEquals(0, boots.getRGB(8, y) >>> 24, "work_boots 中央分離(x=8)が透過でない: y=" + y);
            for (int x = 1; x <= 6; x++) {
                if ((boots.getRGB(x, y) >>> 24) == 255) {
                    hasLeft = true;
                }
            }
            for (int x = 9; x <= 14; x++) {
                if ((boots.getRGB(x, y) >>> 24) == 255) {
                    hasRight = true;
                }
            }
        }
        assertTrue(hasLeft && hasRight, "work_boots は左右1対の独立ブーツ構成である必要がある");
    }

    @Test
    void protectiveGlovesFillFingerGapsWithOutlinePixels() throws Exception {
        BufferedImage gloves = readImage("/assets/ashen_frontier/textures/item/protective_gloves.png");
        for (int y = 2; y <= 5; y++) {
            int startX = y == 2 ? 6 : 5;
            int endX = y == 2 ? 10 : (y == 3 ? 12 : 13);
            for (int x = startX; x <= endX; x++) {
                assertEquals(255, gloves.getRGB(x, y) >>> 24,
                        "protective_gloves 指間の隙間が透過のまま: (" + x + "," + y + ")");
            }
        }
    }

    @Test
    void metalScrapsShareUnifiedSilhouetteAndDistinguishByColor() throws Exception {
        Set<Integer> base = readSilhouette(METAL_SCRAPS.get(0));
        for (String id : METAL_SCRAPS) {
            assertEquals(base, readSilhouette(id), "金属くず7種のシルエット不一致: " + id);
        }
    }

    @Test
    void gearAndCircularPartsHaveEightWaySymmetricSilhouettes() throws Exception {
        BufferedImage gear = readImage("/assets/ashen_frontier/textures/item/gear.png");
        assertEightWayAlphaSymmetry("gear", gear);
        for (int y = 7; y <= 8; y++) {
            for (int x = 7; x <= 8; x++) {
                assertEquals(0, gear.getRGB(x, y) >>> 24, "gear 中央2x2貫通穴: (" + x + "," + y + ")");
            }
        }

        for (String id : CIRCULAR_PARTS) {
            BufferedImage image = readImage("/assets/ashen_frontier/textures/item/" + id + ".png");
            assertEightWayAlphaSymmetry(id, image);
        }
    }

    private static Set<Integer> readSilhouette(String id) throws Exception {
        BufferedImage image = readImage("/assets/ashen_frontier/textures/item/" + id + ".png");
        Set<Integer> mask = new HashSet<>();
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                if ((image.getRGB(x, y) >>> 24) == 255) {
                    mask.add(y * 16 + x);
                }
            }
        }
        return mask;
    }

    private static void assertEightWayAlphaSymmetry(String id, BufferedImage image) {
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int a = image.getRGB(x, y) >>> 24;
                int[][] mirrors = {
                        {15 - x, y}, {x, 15 - y}, {15 - x, 15 - y},
                        {y, x}, {15 - y, x}, {y, 15 - x}, {15 - y, 15 - x}
                };
                for (int[] m : mirrors) {
                    assertEquals(a, image.getRGB(m[0], m[1]) >>> 24,
                            id + " 8方向シルエット非対称: (" + x + "," + y + ") vs (" + m[0] + "," + m[1] + ")");
                }
            }
        }
    }

    @Test
    void contaminationMeterModelReferencesOwnTexture() throws Exception {
        try (var reader = new InputStreamReader(
                getClass().getResourceAsStream("/assets/ashen_frontier/models/item/contamination_meter.json"),
                StandardCharsets.UTF_8)) {
            var model = JsonParser.parseReader(reader).getAsJsonObject();
            assertEquals("ashen_frontier:item/display_small", model.get("parent").getAsString());
            assertEquals("ashen_frontier:item/contamination_meter",
                    model.getAsJsonObject("textures").get("layer0").getAsString());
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
                assertTrue(alpha == 0 || alpha == 255, id + " non-binary alpha at (" + x + "," + y + "): " + alpha);
                if (alpha == 255) {
                    int rgb = argb & 0x00FFFFFF;
                    assertNotEquals(0x000000, rgb, id + " pure black pixel at (" + x + "," + y + ")");
                    colors.add(rgb);
                    minX = Math.min(minX, x);
                    minY = Math.min(minY, y);
                    maxX = Math.max(maxX, x);
                    maxY = Math.max(maxY, y);
                }
            }
        }
        assertTrue(colors.size() >= 5 && colors.size() <= 16,
                id + " color count out of [5..16]: " + colors.size());
        assertTrue(minX >= 1 && maxX <= 14 && minY >= 1 && maxY <= 14,
                id + " outer margin violation: bbox=[" + minX + "," + minY + "]..[" + maxX + "," + maxY + "]");
    }

    private static byte[] readBytes(String path) throws Exception {
        try (InputStream in = RelicItemTextureTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path);
            return in.readAllBytes();
        }
    }

    private static BufferedImage readImage(String path) throws Exception {
        try (InputStream in = RelicItemTextureTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path);
            BufferedImage image = ImageIO.read(in);
            assertNotNull(image, path);
            return image;
        }
    }
}
