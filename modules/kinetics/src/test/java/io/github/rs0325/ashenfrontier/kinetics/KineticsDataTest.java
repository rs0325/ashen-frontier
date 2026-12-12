package io.github.rs0325.ashenfrontier.kinetics;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.rs0325.ashenfrontier.core.research.ResearchTree;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KineticsDataTest {
    private static Path repoRoot() {
        Path p = Path.of("").toAbsolutePath();
        while (p != null && !Files.exists(p.resolve("settings.gradle.kts"))) {
            p = p.getParent();
        }
        return p;
    }

    private static Map<String, Double> loadAllMasses(Path root) throws IOException {
        Map<String, Double> masses = new HashMap<>();
        List<Path> files = List.of(
                root.resolve("core/src/generated/resources/data/ashen_frontier/data_maps/item/material.json"),
                root.resolve("modules/primitive/src/main/resources/data/ashen_frontier/data_maps/item/material.json"),
                root.resolve("modules/agriculture/src/main/resources/data/ashen_frontier/data_maps/item/material.json"),
                root.resolve("modules/kinetics/src/main/resources/data/ashen_frontier/data_maps/item/material.json")
        );
        for (Path file : files) {
            if (!Files.exists(file)) continue;
            JsonObject obj = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            JsonObject values = obj.getAsJsonObject("values");
            for (var entry : values.entrySet()) {
                JsonObject val = entry.getValue().getAsJsonObject();
                if (val.has("mass_kg")) {
                    masses.put(entry.getKey(), val.get("mass_kg").getAsDouble());
                }
            }
        }
        return masses;
    }

    @Test
    void allKineticsRecipesConserveMassInKg() throws IOException {
        Path root = repoRoot();
        Map<String, Double> masses = loadAllMasses(root);
        Path recipeDir = root.resolve("modules/kinetics/src/main/resources/data/ashen_frontier/recipe/kinetics");

        List<Path> recipeFiles;
        try (var stream = Files.list(recipeDir)) {
            recipeFiles = stream.filter(p -> p.toString().endsWith(".json")).toList();
        }
        assertFalse(recipeFiles.isEmpty(), "kineticsレシピが存在すること");

        for (Path file : recipeFiles) {
            JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            String type = json.get("type").getAsString();
            if (type.equals("minecraft:crafting_shaped")) {
                Map<Character, String> keyMap = new HashMap<>();
                for (var entry : json.getAsJsonObject("key").entrySet()) {
                    keyMap.put(entry.getKey().charAt(0), entry.getValue().getAsJsonObject().get("item").getAsString());
                }
                double inputMass = 0.0;
                for (JsonElement rowEl : json.getAsJsonArray("pattern")) {
                    for (char c : rowEl.getAsString().toCharArray()) {
                        if (c == ' ') continue;
                        String item = keyMap.get(c);
                        assertTrue(masses.containsKey(item), "質量定義不足: " + item + " in " + file.getFileName());
                        inputMass += masses.get(item);
                    }
                }
                JsonObject res = json.getAsJsonObject("result");
                String outId = res.get("id").getAsString();
                int count = res.has("count") ? res.get("count").getAsInt() : 1;
                assertTrue(masses.containsKey(outId), "出力質量定義不足: " + outId);
                double outputMass = masses.get(outId) * count;
                assertEquals(inputMass, outputMass, 1e-6, "組立レシピ質量不一致: " + file.getFileName());
            } else {
                var inputsArr = json.getAsJsonArray("inputs");
                var procInputs = json.getAsJsonObject("processing").getAsJsonArray("inputs");
                double inputMass = 0.0;
                for (JsonElement pe : procInputs) {
                    JsonObject po = pe.getAsJsonObject();
                    int idx = po.get("ingredient").getAsInt();
                    int cnt = po.get("count").getAsInt();
                    JsonObject ing = inputsArr.get(idx).getAsJsonObject();
                    String item = ing.has("item") ? ing.get("item").getAsString() : ing.get("items").getAsString();
                    assertTrue(masses.containsKey(item), "質量定義不足: " + item + " in " + file.getFileName());
                    inputMass += masses.get(item) * cnt;
                }
                double outputMass = 0.0;
                for (JsonElement oe : json.getAsJsonArray("outputs")) {
                    JsonObject oo = oe.getAsJsonObject();
                    String item = oo.get("id").getAsString();
                    int cnt = oo.has("count") ? oo.get("count").getAsInt() : 1;
                    assertTrue(masses.containsKey(item), "出力質量定義不足: " + item + " in " + file.getFileName());
                    outputMass += masses.get(item) * cnt;
                }
                double loss = json.getAsJsonObject("processing").has("loss_kg")
                        ? json.getAsJsonObject("processing").get("loss_kg").getAsDouble() : 0.0;
                assertEquals(inputMass, outputMass + loss, 1e-6, "加工レシピ質量収支不一致: " + file.getFileName());
            }
        }
    }

    @Test
    void researchTreeIsAcyclicAndContainsKineticsNodes() throws IOException {
        Path root = repoRoot();
        Map<String, ResearchTree.Definition> defs = new LinkedHashMap<>();
        List<Path> dirs = List.of(
                root.resolve("modules/primitive/src/main/resources/data/ashen_frontier/ashen_frontier/research"),
                root.resolve("modules/kinetics/src/main/resources/data/ashen_frontier/ashen_frontier/research")
        );
        for (Path base : dirs) {
            try (var walk = Files.walk(base)) {
                for (Path f : walk.filter(p -> p.toString().endsWith(".json")).toList()) {
                    String rel = base.relativize(f).toString().replace('\\', '/');
                    String id = "ashen_frontier:" + rel.substring(0, rel.length() - 5);
                    JsonObject o = JsonParser.parseString(Files.readString(f)).getAsJsonObject();
                    List<String> prereqs = new ArrayList<>();
                    o.getAsJsonArray("prerequisites").forEach(e -> prereqs.add(e.getAsString()));
                    List<ResearchTree.Condition> conds = new ArrayList<>();
                    o.getAsJsonArray("conditions").forEach(e -> {
                        JsonObject c = e.getAsJsonObject();
                        conds.add(new ResearchTree.Condition(c.get("type").getAsString(), c.get("id").getAsString()));
                    });
                    List<String> unlocks = new ArrayList<>();
                    o.getAsJsonArray("unlocks").forEach(e -> unlocks.add(e.getAsString()));
                    defs.put(id, new ResearchTree.Definition(id, o.get("name").getAsString(),
                            o.get("description").getAsString(), prereqs, conds, unlocks));
                }
            }
        }
        ResearchTree.Resolution res = ResearchTree.resolve(defs);
        assertTrue(res.invalid().isEmpty(), "無効な研究定義がないこと: " + res.invalid());
        assertTrue(res.order().contains("ashen_frontier:t1/rotary_fundamentals"));
        assertTrue(res.order().contains("ashen_frontier:t1/power_transmission"));
        assertTrue(res.order().contains("ashen_frontier:t1/natural_prime_movers"));
        assertTrue(res.order().contains("ashen_frontier:t1/rotary_processing"));
    }

    @Test
    void soybeanOilPressingRecipeMatches18PercentYieldAndMassBalance() throws IOException {
        Path root = repoRoot();
        Map<String, Double> masses = loadAllMasses(root);
        Path oilRecipe = root.resolve("modules/kinetics/src/main/resources/data/ashen_frontier/recipe/kinetics/millstone_plant_oil.json");
        JsonObject json = JsonParser.parseString(Files.readString(oilRecipe)).getAsJsonObject();
        int soyCount = json.getAsJsonObject("processing").getAsJsonArray("inputs").get(0).getAsJsonObject().get("count").getAsInt();
        double inputKg = masses.get("ashen_frontier:soybean") * soyCount;
        double oilKg = masses.get("ashen_frontier:plant_oil");
        double residueKg = masses.get("ashen_frontier:crop_residue");
        assertEquals(0.60, inputKg, 1e-6);
        assertEquals(inputKg, oilKg + residueKg, 1e-6);
        double yield = oilKg / inputKg;
        assertTrue(yield >= 0.15 && yield <= 0.20, "大豆搾油率が現実の約18%帯に収まること: " + yield);
    }

    @Test
    void itemTexturesFollow16pxBinaryAlphaStyleRules() throws IOException {
        Path root = repoRoot();
        Path texDir = root.resolve("modules/kinetics/src/main/resources/assets/ashen_frontier/textures/item");
        List<String> expected = List.of(
                "timber_board", "woven_belt", "millstone_disc", "plant_oil", "flint_saw_blade", "wooden_mallet",
                "hand_crank", "wooden_shaft", "small_wooden_gear", "large_wooden_gear", "wooden_pulley",
                "waterwheel", "windmill"
        );
        for (String name : expected) {
            Path file = texDir.resolve(name + ".png");
            assertTrue(Files.exists(file), "テクスチャが存在すること: " + name);
            BufferedImage img = ImageIO.read(file.toFile());
            assertEquals(16, img.getWidth(), name + " width");
            assertEquals(16, img.getHeight(), name + " height");
            Set<Integer> colors = new HashSet<>();
            int minX = 16, maxX = -1, minY = 16, maxY = -1;
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    int argb = img.getRGB(x, y);
                    int alpha = (argb >>> 24) & 0xFF;
                    assertTrue(alpha == 0 || alpha == 255, name + " は二値アルファであること");
                    if (alpha == 255) {
                        int rgb = argb & 0xFFFFFF;
                        assertTrue(rgb != 0x000000, name + " に純黒(#000000)を使わないこと");
                        colors.add(rgb);
                        minX = Math.min(minX, x);
                        maxX = Math.max(maxX, x);
                        minY = Math.min(minY, y);
                        maxY = Math.max(maxY, y);
                    }
                }
            }
            assertTrue(minX >= 1 && maxX <= 14 && minY >= 1 && maxY <= 14, name + " 外周1px透明余白");
            assertTrue(colors.size() >= 5 && colors.size() <= 16, name + " 色数5〜16色: " + colors.size());
        }
    }

    @Test
    void translationsMatchBetweenEnUsAndJaJp() throws IOException {
        Path root = repoRoot();
        Path langDir = root.resolve("modules/kinetics/src/main/resources/assets/ashen_frontier_kinetics/lang");
        JsonObject en = JsonParser.parseString(Files.readString(langDir.resolve("en_us.json"))).getAsJsonObject();
        JsonObject ja = JsonParser.parseString(Files.readString(langDir.resolve("ja_jp.json"))).getAsJsonObject();
        assertEquals(en.keySet(), ja.keySet(), "en_usとja_jpの翻訳キーが完全一致すること");
        assertTrue(en.has("recipe_type.ashen_frontier.milling"), "millingレシピ型翻訳が存在すること");
        assertTrue(en.has("recipe_type.ashen_frontier.sawmilling"), "sawmillingレシピ型翻訳が存在すること");
    }

    @Test
    void fuelwoodSawmillRecipesUseRequireDryInputsWithoutMoistureComponentMatch() throws IOException {
        Path rdir = repoRoot().resolve("modules/kinetics/src/main/resources/data/ashen_frontier/recipe/kinetics");
        for (String name : List.of(
                "sawmill_timber_board_fuelwood.json",
                "sawmill_wooden_shaft_fuelwood.json",
                "damaged_sawmill_timber_board_fuelwood.json",
                "damaged_sawmill_wooden_shaft_fuelwood.json")) {
            JsonObject json = JsonParser.parseString(Files.readString(rdir.resolve(name))).getAsJsonObject();
            JsonObject input0 = json.getAsJsonArray("inputs").get(0).getAsJsonObject();
            assertEquals("ashen_frontier:fuelwood", input0.get("item").getAsString(), name + " はitem直接指定");
            assertFalse(input0.has("type"), name + " はneoforge:componentsを要求しないこと");
            assertTrue(json.getAsJsonObject("processing").get("require_dry_inputs").getAsBoolean(),
                    name + " はrequire_dry_inputs=trueであること");
        }
    }

    @Test
    void oversizedBlockModelElementsDeclareExplicitClampedUvs() throws IOException {
        Path root = repoRoot();
        Path modelDir = root.resolve("modules/kinetics/src/main/resources/assets/ashen_frontier/models/block");
        for (String name : List.of("waterwheel", "windmill")) {
            Path file = modelDir.resolve(name + ".json");
            JsonObject obj = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            for (JsonElement el : obj.getAsJsonArray("elements")) {
                JsonObject elem = el.getAsJsonObject();
                JsonObject faces = elem.getAsJsonObject("faces");
                for (var entry : faces.entrySet()) {
                    JsonObject face = entry.getValue().getAsJsonObject();
                    assertTrue(face.has("uv"), name + " の全面に明示uvが必要: " + entry.getKey());
                    var uv = face.getAsJsonArray("uv");
                    assertEquals(4, uv.size());
                    for (int i = 0; i < 4; i++) {
                        double v = uv.get(i).getAsDouble();
                        assertTrue(v >= 0.0 && v <= 16.0, name + " uv範囲[0,16]: " + v);
                    }
                }
            }
        }
    }
}
