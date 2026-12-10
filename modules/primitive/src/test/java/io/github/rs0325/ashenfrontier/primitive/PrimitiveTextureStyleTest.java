package io.github.rs0325.ashenfrontier.primitive;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** primitiveモジュールのアイテム・工具16種のテクスチャ作風と手持ちモデル親を検証する。 */
class PrimitiveTextureStyleTest {
    private static final List<String> ALL_ITEMS = List.of(
            "chopper", "biface", "stone_flake",
            "cordage", "fiber_cloth", "tool_handle",
            "hafted_axe", "stone_adze", "digging_stick", "fire_drill", "tinder",
            "green_pot", "dried_pot", "ceramic_pot", "ceramic_lid", "ceramic_tube"
    );

    private static final Set<String> SYMMETRIC_ITEMS = Set.of("tool_handle", "digging_stick", "biface");
    private static final List<String> HANDHELD_TOOLS = List.of("hafted_axe", "stone_adze", "digging_stick", "fire_drill");

    @Test
    void allSixteenTexturesMeetPixelArtStyleRulesAndAreUnique() throws IOException, NoSuchAlgorithmException {
        Map<String, String> hashes = new HashMap<>();
        MessageDigest sha256 = MessageDigest.getInstance("SHA-256");

        for (String name : ALL_ITEMS) {
            String path = "/assets/ashen_frontier/textures/item/" + name + ".png";
            BufferedImage img;
            try (InputStream stream = PrimitiveTextureStyleTest.class.getResourceAsStream(path)) {
                assertNotNull(stream, "Missing texture: " + path);
                img = ImageIO.read(stream);
            }
            assertNotNull(img, "Unreadable PNG: " + path);
            assertEquals(16, img.getWidth(), name + " width");
            assertEquals(16, img.getHeight(), name + " height");

            Set<Integer> colors = new HashSet<>();
            int minX = 16, minY = 16, maxX = -1, maxY = -1;
            sha256.reset();

            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    int argb = img.getRGB(x, y);
                    int alpha = (argb >>> 24) & 0xFF;
                    int rgb = argb & 0x00FFFFFF;
                    assertTrue(alpha == 0 || alpha == 255, name + " non-binary alpha at (" + x + "," + y + "): " + alpha);

                    sha256.update((byte) ((argb >>> 24) & 0xFF));
                    sha256.update((byte) ((argb >>> 16) & 0xFF));
                    sha256.update((byte) ((argb >>> 8) & 0xFF));
                    sha256.update((byte) (argb & 0xFF));

                    if (alpha == 255) {
                        assertNotEquals(0x000000, rgb, name + " pure black outline at (" + x + "," + y + ")");
                        colors.add(rgb);
                        minX = Math.min(minX, x);
                        minY = Math.min(minY, y);
                        maxX = Math.max(maxX, x);
                        maxY = Math.max(maxY, y);
                    }
                }
            }

            assertTrue(minX >= 1 && maxX <= 14 && minY >= 1 && maxY <= 14,
                    name + " violates 1px margin: bbox=(" + minX + "," + minY + ")..(" + maxX + "," + maxY + ")");
            assertTrue(colors.size() >= 5 && colors.size() <= 16,
                    name + " color count out of [5..16]: " + colors.size());

            if (SYMMETRIC_ITEMS.contains(name)) {
                for (int y = 0; y < 16; y++) {
                    for (int x = 0; x < 16; x++) {
                        assertEquals(img.getRGB(x, y), img.getRGB(15 - y, 15 - x),
                                name + " breaks diagonal symmetry at (" + x + "," + y + ")");
                    }
                }
            }

            String digest = HexFormat.of().formatHex(sha256.digest());
            String prev = hashes.put(digest, name);
            assertNull(prev, "Duplicate texture hash between " + name + " and " + prev);
        }
    }

    @Test
    void potteryPotsShareUnifiedTemplateSilhouette() throws IOException {
        List<String> pots = List.of("green_pot", "dried_pot", "ceramic_pot");
        Set<Integer> base = null;
        for (String name : pots) {
            String path = "/assets/ashen_frontier/textures/item/" + name + ".png";
            BufferedImage img;
            try (InputStream stream = PrimitiveTextureStyleTest.class.getResourceAsStream(path)) {
                assertNotNull(stream, "Missing texture: " + path);
                img = ImageIO.read(stream);
            }
            Set<Integer> mask = new HashSet<>();
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    if (((img.getRGB(x, y) >>> 24) & 0xFF) == 255) {
                        mask.add(y * 16 + x);
                    }
                }
            }
            if (base == null) {
                base = mask;
            } else {
                assertEquals(base, mask, "土器鍋3種のシルエット不一致: " + name);
            }
        }
    }

    @Test
    void handheldToolsUseMinecraftHandheldParentModel() throws IOException {
        for (String name : HANDHELD_TOOLS) {
            String path = "/assets/ashen_frontier/models/item/" + name + ".json";
            try (InputStream stream = PrimitiveTextureStyleTest.class.getResourceAsStream(path)) {
                assertNotNull(stream, "Missing item model: " + path);
                var json = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
                assertEquals("minecraft:item/handheld", json.get("parent").getAsString(), name);
            }
        }
    }
}
