package io.github.rs0325.ashenfrontier.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MaterialRefreshTest {
    private static final List<String> VARIANT_CUBES = List.of(
            "cracked_concrete", "cracked_reinforced_concrete", "cracked_brickwork",
            "weathered_concrete", "weathered_reinforced_concrete", "weathered_brickwork",
            "weathered_asphalt", "raveled_asphalt");

    private static final Set<String> PCON_POINTS = Set.of("3,3", "3,12", "12,3", "12,12");
    private static final Set<Integer> REBAR_NEAR = Set.of(2, 3, 4, 5, 10, 11, 12, 13);

    @Test
    void concreteAndRcBaseFacesStayWithinTargetHsvRangeAndUnifyFloorFaces() throws Exception {
        for (String id : List.of("concrete_floor", "reinforced_concrete_floor")) {
            assertNull(getClass().getResource("/assets/ashen_frontier/textures/block/" + id + "_top.png"), id);
            assertNull(getClass().getResource("/assets/ashen_frontier/textures/block/" + id + "_side.png"), id);
            var img = texture(id);
            double minV = Double.POSITIVE_INFINITY, maxV = Double.NEGATIVE_INFINITY;
            double minS = Double.POSITIVE_INFINITY, maxS = Double.NEGATIVE_INFINITY;
            double sumV = 0, sumV2 = 0;
            int count = 0;
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    float[] hsv = hsv(img.getRGB(x, y));
                    double h = hsv[0] * 360.0, s = hsv[1] * 100.0, v = hsv[2] * 100.0;
                    if (id.equals("reinforced_concrete_floor") && PCON_POINTS.contains(x + "," + y)) {
                        assertTrue(v >= 52.5 && v <= 54.0, "Pコン跡の明度: " + v);
                        assertTrue(s <= 10.0, "健全RCに錆彩度なし: " + s);
                        continue;
                    }
                    assertTrue(h >= 38.0 && h <= 50.0, id + " H=" + h);
                    assertTrue(s >= 5.5 && s <= 7.0, id + " S=" + s);
                    assertTrue(v >= 54.2 && v <= 55.8, id + " V=" + v);
                    minV = Math.min(minV, v);
                    maxV = Math.max(maxV, v);
                    minS = Math.min(minS, s);
                    maxS = Math.max(maxS, s);
                    sumV += v;
                    sumV2 += v * v;
                    count++;
                }
            }
            double meanV = sumV / count;
            double stdV = Math.sqrt(Math.max(0.0, sumV2 / count - meanV * meanV));
            assertTrue(maxV - minV <= 1.6, id + " ΔV=" + (maxV - minV));
            assertTrue(stdV <= 0.45, id + " σ_V=" + stdV);
            assertTrue(maxS - minS <= 1.5, id + " ΔS=" + (maxS - minS));
        }
    }

    @Test
    void tileTexturesHaveLowSeamJumpAndWeatheredEdgesBlendToBase() throws Exception {
        var tiles = new java.util.ArrayList<>(List.of(
                "concrete_floor", "reinforced_concrete_floor",
                "corroded_steel_floor_top", "corroded_steel_floor_side",
                "firebrick_floor_top", "firebrick_floor_side",
                "insulation_floor_top", "insulation_floor_side",
                "chemical_tile_floor_top", "chemical_tile_floor_side",
                "shielding_floor_top", "shielding_floor_side",
                "composite_floor_top", "composite_floor_side",
                "intact_brickwork", "intact_asphalt", "weathered_timber", "split_timber",
                "lightly_broken_concrete", "broken_concrete", "severely_broken_concrete",
                "lightly_broken_hollow_concrete", "broken_hollow_concrete", "severely_broken_hollow_concrete",
                "lightly_spalled_brickwork", "spalled_brickwork", "severely_spalled_brickwork",
                "lightly_spalled_reinforced_concrete_mesh", "spalled_reinforced_concrete_mesh", "severely_spalled_reinforced_concrete_mesh"));
        for (String id : VARIANT_CUBES) {
            tiles.add(id);
            for (int v = 2; v <= 4; v++) tiles.add(id + "_v" + v);
        }
        for (String name : tiles) {
            var img = texture(name);
            double lr = 0, tb = 0;
            for (int i = 0; i < 16; i++) {
                lr += rgbDist(img.getRGB(0, i), img.getRGB(15, i));
                tb += rgbDist(img.getRGB(i, 0), img.getRGB(i, 15));
            }
            assertTrue(lr / 16.0 <= 3.0, name + " left-right ΔRGB=" + (lr / 16.0));
            assertTrue(tb / 16.0 <= 3.0, name + " top-bottom ΔRGB=" + (tb / 16.0));
        }

        // 異段階間の外縁整合（風化コンクリート・RCの外縁が健全母材色へフェード）
        var base = texture("concrete_floor");
        for (String id : List.of("weathered_concrete", "weathered_reinforced_concrete")) {
            var img = texture(id);
            double edgeDiff = 0;
            int n = 0;
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    if (x == 0 || x == 15 || y == 0 || y == 15) {
                        edgeDiff += rgbDist(img.getRGB(x, y), base.getRGB(x, y));
                        n++;
                    }
                }
            }
            assertTrue(edgeDiff / n <= 3.0, id + " 外縁母材整合 ΔRGB=" + (edgeDiff / n));
        }
    }

    @Test
    void variantCubesEmitWeightedArraysWithoutBrickworkRotationAndMatchCrackAnchors() throws Exception {
        for (String id : VARIANT_CUBES) {
            var state = json("blockstates/" + id);
            var raw = state.getAsJsonObject("variants").get("");
            assertTrue(raw.isJsonArray(), id + " should have multiple variants");
            JsonArray arr = raw.getAsJsonArray();
            assertEquals(4, arr.size(), id);
            var pixelHashes = new HashSet<Integer>();
            for (int i = 0; i < arr.size(); i++) {
                var obj = arr.get(i).getAsJsonObject();
                assertFalse(obj.has("x"), id + " must not rotate X");
                assertFalse(obj.has("y"), id + " must not rotate Y");
                String expectedName = i == 0 ? id : id + "_v" + (i + 1);
                assertEquals("ashen_frontier:block/" + expectedName, obj.get("model").getAsString(), id);
                var model = json("models/block/" + expectedName);
                assertEquals("minecraft:block/cube_all", model.get("parent").getAsString(), expectedName);
                var img = texture(expectedName);
                pixelHashes.add(imageHash(img));
            }
            assertEquals(4, pixelHashes.size(), id + " variants must be visually distinct");
        }

        // brickwork 全面cube blockstateに回転が含まれないこと
        for (String id : List.of("intact_brickwork", "weathered_brickwork", "cracked_brickwork")) {
            var raw = json("blockstates/" + id).getAsJsonObject("variants").get("");
            var list = raw.isJsonArray() ? raw.getAsJsonArray() : new JsonArray();
            if (!raw.isJsonArray()) list.add(raw);
            for (var el : list) {
                var obj = el.getAsJsonObject();
                assertFalse(obj.has("x"), id + " has x rotation");
                assertFalse(obj.has("y"), id + " has y rotation");
            }
        }

        // ひびアンカー座標の一致・端フェード・RC錆汁の検証
        assertCrackAnchors("cracked_concrete", new int[][]{{8, 0}, {8, 15}, {0, 8}, {15, 8}}, false);
        assertCrackAnchors("cracked_reinforced_concrete", new int[][]{{3, 0}, {3, 15}, {0, 12}, {15, 12}}, true);
        assertCrackAnchors("cracked_brickwork", new int[][]{{2, 0}, {2, 15}, {0, 6}, {15, 6}}, false);
    }

    @Test
    void spalledRcStagesHaveDistinctTexturesAndProgressiveRustNearRebar() throws Exception {
        String[] ids = {
                "lightly_spalled_reinforced_concrete_mesh",
                "spalled_reinforced_concrete_mesh",
                "severely_spalled_reinforced_concrete_mesh"
        };
        var hashes = new HashSet<Integer>();
        double[] meanSat = new double[3];
        double[] maxSat = new double[3];
        for (int i = 0; i < 3; i++) {
            var img = texture(ids[i]);
            hashes.add(imageHash(img));
            double sum = 0;
            int count = 0;
            for (int y = 2; y <= 13; y++) {
                for (int x = 2; x <= 13; x++) {
                    if (REBAR_NEAR.contains(x) || REBAR_NEAR.contains(y)) {
                        double s = hsv(img.getRGB(x, y))[1] * 100.0;
                        sum += s;
                        maxSat[i] = Math.max(maxSat[i], s);
                        count++;
                    }
                }
            }
            meanSat[i] = sum / count;
        }
        assertEquals(3, hashes.size(), "剥離RC 3段階は個別画像であること");
        assertTrue(meanSat[0] < meanSat[1] && meanSat[1] < meanSat[2],
                "鉄筋近傍彩度の単調増加: " + meanSat[0] + "/" + meanSat[1] + "/" + meanSat[2]);
        assertTrue(maxSat[0] >= 18.0 && maxSat[0] <= 28.0, "軽度最大彩度: " + maxSat[0]);
        assertTrue(maxSat[1] >= 25.0 && maxSat[1] <= 38.0, "中度最大彩度: " + maxSat[1]);
        assertTrue(maxSat[2] >= 28.0 && maxSat[2] <= 42.0, "重度最大彩度: " + maxSat[2]);
    }

    private void assertCrackAnchors(String id, int[][] anchors, boolean expectRust) throws Exception {
        int refColor = texture(id).getRGB(anchors[0][0], anchors[0][1]);
        for (int v = 1; v <= 4; v++) {
            var img = texture(v == 1 ? id : id + "_v" + v);
            for (int[] pt : anchors) {
                assertEquals(refColor, img.getRGB(pt[0], pt[1]), id + " v" + v + " anchor mismatch");
            }
            boolean hasRust = false;
            for (int y = 2; y <= 13; y++) {
                for (int x = 2; x <= 13; x++) {
                    float[] hsv = hsv(img.getRGB(x, y));
                    double s = hsv[1] * 100.0;
                    if (s >= 22.0 && s <= 34.0) hasRust = true;
                }
            }
            if (expectRust) assertTrue(hasRust, id + " v" + v + " 錆汁縁が不足");
        }
    }

    private BufferedImage texture(String name) throws Exception {
        var url = getClass().getResource("/assets/ashen_frontier/textures/block/" + name + ".png");
        assertNotNull(url, "missing texture: " + name);
        return ImageIO.read(url);
    }

    private JsonObject json(String path) throws Exception {
        var url = getClass().getResource("/assets/ashen_frontier/" + path + ".json");
        assertNotNull(url, "missing json: " + path);
        try (var reader = new InputStreamReader(url.openStream(), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private static float[] hsv(int argb) {
        return Color.RGBtoHSB((argb >> 16) & 0xff, (argb >> 8) & 0xff, argb & 0xff, null);
    }

    private static double rgbDist(int a, int b) {
        int dr = ((a >> 16) & 0xff) - ((b >> 16) & 0xff);
        int dg = ((a >> 8) & 0xff) - ((b >> 8) & 0xff);
        int db = (a & 0xff) - (b & 0xff);
        return Math.sqrt(dr * dr + dg * dg + db * db);
    }

    private static int imageHash(BufferedImage img) {
        int h = 1;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                h = 31 * h + img.getRGB(x, y);
            }
        }
        return h;
    }
}
