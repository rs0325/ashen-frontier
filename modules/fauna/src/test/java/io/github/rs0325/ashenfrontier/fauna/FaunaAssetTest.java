package io.github.rs0325.ashenfrontier.fauna;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class FaunaAssetTest {
    private static final Pattern JSON_KEY_PATTERN = Pattern.compile("\"([^\"]+)\"\\s*:");

    @Test
    void contaminatedMeatTextureFollows16pxStyleRules() throws Exception {
        BufferedImage img = readImage("/assets/ashen_frontier/textures/item/contaminated_meat.png");
        assertEquals(16, img.getWidth());
        assertEquals(16, img.getHeight());

        Set<Integer> rgbSet = new HashSet<>();
        int opaqueCount = 0;
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int argb = img.getRGB(x, y);
                int alpha = argb >>> 24;
                assertTrue(alpha == 0 || alpha == 255, "二値アルファ違反: (" + x + "," + y + ")=" + alpha);
                if (alpha == 255) {
                    assertTrue(x >= 1 && x <= 14 && y >= 1 && y <= 14,
                            "外周1px透明余白違反: (" + x + "," + y + ")");
                    int rgb = argb & 0x00FFFFFF;
                    assertNotEquals(0x000000, rgb, "純黒(#000000)禁止: (" + x + "," + y + ")");
                    rgbSet.add(rgb);
                    opaqueCount++;
                }
            }
        }
        assertTrue(opaqueCount >= 40, "不透明画素が少なすぎる: " + opaqueCount);
        assertTrue(rgbSet.size() >= 5 && rgbSet.size() <= 16,
                "色数は5〜16色以内: " + rgbSet.size());
    }

    @Test
    void entityTexturesHaveExpectedDimensions() throws Exception {
        BufferedImage dog = readImage("/assets/ashen_frontier/textures/entity/infected_stray_dog.png");
        assertEquals(64, dog.getWidth());
        assertEquals(32, dog.getHeight());

        BufferedImage boar = readImage("/assets/ashen_frontier/textures/entity/feral_boar.png");
        assertEquals(64, boar.getWidth());
        assertEquals(64, boar.getHeight());
    }

    @Test
    void translationsAndMaterialMassAreComplete() throws Exception {
        Set<String> enKeys = extractJsonKeys(readText("/assets/ashen_frontier/lang/en_us.json"));
        Set<String> jaKeys = extractJsonKeys(readText("/assets/ashen_frontier/lang/ja_jp.json"));
        assertEquals(enKeys, jaKeys, "en_usとja_jpのキー集合が一致すること");
        for (String key : Set.of(
                "item.ashen_frontier.contaminated_meat",
                "entity.ashen_frontier.infected_stray_dog",
                "entity.ashen_frontier.feral_boar")) {
            assertTrue(enKeys.contains(key), "en_usキー不足: " + key);
            assertTrue(jaKeys.contains(key), "ja_jpキー不足: " + key);
        }

        String material = readText("/data/ashen_frontier/data_maps/item/material.json");
        assertTrue(material.contains("\"ashen_frontier:contaminated_meat\""), "汚染肉の質量定義が存在する");
        assertTrue(Pattern.compile("\"mass_kg\"\\s*:\\s*0\\.4\\b").matcher(material).find(),
                "汚染肉の単位質量は0.4kg");
    }

    private static Set<String> extractJsonKeys(String json) {
        Set<String> keys = new HashSet<>();
        Matcher matcher = JSON_KEY_PATTERN.matcher(json);
        while (matcher.find()) {
            keys.add(matcher.group(1));
        }
        return keys;
    }

    private static BufferedImage readImage(String path) throws Exception {
        try (InputStream in = FaunaAssetTest.class.getResourceAsStream(path)) {
            assertNotNull(in, "リソースが見つかりません: " + path);
            BufferedImage image = ImageIO.read(in);
            assertNotNull(image, "画像を読み込めません: " + path);
            return image;
        }
    }

    private static String readText(String path) throws Exception {
        try (InputStream in = FaunaAssetTest.class.getResourceAsStream(path)) {
            assertNotNull(in, "リソースが見つかりません: " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
