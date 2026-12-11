package io.github.rs0325.ashenfrontier.armory;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.rs0325.ashenfrontier.core.research.ResearchTree;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ArmoryDataTest {
    private static final List<String> ARMORY_ITEMS = List.of(
            "cloth_dust_mask", "cartridge_respirator", "fiber_hat", "padded_hood",
            "fiber_tunic", "fiber_rain_cape", "padded_work_coat",
            "fiber_trousers", "padded_trousers", "fiber_boots", "fiber_gloves"
    );

    @Test
    void allElevenItemsHaveMaterialEquipmentLangAndModelDefinitions() throws Exception {
        JsonObject materials = readJson("/data/ashen_frontier/data_maps/item/material.json").getAsJsonObject("values");
        JsonObject equipment = readJson("/data/ashen_frontier/data_maps/item/equipment.json").getAsJsonObject("values");
        JsonObject en = readJson("/assets/ashen_frontier/lang/en_us.json");
        JsonObject ja = readJson("/assets/ashen_frontier/lang/ja_jp.json");

        assertEquals(11, materials.size());
        assertEquals(11, equipment.size());
        for (String id : ARMORY_ITEMS) {
            String full = "ashen_frontier:" + id;
            assertTrue(materials.has(full), "missing material mass: " + id);
            assertTrue(equipment.has(full), "missing equipment profile: " + id);
            assertTrue(en.has("item.ashen_frontier." + id), "missing en_us: " + id);
            assertTrue(ja.has("item.ashen_frontier." + id), "missing ja_jp: " + id);
            JsonObject model = readJson("/assets/ashen_frontier/models/item/" + id + ".json");
            assertEquals("ashen_frontier:item/" + id, model.getAsJsonObject("textures").get("layer0").getAsString());
        }
        assertTrue(equipment.getAsJsonObject("ashen_frontier:cloth_dust_mask").get("gas_radiation_warning").getAsBoolean());
        assertTrue(equipment.getAsJsonObject("ashen_frontier:cartridge_respirator").get("gas_radiation_warning").getAsBoolean());
    }

    @Test
    void allArmoryFiberworkingRecipesConserveMassAndRequireDryInputs() throws Exception {
        Map<String, Double> masses = loadAllMasses();
        Path recipeDir = Path.of(getClass().getResource("/data/ashen_frontier/recipe/armory/cloth_dust_mask.json").toURI()).getParent();
        List<Path> files;
        try (var stream = Files.list(recipeDir)) {
            files = stream.filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
        assertTrue(files.size() >= 56, "expected all armory recipes, found " + files.size());

        int fiberworkingCount = 0;
        for (Path file : files) {
            JsonObject recipe = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            String type = recipe.get("type").getAsString();
            if (type.equals("ashen_frontier:fiberworking")) {
                fiberworkingCount++;
                JsonArray inputs = recipe.getAsJsonArray("inputs");
                JsonArray outputs = recipe.getAsJsonArray("outputs");
                JsonObject processing = recipe.getAsJsonObject("processing");
                JsonArray procInputs = processing.getAsJsonArray("inputs");
                assertEquals(inputs.size(), procInputs.size(), file.getFileName().toString());
                assertEquals(1.0, processing.get("tool_wear").getAsDouble(), 1e-9, file.getFileName().toString());
                assertTrue(processing.get("require_dry_inputs").getAsBoolean(), "require_dry_inputs required: " + file.getFileName());
                JsonArray inheritance = processing.getAsJsonArray("inheritance");
                assertNotNull(inheritance, "inheritance required: " + file.getFileName());
                assertFalse(inheritance.isEmpty(), "inheritance non-empty: " + file.getFileName());
                assertEquals(0, inheritance.get(0).getAsJsonObject().get("ingredient").getAsInt());
                assertEquals(0, inheritance.get(0).getAsJsonObject().get("output").getAsInt());

                double inputKg = 0.0;
                for (int i = 0; i < inputs.size(); i++) {
                    JsonObject ing = inputs.get(i).getAsJsonObject();
                    String itemId = ing.get("item").getAsString();
                    int count = procInputs.get(i).getAsJsonObject().get("count").getAsInt();
                    inputKg += requireMass(masses, itemId) * count;
                }
                double outputKg = 0.0;
                for (JsonElement outEl : outputs) {
                    JsonObject out = outEl.getAsJsonObject();
                    outputKg += requireMass(masses, out.get("id").getAsString()) * out.get("count").getAsInt();
                }
                double lossKg = processing.get("loss_kg").getAsDouble();
                assertEquals(inputKg, outputKg + lossKg, 1e-9, "mass balance failed: " + file.getFileName());
            } else if (type.equals("ashen_frontier:armory_dry_assembly")) {
                assertEquals("ashen_frontier:t0/fiberworking", recipe.get("research").getAsString());
                double inputKg = 0.0;
                for (JsonElement ingEl : recipe.getAsJsonArray("ingredients")) {
                    JsonObject ing = ingEl.getAsJsonObject();
                    assertEquals(0.0, ing.getAsJsonObject("components").get("ashen_frontier:moisture_kg").getAsDouble(), 1e-9);
                    inputKg += requireMass(masses, ing.get("items").getAsString());
                }
                double outputKg = requireMass(masses, recipe.getAsJsonObject("result").get("id").getAsString());
                assertEquals(inputKg, outputKg, 1e-9, "2x2 assembly mass balance failed: " + file.getFileName());
            }
        }
        assertEquals(56, fiberworkingCount);
    }

    @Test
    void protectiveClothingResearchResolvesWithoutCycles() throws Exception {
        Map<String, ResearchTree.Definition> defs = new LinkedHashMap<>();
        defs.put("ashen_frontier:t0/fiberworking", loadResearch("ashen_frontier:t0/fiberworking",
                "/data/ashen_frontier/ashen_frontier/research/t0/fiberworking.json"));
        defs.put("ashen_frontier:t0/protective_clothing", loadResearch("ashen_frontier:t0/protective_clothing",
                "/data/ashen_frontier/ashen_frontier/research/t0/protective_clothing.json"));

        var resolution = ResearchTree.resolve(defs);
        assertTrue(resolution.invalid().isEmpty(), "invalid research nodes: " + resolution.invalid());
        assertEquals(List.of("ashen_frontier:t0/fiberworking", "ashen_frontier:t0/protective_clothing"), resolution.order());
        var pc = resolution.definitions().get("ashen_frontier:t0/protective_clothing");
        assertTrue(pc.unlocks().containsAll(List.of(
                "ashen_frontier:armory/padded_hood",
                "ashen_frontier:armory/padded_work_coat",
                "ashen_frontier:armory/padded_trousers")));
    }

    private static ResearchTree.Definition loadResearch(String id, String resource) throws Exception {
        JsonObject obj = readJson(resource);
        List<String> prereqs = new ArrayList<>();
        for (JsonElement e : obj.getAsJsonArray("prerequisites")) prereqs.add(e.getAsString());
        List<ResearchTree.Condition> conds = new ArrayList<>();
        for (JsonElement e : obj.getAsJsonArray("conditions")) {
            JsonObject c = e.getAsJsonObject();
            conds.add(new ResearchTree.Condition(c.get("type").getAsString(), c.get("id").getAsString()));
        }
        List<String> unlocks = new ArrayList<>();
        for (JsonElement e : obj.getAsJsonArray("unlocks")) unlocks.add(e.getAsString());
        return new ResearchTree.Definition(id, obj.get("name").getAsString(), obj.get("description").getAsString(),
                prereqs, conds, unlocks);
    }

    private static Map<String, Double> loadAllMasses() throws Exception {
        Map<String, Double> map = new HashMap<>();
        // Load all material.json data maps on the test classpath (core + primitive + armory)
        var urls = ArmoryDataTest.class.getClassLoader().getResources("data/ashen_frontier/data_maps/item/material.json");
        while (urls.hasMoreElements()) {
            try (var reader = new InputStreamReader(urls.nextElement().openStream(), StandardCharsets.UTF_8)) {
                JsonObject values = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("values");
                for (var entry : values.entrySet()) {
                    map.put(entry.getKey(), entry.getValue().getAsJsonObject().get("mass_kg").getAsDouble());
                }
            }
        }
        return map;
    }

    private static double requireMass(Map<String, Double> masses, String itemId) {
        Double mass = masses.get(itemId);
        assertNotNull(mass, "missing mass_kg for " + itemId);
        return mass;
    }

    private static JsonObject readJson(String path) throws Exception {
        try (var in = ArmoryDataTest.class.getResourceAsStream(path)) {
            assertNotNull(in, "missing resource: " + path);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
