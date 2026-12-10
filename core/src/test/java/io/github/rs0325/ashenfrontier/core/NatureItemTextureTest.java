package io.github.rs0325.ashenfrontier.core;

import io.github.rs0325.ashenfrontier.core.catalog.NatureCatalog;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.*;

class NatureItemTextureTest {
    private static final List<String> GROUND_CROSS_BLOCKS = List.of(
            "dead_grass",
            "fiber_bundle",
            "loose_flint",
            "fallen_branch",
            "seed_specimen",
            "fungus_specimen",
            "rubber_plant_propagule",
            "barley_crop",
            "soybean_crop",
            "leafy_crop",
            "flax_crop",
            "coppice_willow"
    );

    private static final List<String> ORE_CLUSTER_ITEMS = List.of(
            "raw_hematite", "raw_magnetite", "raw_chalcopyrite", "raw_cassiterite", "raw_galena",
            "raw_sphalerite", "raw_pentlandite", "raw_bauxite", "raw_rutile", "raw_chromite",
            "raw_pyrolusite", "raw_molybdenite", "raw_scheelite", "raw_uraninite", "raw_cobaltite",
            "raw_monazite", "raw_pyrite", "raw_apatite", "raw_sulfur", "raw_nitrate", "raw_spodumene"
    );

    private static final List<String> COAL_LUMP_ITEMS = List.of(
            "raw_peat", "raw_lignite", "raw_bituminous_coal", "raw_anthracite", "raw_graphite"
    );

    private static final List<String> DARK_MINERALS_AND_COALS = List.of(
            "raw_magnetite",
            "raw_pyrolusite",
            "raw_graphite",
            "raw_bituminous_coal",
            "raw_anthracite",
            "raw_chromite",
            "raw_lignite",
            "raw_peat",
            "raw_uraninite"
    );

    @Test
    void allNatureItemTexturesFollowStyleRulesAndHaveUniqueHashes() throws Exception {
        var items = NatureCatalog.entries().stream()
                .filter(entry -> entry.kind().equals("item"))
                .toList();
        assertEquals(38, items.size());

        Map<String, String> hashes = new HashMap<>();
        for (var entry : items) {
            String path = "/assets/ashen_frontier/textures/item/" + entry.id() + ".png";
            byte[] bytes = readBytes(path);
            BufferedImage image = readImage(path);
            assertStyleRules(entry.id(), image, false);

            String sha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            String previous = hashes.putIfAbsent(sha256, entry.id());
            assertNull(previous, "テクスチャハッシュ重複: " + entry.id() + " と " + previous);
        }
        assertEquals(38, hashes.size());
    }

    @Test
    void sharedGroundNaturalBlockTexturesFollowStyleRules() throws Exception {
        for (String id : GROUND_CROSS_BLOCKS) {
            BufferedImage image = readImage("/assets/ashen_frontier/textures/block/" + id + ".png");
            assertStyleRules(id, image, true);
        }
        BufferedImage loosePebble = readImage("/assets/ashen_frontier/textures/block/loose_pebble.png");
        assertStyleRules("loose_pebble", loosePebble, false);
    }

    @Test
    void allCropStageTexturesFollowStyleRulesAndAreDistinctPerStage() throws Exception {
        for (String crop : List.of("barley_crop", "soybean_crop", "leafy_crop", "flax_crop", "coppice_willow")) {
            Set<String> stageHashes = new HashSet<>();
            for (int stage = 0; stage < 4; stage++) {
                String id = crop + "_stage" + stage;
                String path = "/assets/ashen_frontier/textures/block/" + id + ".png";
                BufferedImage img = readImage(path);
                assertStyleRules(id, img, true);
                String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(readBytes(path)));
                assertTrue(stageHashes.add(sha), "作物段階テクスチャ重複: " + id);
            }
            assertEquals(4, stageHashes.size(), crop);
        }
    }

    @Test
    void sharedMineralTemplatesHaveIdenticalSilhouettesPerGroup() throws Exception {
        Set<Integer> oreBase = readSilhouette(ORE_CLUSTER_ITEMS.get(0));
        for (String id : ORE_CLUSTER_ITEMS) {
            assertEquals(oreBase, readSilhouette(id), "原石テンプレート群のシルエット不一致: " + id);
        }

        Set<Integer> coalBase = readSilhouette(COAL_LUMP_ITEMS.get(0));
        for (String id : COAL_LUMP_ITEMS) {
            assertEquals(coalBase, readSilhouette(id), "炭系テンプレート群のシルエット不一致: " + id);
        }

        assertNotEquals(oreBase, coalBase, "原石テンプレートと炭系テンプレートは異なるシルエットであること");
    }

    @Test
    void darkMineralsAndCoalsRemainDistinguishableByColor() throws Exception {
        Map<String, double[]> avgColors = new HashMap<>();
        for (String id : DARK_MINERALS_AND_COALS) {
            BufferedImage image = readImage("/assets/ashen_frontier/textures/item/" + id + ".png");
            double rSum = 0, gSum = 0, bSum = 0;
            int count = 0;
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    int argb = image.getRGB(x, y);
                    if ((argb >>> 24) == 255) {
                        rSum += (argb >> 16) & 0xFF;
                        gSum += (argb >> 8) & 0xFF;
                        bSum += argb & 0xFF;
                        count++;
                    }
                }
            }
            avgColors.put(id, new double[]{rSum / count, gSum / count, bSum / count});
        }
        for (int i = 0; i < DARK_MINERALS_AND_COALS.size(); i++) {
            for (int j = i + 1; j < DARK_MINERALS_AND_COALS.size(); j++) {
                String a = DARK_MINERALS_AND_COALS.get(i);
                String b = DARK_MINERALS_AND_COALS.get(j);
                double[] ca = avgColors.get(a);
                double[] cb = avgColors.get(b);
                double colorDist = Math.sqrt(Math.pow(ca[0] - cb[0], 2) + Math.pow(ca[1] - cb[1], 2) + Math.pow(ca[2] - cb[2], 2));
                assertTrue(colorDist >= 10.0, "暗色系ペアの平均色差が不足: " + a + " vs " + b + " (" + colorDist + ")");
            }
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

    private static void assertStyleRules(String id, BufferedImage image, boolean groundedCross) {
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
        assertTrue(minX >= 1 && maxX <= 14 && minY >= 1,
                id + " outer margin violation: x=[" + minX + ".." + maxX + "], minY=" + minY);
        if (groundedCross) {
            assertEquals(15, maxY, id + " cross block must touch bottom y=15");
        } else {
            assertTrue(maxY <= 14, id + " bottom margin violation: maxY=" + maxY);
        }
    }

    private static byte[] readBytes(String path) throws Exception {
        try (InputStream in = NatureItemTextureTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path);
            return in.readAllBytes();
        }
    }

    private static BufferedImage readImage(String path) throws Exception {
        try (InputStream in = NatureItemTextureTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path);
            BufferedImage image = ImageIO.read(in);
            assertNotNull(image, path);
            return image;
        }
    }
}
