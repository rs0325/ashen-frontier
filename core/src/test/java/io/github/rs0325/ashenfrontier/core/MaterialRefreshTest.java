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

    private static final int[][] PCON_CENTERS = {{3, 3}, {3, 12}, {12, 3}, {12, 12}};

    @Test
    void concreteAndRcBaseFacesStayWithinTargetHsvRangeAndUnifyFloorFaces() throws Exception {
        var pconCores = new HashSet<String>();
        var pconShadows = new HashSet<String>();
        var pconRims = new HashSet<String>();
        for (int[] c : PCON_CENTERS) {
            pconCores.add(c[0] + "," + c[1]);
            pconShadows.add(c[0] + "," + (c[1] - 1));
            pconShadows.add((c[0] - 1) + "," + c[1]);
            pconRims.add(c[0] + "," + (c[1] + 1));
            pconRims.add((c[0] + 1) + "," + c[1]);
        }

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
                    String key = x + "," + y;
                    if (id.equals("reinforced_concrete_floor")
                            && (pconCores.contains(key) || pconShadows.contains(key) || pconRims.contains(key))) {
                        continue;
                    }
                    float[] hsv = hsv(img.getRGB(x, y));
                    double h = hsv[0] * 360.0, s = hsv[1] * 100.0, v = hsv[2] * 100.0;
                    assertTrue(h >= 38.0 && h <= 50.0, id + " H=" + h);
                    assertTrue(s >= 4.0 && s <= 6.0, id + " S=" + s);
                    assertTrue(v >= 67.5 && v <= 69.5, id + " V=" + v);
                    minV = Math.min(minV, v);
                    maxV = Math.max(maxV, v);
                    minS = Math.min(minS, s);
                    maxS = Math.max(maxS, s);
                    sumV += v;
                    sumV2 += v * v;
                    count++;
                }
            }
            assertEquals(id.equals("reinforced_concrete_floor") ? 236 : 256, count, id + " base pixel count");
            double meanV = sumV / count;
            double stdV = Math.sqrt(Math.max(0.0, sumV2 / count - meanV * meanV));
            assertTrue(maxV - minV <= 1.8, id + " ΔV=" + (maxV - minV));
            assertTrue(stdV <= 0.50, id + " σ_V=" + stdV);
            assertTrue(maxS - minS <= 1.5, id + " ΔS=" + (maxS - minS));

            if (id.equals("reinforced_concrete_floor")) {
                for (int[] c : PCON_CENTERS) {
                    float[] core = hsv(img.getRGB(c[0], c[1]));
                    double ch = core[0] * 360.0, cs = core[1] * 100.0, cv = core[2] * 100.0;
                    assertTrue(ch >= 38.0 && ch <= 50.0, "Pコン核H=" + ch);
                    assertTrue(cs >= 5.0 && cs <= 9.5, "Pコン核S=" + cs);
                    assertTrue(cv >= 42.0 && cv <= 50.0, "Pコン核V=" + cv);
                    assertTrue(meanV - cv >= 16.0, "Pコン核ΔV=" + (meanV - cv));

                    double upV = hsv(img.getRGB(c[0], c[1] - 1))[2] * 100.0;
                    double leftV = hsv(img.getRGB(c[0] - 1, c[1]))[2] * 100.0;
                    double downV = hsv(img.getRGB(c[0], c[1] + 1))[2] * 100.0;
                    double rightV = hsv(img.getRGB(c[0] + 1, c[1]))[2] * 100.0;
                    assertTrue(upV >= 60.5 && upV <= 65.5, "Pコン上影V=" + upV);
                    assertTrue(leftV >= 60.5 && leftV <= 65.5, "Pコン左影V=" + leftV);
                    assertTrue(downV >= 67.0 && downV <= 72.0, "Pコン下縁V=" + downV);
                    assertTrue(rightV >= 67.0 && rightV <= 72.0, "Pコン右縁V=" + rightV);
                    assertTrue(downV > upV && rightV > leftV, "Pコン方向性陰影コントラスト");
                }
            }
        }
    }

    @Test
    void concreteAndRcFencesStayWithinBaseHsvRangeAndRcFenceDrawsPcon() throws Exception {
        for (String id : List.of("concrete_fence", "reinforced_concrete_fence")) {
            var img = texture(id);
            double sumR = 0, sumG = 0, sumB = 0;
            int count = img.getWidth() * img.getHeight();
            for (int y = 0; y < img.getHeight(); y++) {
                for (int x = 0; x < img.getWidth(); x++) {
                    int argb = img.getRGB(x, y);
                    sumR += (argb >> 16) & 0xff;
                    sumG += (argb >> 8) & 0xff;
                    sumB += argb & 0xff;
                }
            }
            float[] meanHsv = Color.RGBtoHSB(
                    (int) Math.round(sumR / count),
                    (int) Math.round(sumG / count),
                    (int) Math.round(sumB / count),
                    null);
            double h = meanHsv[0] * 360.0, s = meanHsv[1] * 100.0, v = meanHsv[2] * 100.0;
            assertTrue(h >= 38.0 && h <= 50.0, id + " mean H=" + h);
            assertTrue(s >= 4.0 && s <= 6.0, id + " mean S=" + s);
            assertTrue(v >= 67.5 && v <= 69.5, id + " mean V=" + v);
        }

        // 無筋 concrete_fence にはPコンがなく全画素が明るい母材範囲内
        var plainFence = texture("concrete_fence");
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                float[] c = hsv(plainFence.getRGB(x, y));
                double s = c[1] * 100.0, v = c[2] * 100.0;
                assertTrue(s >= 4.0 && s <= 6.0, "concrete_fence S=" + s);
                assertTrue(v >= 67.5 && v <= 69.5, "concrete_fence にPコン等暗部画素が混入 V=" + v);
            }
        }
        assertEquals("minecraft:block/fence_post", json("models/block/concrete_fence_post").get("parent").getAsString());
        assertEquals("minecraft:block/fence_side", json("models/block/concrete_fence_side").get("parent").getAsString());

        // 鉄筋コンクリート柵（reinforced_concrete_fence）のPコンUV・画素検証
        var rcFence = texture("reinforced_concrete_fence");
        var rcState = json("blockstates/reinforced_concrete_fence").getAsJsonArray("multipart");
        assertEquals(5, rcState.size(), "reinforced_concrete_fence multipart数");

        // 縦柱 post: 上面・下面に中央Pコン、4側面にレールと同じ高さ(v=2, 8)のPコン
        var postElements = json("models/block/reinforced_concrete_fence_post").getAsJsonArray("elements");
        assertEquals(1, postElements.size(), "RC柵 post 要素数");
        var postElement = postElements.get(0).getAsJsonObject();
        for (String cap : List.of("up", "down")) {
            int[] uv = faceUv(postElement, cap);
            int u0 = uv[0], v0 = uv[1], u1 = uv[2], v1 = uv[3];
            assertEquals(4, u1 - u0, "RC柵柱" + cap + "幅4px");
            assertEquals(4, v1 - v0, "RC柵柱" + cap + "高さ4px");
            int coreCount = 0;
            for (int py = v0; py < v1; py++) {
                for (int px = u0; px < u1; px++) {
                    double pv = hsv(rcFence.getRGB(px, py))[2] * 100.0;
                    if (pv >= 42.0 && pv <= 50.0) coreCount++;
                }
            }
            assertEquals(1, coreCount, "RC柵柱" + cap + "の中央Pコン核数");
        }
        for (String sideDir : List.of("north", "south", "west", "east")) {
            int[] uv = faceUv(postElement, sideDir);
            int u0 = uv[0], v0 = uv[1], u1 = uv[2], v1 = uv[3];
            assertEquals(4, u1 - u0, "RC柵柱側面" + sideDir + "幅4px");
            assertEquals(16, v1 - v0, "RC柵柱側面" + sideDir + "高さ16px");
            var coreRows = new java.util.ArrayList<Integer>();
            for (int py = v0; py < v1; py++) {
                for (int px = u0; px < u1; px++) {
                    double pv = hsv(rcFence.getRGB(px, py))[2] * 100.0;
                    if (pv >= 42.0 && pv <= 50.0) {
                        coreRows.add(py - v0);
                        double topV = hsv(rcFence.getRGB(px, py - 1))[2] * 100.0;
                        double botV = hsv(rcFence.getRGB(px, py + 1))[2] * 100.0;
                        assertTrue(topV >= 60.5 && topV <= 65.5, "RC柵柱側面Pコン上影V=" + topV);
                        assertTrue(botV >= 67.0 && botV <= 72.0, "RC柵柱側面Pコン下縁V=" + botV);
                    }
                }
            }
            assertEquals(List.of(2, 8), coreRows, "RC柵柱側面" + sideDir + "のレール高さ(v=2,8)Pコン");
        }

        // 横木 side: 上下2本ともPコンなし（全側面が明るい母材範囲内）
        var sideElements = json("models/block/reinforced_concrete_fence_side").getAsJsonArray("elements");
        assertEquals(2, sideElements.size(), "RC柵 side 横木2本");
        for (int i = 0; i < 2; i++) {
            var rail = sideElements.get(i).getAsJsonObject();
            var faces = rail.getAsJsonObject("faces");
            for (String faceDir : List.of("north", "west", "east", "up", "down")) {
                var uv = faces.getAsJsonObject(faceDir).getAsJsonArray("uv");
                int u0 = uv.get(0).getAsInt(), v0 = uv.get(1).getAsInt(), u1 = uv.get(2).getAsInt(), v1 = uv.get(3).getAsInt();
                for (int py = v0; py < v1; py++) {
                    for (int px = u0; px < u1; px++) {
                        double pv = hsv(rcFence.getRGB(px, py))[2] * 100.0;
                        assertTrue(pv >= 67.5 && pv <= 69.5, "RC柵横木" + i + "面" + faceDir + "にPコンが混入 V=" + pv);
                    }
                }
            }
        }

        // インベントリモデルも柱2本の上下面・側面Pコンと横木無地を持つこと
        var invElements = json("models/block/reinforced_concrete_fence_inventory").getAsJsonArray("elements");
        int invPostCaps = 0;
        int invPostSides = 0;
        int invRailSides = 0;
        for (var el : invElements) {
            var faces = el.getAsJsonObject().getAsJsonObject("faces");
            if (faces.has("up")) {
                var uv = faces.getAsJsonObject("up").getAsJsonArray("uv");
                if (uv.get(0).getAsInt() == 10 && uv.get(1).getAsInt() == 1 && uv.get(2).getAsInt() == 14 && uv.get(3).getAsInt() == 5) {
                    invPostCaps++;
                }
            }
            if (faces.has("west")) {
                var uv = faces.getAsJsonObject("west").getAsJsonArray("uv");
                if (uv.get(0).getAsInt() == 6 && uv.get(1).getAsInt() == 0 && uv.get(2).getAsInt() == 10 && uv.get(3).getAsInt() == 16) {
                    invPostSides++;
                } else if (uv.get(0).getAsInt() == 0 && uv.get(1).getAsInt() == 0 && uv.get(2).getAsInt() == 6 && uv.get(3).getAsInt() == 3) {
                    invRailSides++;
                }
            }
        }
        assertEquals(2, invPostCaps, "RC柵 inventory 柱2本の上下面Pコン");
        assertEquals(2, invPostSides, "RC柵 inventory 柱2本の側面Pコン");
        assertEquals(2, invRailSides, "RC柵 inventory 横木2本の無地側面");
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

        // ひびアンカー座標一致・端3px直線禁止・角割れ・非単一十字・軸平行連続長上限の検証
        int[][] concreteAnchors = {{6, 0}, {6, 15}, {0, 10}, {15, 10}};
        int[][] brickAnchors = {{2, 0}, {2, 15}, {0, 6}, {15, 6}};
        assertCrackGeometry("cracked_concrete", "concrete_floor", concreteAnchors);
        assertCrackGeometry("cracked_reinforced_concrete", "concrete_floor", concreteAnchors);
        assertCrackGeometry("cracked_brickwork", "intact_brickwork", brickAnchors);

        // RCと無筋コンクリートのひび割れ全4 variant完全一致
        for (int v = 1; v <= 4; v++) {
            String suffix = v == 1 ? "" : "_v" + v;
            var concrete = texture("cracked_concrete" + suffix);
            var rc = texture("cracked_reinforced_concrete" + suffix);
            assertEquals(imageHash(concrete), imageHash(rc), "cracked RC/concrete mismatch v" + v);
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    assertEquals(concrete.getRGB(x, y), rc.getRGB(x, y), "pixel mismatch v" + v + " (" + x + "," + y + ")");
                }
            }
        }
    }

    @Test
    void rcStagesHaveNoRebarRustAndSpalledRcProgressesInLowSaturationFracture() throws Exception {
        var allRc = new java.util.ArrayList<>(List.of(
                "reinforced_concrete_floor",
                "reinforced_concrete_fence",
                "lightly_spalled_reinforced_concrete_mesh",
                "spalled_reinforced_concrete_mesh",
                "severely_spalled_reinforced_concrete_mesh",
                "concrete_rubble",
                "reinforced_concrete_rubble"));
        for (String base : List.of("weathered_reinforced_concrete", "cracked_reinforced_concrete")) {
            allRc.add(base);
            for (int v = 2; v <= 4; v++) allRc.add(base + "_v" + v);
        }
        for (String id : allRc) {
            var img = texture(id);
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    double s = hsv(img.getRGB(x, y))[1] * 100.0;
                    assertTrue(s <= 10.5, id + " 高彩度錆画素が残存 S=" + s + " at (" + x + "," + y + ")");
                }
            }
        }

        String[] spalledIds = {
                "lightly_spalled_reinforced_concrete_mesh",
                "spalled_reinforced_concrete_mesh",
                "severely_spalled_reinforced_concrete_mesh"
        };
        var hashes = new HashSet<Integer>();
        double[] meanV = new double[3];
        double[] stdV = new double[3];
        for (int i = 0; i < 3; i++) {
            var img = texture(spalledIds[i]);
            hashes.add(imageHash(img));
            double sum = 0, sum2 = 0;
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    float[] c = hsv(img.getRGB(x, y));
                    double h = c[0] * 360.0, s = c[1] * 100.0, v = c[2] * 100.0;
                    assertTrue(h >= 38.0 && h <= 50.0, spalledIds[i] + " H=" + h);
                    assertTrue(s >= 4.5 && s <= 8.5, spalledIds[i] + " S=" + s);
                    assertTrue(v >= 57.5 && v <= 66.5, spalledIds[i] + " V=" + v);
                    sum += v;
                    sum2 += v * v;
                }
            }
            meanV[i] = sum / 256.0;
            stdV[i] = Math.sqrt(Math.max(0.0, sum2 / 256.0 - meanV[i] * meanV[i]));
        }
        assertEquals(3, hashes.size(), "剥離RC 3段階は個別画像であること");
        assertTrue(meanV[0] > meanV[1] && meanV[1] > meanV[2],
                "剥離RC明度の段階低下: " + meanV[0] + "/" + meanV[1] + "/" + meanV[2]);
        assertTrue(stdV[0] < stdV[1] && stdV[1] < stdV[2],
                "剥離RC凹凸コントラストの段階増加: " + stdV[0] + "/" + stdV[1] + "/" + stdV[2]);
    }

    @Test
    void steelBeamTexturesHaveLowSeamJumpAndNoEdgeBandDiscoloration() throws Exception {
        for (String id : List.of("intact_steel_beam", "weathered_steel_beam", "pitted_steel_beam", "section_loss_steel_beam")) {
            var img = texture(id);
            double lr = 0, tb = 0;
            for (int i = 0; i < 16; i++) {
                lr += rgbDist(img.getRGB(0, i), img.getRGB(15, i));
                tb += rgbDist(img.getRGB(i, 0), img.getRGB(i, 15));
            }
            assertTrue(lr / 16.0 <= 2.5, id + " left-right ΔRGB=" + (lr / 16.0));
            assertTrue(tb / 16.0 <= 2.5, id + " top-bottom ΔRGB=" + (tb / 16.0));

            double topS = meanSaturation(img, 0, 1);
            double y1S = meanSaturation(img, 1, 2);
            double botS = meanSaturation(img, 15, 16);
            double midS = meanSaturation(img, 4, 12);
            assertTrue(Math.abs(topS - midS) <= 6.0, id + " 上端彩度乖離 topS=" + topS + " midS=" + midS);
            assertTrue(Math.abs(y1S - midS) <= 6.0, id + " y=1彩度乖離 y1S=" + y1S + " midS=" + midS);
            assertTrue(Math.abs(botS - midS) <= 6.0, id + " 下端彩度乖離 botS=" + botS + " midS=" + midS);
            if (id.equals("intact_steel_beam")) {
                assertTrue(topS <= 5.0 && y1S <= 5.0 && botS <= 5.0,
                        "intact_steel_beam に赤茶・青灰帯が残存 topS=" + topS + " y1S=" + y1S + " botS=" + botS);
            }
        }
    }

    private static double meanSaturation(BufferedImage img, int yFrom, int yTo) {
        double sumR = 0, sumG = 0, sumB = 0;
        int n = 0;
        for (int y = yFrom; y < yTo; y++) {
            for (int x = 0; x < 16; x++) {
                int argb = img.getRGB(x, y);
                sumR += (argb >> 16) & 0xff;
                sumG += (argb >> 8) & 0xff;
                sumB += argb & 0xff;
                n++;
            }
        }
        return Color.RGBtoHSB((int) Math.round(sumR / n), (int) Math.round(sumG / n), (int) Math.round(sumB / n), null)[1] * 100.0;
    }

    private void assertCrackGeometry(String id, String baseId, int[][] anchors) throws Exception {
        var base = texture(baseId);
        int refColor = texture(id).getRGB(anchors[0][0], anchors[0][1]);
        var anchorSet = new HashSet<String>();
        for (int[] pt : anchors) anchorSet.add(pt[0] + "," + pt[1]);

        for (int v = 1; v <= 4; v++) {
            String name = v == 1 ? id : id + "_v" + v;
            var img = texture(name);
            for (int[] pt : anchors) {
                assertEquals(refColor, img.getRGB(pt[0], pt[1]), name + " anchor mismatch");
            }
            boolean[][] crack = new boolean[16][16];
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    double vb = hsv(base.getRGB(x, y))[2] * 100.0;
                    double vi = hsv(img.getRGB(x, y))[2] * 100.0;
                    if (vb - vi >= 5.0) crack[y][x] = true;
                }
            }
            // dist=0 で暗化されているのは対辺アンカー4点のみ
            var dist0 = new HashSet<String>();
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    if (crack[y][x] && Math.min(Math.min(x, 15 - x), Math.min(y, 15 - y)) == 0) {
                        dist0.add(x + "," + y);
                    }
                }
            }
            assertEquals(anchorSet, dist0, name + " dist=0 crack pixels must match anchors only");

            // アンカー直後 dist<=2 で屈曲（辺に垂直な3px連続直線禁止）
            for (int[] pt : anchors) {
                int ax = pt[0], ay = pt[1];
                if (ay == 0) assertFalse(crack[0][ax] && crack[1][ax] && crack[2][ax], name + " 3px straight from T");
                else if (ay == 15) assertFalse(crack[15][ax] && crack[14][ax] && crack[13][ax], name + " 3px straight from B");
                else if (ax == 0) assertFalse(crack[ay][0] && crack[ay][1] && crack[ay][2], name + " 3px straight from L");
                else if (ax == 15) assertFalse(crack[ay][15] && crack[ay][14] && crack[ay][13], name + " 3px straight from R");
            }

            // 軸平行連続ひび長 <= 4px
            int maxRun = 0;
            for (int y = 0; y < 16; y++) {
                int run = 0;
                for (int x = 0; x < 16; x++) {
                    run = crack[y][x] ? run + 1 : 0;
                    maxRun = Math.max(maxRun, run);
                }
            }
            for (int x = 0; x < 16; x++) {
                int run = 0;
                for (int y = 0; y < 16; y++) {
                    run = crack[y][x] ? run + 1 : 0;
                    maxRun = Math.max(maxRun, run);
                }
            }
            assertTrue(maxRun <= 4, name + " max axis-parallel crack run=" + maxRun);

            // 非単一十字構成（4アンカーが単一の8連結成分に収まらないこと）
            int[][] comp = new int[16][16];
            int cid = 0;
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    if (!crack[y][x] || comp[y][x] != 0) continue;
                    cid++;
                    var q = new java.util.ArrayDeque<int[]>();
                    q.add(new int[]{x, y});
                    comp[y][x] = cid;
                    while (!q.isEmpty()) {
                        int[] cur = q.poll();
                        for (int dy = -1; dy <= 1; dy++) {
                            for (int dx = -1; dx <= 1; dx++) {
                                if (dx == 0 && dy == 0) continue;
                                int nx = cur[0] + dx, ny = cur[1] + dy;
                                if (nx >= 0 && nx < 16 && ny >= 0 && ny < 16 && crack[ny][nx] && comp[ny][nx] == 0) {
                                    comp[ny][nx] = cid;
                                    q.add(new int[]{nx, ny});
                                }
                            }
                        }
                    }
                }
            }
            var anchorComps = new HashSet<Integer>();
            for (int[] pt : anchors) anchorComps.add(comp[pt[1]][pt[0]]);
            assertTrue(anchorComps.size() >= 2, name + " must not be single cross (+)");

            // 四隅近傍領域（[1..3,1..3] 等）へのひび到達
            int cornersReached = 0;
            int[][] cornerStarts = {{1, 1}, {12, 1}, {1, 12}, {12, 12}};
            for (int[] cs : cornerStarts) {
                boolean hit = false;
                for (int y = cs[1]; y < cs[1] + 3 && !hit; y++) {
                    for (int x = cs[0]; x < cs[0] + 3 && !hit; x++) {
                        if (crack[y][x]) hit = true;
                    }
                }
                if (hit) cornersReached++;
            }
            assertTrue(cornersReached >= 2, name + " corners reached=" + cornersReached);
        }
    }

    private static int[] faceUv(JsonObject element, String dir) {
        var face = element.getAsJsonObject("faces").getAsJsonObject(dir);
        if (face.has("uv")) {
            var uv = face.getAsJsonArray("uv");
            return new int[]{uv.get(0).getAsInt(), uv.get(1).getAsInt(), uv.get(2).getAsInt(), uv.get(3).getAsInt()};
        }
        var from = element.getAsJsonArray("from");
        var to = element.getAsJsonArray("to");
        int x0 = from.get(0).getAsInt(), y0 = from.get(1).getAsInt(), z0 = from.get(2).getAsInt();
        int x1 = to.get(0).getAsInt(), y1 = to.get(1).getAsInt(), z1 = to.get(2).getAsInt();
        return switch (dir) {
            case "up" -> new int[]{x0, z0, x1, z1};
            case "down" -> new int[]{x0, 16 - z1, x1, 16 - z0};
            case "north" -> new int[]{16 - x1, 16 - y1, 16 - x0, 16 - y0};
            case "south" -> new int[]{x0, 16 - y1, x1, 16 - y0};
            case "west" -> new int[]{z0, 16 - y1, z1, 16 - y0};
            case "east" -> new int[]{16 - z1, 16 - y1, 16 - z0, 16 - y0};
            default -> throw new IllegalArgumentException(dir);
        };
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
